package com.oxygenshark.oxygenplayer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.oxygenshark.oxygenplayer.ui.theme.Tint
import com.oxygenshark.oxygenplayer.ui.theme.customTint
import com.oxygenshark.oxygenplayer.ui.theme.presetTints
import com.oxygenshark.oxygenplayer.ui.theme.resolveTint
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Особое значение оттенка: цвет темы берётся из обложки текущего трека и плавно меняется вместе с треком. */
const val COVER_TINT_ID = "cover"

/**
 * Оттенок приложения. Для обычных id это пресет или свой цвет, для [COVER_TINT_ID] цвет считается
 * по обложке текущего трека в фоновом потоке и плавно перетекает при смене трека.
 * У трека без обложки используется оттенок Mint.
 */
@Composable
fun rememberAppTint(tintId: String, coverPath: String?): Tint {
    val followCover = tintId == COVER_TINT_ID
    var coverAccent by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(followCover, coverPath) {
        if (followCover) {
            coverAccent = if (coverPath == null) null else withContext(Dispatchers.IO) { CoverColor.accentOf(coverPath) }
        }
    }
    val target = coverAccent ?: presetTints.first().swatch
    val animated by animateColorAsState(target, animationSpec = tween(800))
    return if (followCover) {
        customTint(animated).copy(id = COVER_TINT_ID, title = "По обложке")
    } else {
        resolveTint(tintId)
    }
}

/** Доминирующий яркий цвет обложки для темы. Результаты кэшируются, чтобы повторный показ трека не пересчитывал картинку. */
object CoverColor {
    private val cache = object : LinkedHashMap<String, Color?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Color?>?): Boolean = size > 64
    }

    fun accentOf(path: String): Color? {
        val file = File(path)
        if (!file.exists()) return null
        val key = path + "|" + file.lastModified()
        synchronized(cache) {
            if (cache.containsKey(key)) return cache[key]
        }
        val color = runCatching { compute(path, file) }.getOrNull()
        synchronized(cache) { cache[key] = color }
        return color
    }

    private fun compute(path: String, file: File): Color? {
        val image = extractWallpaperPreviewFrame(path) ?: ImageIO.read(file) ?: return null

        // 12 секторов цветового круга (по 30 градусов): берём доминирующий яркий оттенок,
        // а не среднее, которое у пёстрых обложек превращается в серый.
        val bucketWeight = DoubleArray(12)
        val bucketR = DoubleArray(12)
        val bucketG = DoubleArray(12)
        val bucketB = DoubleArray(12)
        var grayR = 0.0
        var grayG = 0.0
        var grayB = 0.0
        var grayW = 0.0

        val stepX = maxOf(1, image.width / 64)
        val stepY = maxOf(1, image.height / 64)
        for (y in 0 until image.height step stepY) {
            for (x in 0 until image.width step stepX) {
                val rgb = image.getRGB(x, y)
                val rr = ((rgb shr 16) and 0xFF) / 255.0
                val gg = ((rgb shr 8) and 0xFF) / 255.0
                val bb = (rgb and 0xFF) / 255.0
                val max = maxOf(rr, gg, bb)
                val min = minOf(rr, gg, bb)
                val delta = max - min
                val sat = if (max == 0.0) 0.0 else delta / max

                if (sat > 0.15 && max > 0.15) {
                    val hue = when {
                        delta == 0.0 -> 0.0
                        max == rr -> ((gg - bb) / delta + (if (gg < bb) 6.0 else 0.0)) * 60.0
                        max == gg -> ((bb - rr) / delta + 2.0) * 60.0
                        else -> ((rr - gg) / delta + 4.0) * 60.0
                    }
                    val idx = ((hue / 30.0).toInt()).coerceIn(0, 11)
                    val w = sat * sat * (0.3 + max)
                    bucketWeight[idx] += w
                    bucketR[idx] += rr * w
                    bucketG[idx] += gg * w
                    bucketB[idx] += bb * w
                } else {
                    val w = 0.2 + max
                    grayR += rr * w
                    grayG += gg * w
                    grayB += bb * w
                    grayW += w
                }
            }
        }

        var bestIdx = -1
        var bestW = 0.0
        for (i in 0 until 12) {
            if (bucketWeight[i] > bestW) {
                bestW = bucketWeight[i]
                bestIdx = i
            }
        }

        val raw = when {
            bestIdx >= 0 && bestW > 0.0 -> Color(
                (bucketR[bestIdx] / bestW).toFloat().coerceIn(0f, 1f),
                (bucketG[bestIdx] / bestW).toFloat().coerceIn(0f, 1f),
                (bucketB[bestIdx] / bestW).toFloat().coerceIn(0f, 1f)
            )
            grayW > 0.0 -> Color(
                (grayR / grayW).toFloat().coerceIn(0f, 1f),
                (grayG / grayW).toFloat().coerceIn(0f, 1f),
                (grayB / grayW).toFloat().coerceIn(0f, 1f)
            )
            else -> return null
        }

        // Поднимаем яркость до читаемого уровня: из слишком тёмного акцента получится почти чёрная тема.
        val peak = maxOf(raw.red, raw.green, raw.blue)
        val boosted = if (peak in 0.01f..0.75f) {
            val k = 0.85f / peak
            Color(
                (raw.red * k).coerceIn(0f, 1f),
                (raw.green * k).coerceIn(0f, 1f),
                (raw.blue * k).coerceIn(0f, 1f)
            )
        } else {
            raw
        }
        return lerp(boosted, Color.White, 0.1f)
    }
}
