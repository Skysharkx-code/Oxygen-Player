package com.oxygenshark.oxygenplayer.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.snap
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableDoubleStateOf
import com.oxygenshark.oxygenplayer.data.AppSettings
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberUpdatedState
import kotlin.math.abs
import kotlin.math.sin
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as GfxCanvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.State
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.data.Database
import com.oxygenshark.oxygenplayer.data.LyricLine
import com.oxygenshark.oxygenplayer.data.LyricRhythmAnalyzer
import com.oxygenshark.oxygenplayer.data.LyricRhythmInfo
import com.oxygenshark.oxygenplayer.data.Track
import com.oxygenshark.oxygenplayer.data.currentLyricIndex
import com.oxygenshark.oxygenplayer.data.karaokeCharPos
import com.oxygenshark.oxygenplayer.data.parseLyrics
import com.oxygenshark.oxygenplayer.playback.AudioBeatAnalyzer
import com.oxygenshark.oxygenplayer.playback.PlaybackController
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Два цвета фона плеера и акцентный цвет визуалайзера, взятые из обложки. */
private data class CoverPalette(val top: Color, val bottom: Color, val accent: Color?) {
    companion object {
        val FALLBACK = CoverPalette(Color(0xFF3A4150), Color(0xFF101217), null)
    }
}

/** Средние цвета верхней и нижней половины обложки (затемнённые для текста) и яркий акцент для визуалайзера. */
private fun paletteFrom(path: String?): CoverPalette {
    if (path == null) return CoverPalette.FALLBACK
    return runCatching {
        val image = extractWallpaperPreviewFrame(path) ?: ImageIO.read(File(path)) ?: return CoverPalette.FALLBACK

        fun average(yFrom: Int, yTo: Int): Color {
            var r = 0L
            var g = 0L
            var b = 0L
            var n = 0L
            val stepX = maxOf(1, image.width / 32)
            val stepY = maxOf(1, image.height / 32)
            for (y in yFrom until yTo step stepY) {
                for (x in 0 until image.width step stepX) {
                    val rgb = image.getRGB(x, y)
                    r += (rgb shr 16) and 0xFF
                    g += (rgb shr 8) and 0xFF
                    b += rgb and 0xFF
                    n++
                }
            }
            if (n == 0L) return CoverPalette.FALLBACK.top
            return Color(r.toFloat() / n / 255f, g.toFloat() / n / 255f, b.toFloat() / n / 255f)
        }

        fun vibrantAccent(): Color {
            // 12 секторов цветового круга (по 30 градусов): ищем доминирующий яркий оттенок,
            // а не усредняем противоположные цвета в серый.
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

            val raw = if (bestIdx >= 0 && bestW > 0.0) {
                Color(
                    (bucketR[bestIdx] / bestW).toFloat().coerceIn(0f, 1f),
                    (bucketG[bestIdx] / bestW).toFloat().coerceIn(0f, 1f),
                    (bucketB[bestIdx] / bestW).toFloat().coerceIn(0f, 1f)
                )
            } else if (grayW > 0.0) {
                Color(
                    (grayR / grayW).toFloat().coerceIn(0f, 1f),
                    (grayG / grayW).toFloat().coerceIn(0f, 1f),
                    (grayB / grayW).toFloat().coerceIn(0f, 1f)
                )
            } else {
                Color.White
            }

            // Поднимаем яркость до хорошо читаемого уровня на тёмном фоне плеера.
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
            return lerp(boosted, Color.White, 0.15f)
        }

        val half = image.height / 2
        CoverPalette(
            top = lerp(average(0, half), Color.Black, 0.35f),
            bottom = lerp(average(half, image.height), Color.Black, 0.7f),
            accent = vibrantAccent()
        )
    }.getOrDefault(CoverPalette.FALLBACK)
}

/** Полноэкранный плеер: обложка, управление, текст песни и меню с тремя точками. */
@Composable
fun FullPlayer(
    controller: PlaybackController,
    onClose: () -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onEdit: (Track) -> Unit,
    onOpenEq: () -> Unit = {},
    onTogglePip: () -> Unit = {}
) {
    val track = controller.current ?: return

    val palette by produceState(CoverPalette.FALLBACK, track.coverPath) {
        value = withContext(Dispatchers.IO) { paletteFrom(track.coverPath) }
    }

    val lyrics by produceState<List<LyricLine>>(emptyList(), track) {
        value = withContext(Dispatchers.IO) { parseLyrics(Database.getLyrics(track.id)) }
    }
    val rhythmInfo by produceState<LyricRhythmInfo?>(null, track.id, track.durationMs, lyrics) {
        value = withContext(Dispatchers.IO) { LyricRhythmAnalyzer.analyze(track, lyrics) }
    }

    // Фон медленно переливается. В упрощённом режиме переливание выключено, и окно не перерисовывается каждый кадр.
    val phaseState = remember { mutableFloatStateOf(0.5f) }
    if (!CalmMode.on) ShimmerDriver(phaseState)

    // Субмиллисекундные часы текста, привязанные к нативному монотонному якорю VLC.
    // Между тиками аудиодвижка время идёт непрерывно по системным наносекундам без рывков и откатов.
    val clock = remember { mutableDoubleStateOf(controller.precisePositionMs()) }
    val playing = controller.isPlaying
    LaunchedEffect(playing, track.id, lyrics) {
        var initialized = false
        var shown = controller.precisePositionMs()
        var lastMono = System.nanoTime()

        fun tick(calm: Boolean) {
            val nowMono = System.nanoTime()
            val targetNow = controller.precisePositionMs(nowMono)
            if (!initialized || !controller.isPlaying) {
                shown = targetNow
                lastMono = nowMono
                initialized = true
                clock.value = shown
                return
            }

            val dtMs = ((nowMono - lastMono) / 1_000_000.0).coerceIn(0.0, 100.0)
            lastMono = nowMono

            val err = targetNow - shown
            when {
                // Мгновенный переход при перемотке трека или в упрощённом режиме.
                calm || abs(err) > 320.0 -> {
                    shown = targetNow
                }
                // В пределах нормального джиттера VLC (±35 мс) идём чисто 1.0x по монотонным часам.
                abs(err) < 35.0 -> {
                    shown += dtMs
                }
                // Плавная фазовая коррекция дрейфа (0.95x..1.05x) без скачков скорости.
                else -> {
                    val rate = (1.0 + err / 1200.0).coerceIn(0.95, 1.05)
                    shown += dtMs * rate
                }
            }
            clock.value = shown
        }

        fun fillActive(): Boolean {
            if (lyrics.isEmpty()) return false
            val pos = clock.value
            return pos >= lyrics.first().timeMs - 150.0 && pos <= lyrics.last().timeMs + 4500.0
        }

        while (true) {
            when {
                CalmMode.on -> {
                    delay(100L)
                    tick(calm = true)
                }
                !controller.isPlaying || !fillActive() -> {
                    delay(80L)
                    tick(calm = true)
                }
                else -> withFrameNanos { tick(calm = false) }
            }
        }
    }


    var menuOpen by remember { mutableStateOf(false) }

    // Непрозрачный фон из цветов обложки, который переливается.
    Box(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(28.dp))
    ) {
        // Фон на отдельном слое: его перерисовка (переливание) не трогает текст и кнопки.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer()
                .drawBehind {
                    val p = phaseState.floatValue
                    val top = lerp(palette.top, palette.bottom, p * 0.25f)
                    val bottom = lerp(palette.bottom, palette.top, p * 0.25f)
                    val middle = lerp(top, bottom, 0.5f)
                    drawRect(
                        Brush.linearGradient(
                            colors = listOf(top, middle, bottom),
                            start = Offset(0f, size.height * p * 0.35f),
                            end = Offset(size.width, size.height * (1f - p * 0.35f))
                        )
                    )
                }
        )
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = tr("Свернуть плеер"))
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onOpenEq) {
                    Icon(
                        Icons.Rounded.GraphicEq,
                        contentDescription = tr("Эквалайзер"),
                        tint = if (controller.eqEnabled) (palette.accent ?: LocalTint.current.swatch) else Color.White.copy(alpha = 0.75f)
                    )
                }
                IconButton(onClick = onTogglePip) {
                    Icon(
                        Icons.Rounded.PictureInPictureAlt,
                        contentDescription = tr("Мини-окно поверх всех окон"),
                        tint = Color.White.copy(alpha = 0.75f)
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = tr("Меню трека"))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(tr("Добавить в плейлист")) },
                            onClick = {
                                menuOpen = false
                                onAddToPlaylist(track)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(tr("Изменить трек")) },
                            onClick = {
                                menuOpen = false
                                onEdit(track)
                            }
                        )
                    }
                }
            }

            Row(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(40.dp)
            ) {
                // Левая часть: обложка, название, управление.
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CoverImage(track.coverPath, size = 300.dp, corner = 24.dp)
                    Spacer(Modifier.height(18.dp))
                    Text(
                        track.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (track.artist.isNotBlank()) {
                        Text(
                            track.artist,
                            color = Color.White.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(16.dp))

                    SeekBar(controller, Modifier.fillMaxWidth(0.9f))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val accentColor = palette.accent ?: LocalTint.current.swatch
                        IconButton(onClick = { controller.toggleShuffle() }) {
                            Icon(
                                Icons.Rounded.Shuffle,
                                contentDescription = tr("Случайный порядок"),
                                tint = if (controller.shuffleEnabled) accentColor else Color.White.copy(alpha = 0.45f)
                            )
                        }
                        IconButton(onClick = { controller.previous() }) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = tr("Назад"))
                        }
                        IconButton(onClick = { controller.toggle() }, modifier = Modifier.size(64.dp)) {
                            Icon(
                                if (controller.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (controller.isPlaying) tr("Пауза") else tr("Играть"),
                                modifier = Modifier.size(40.dp)
                            )
                        }
                        IconButton(onClick = { controller.next() }) {
                            Icon(Icons.Rounded.SkipNext, contentDescription = tr("Вперёд"))
                        }
                        IconButton(onClick = { controller.toggleRepeat() }) {
                            Icon(
                                if (controller.repeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                contentDescription = tr("Повтор трека"),
                                tint = if (controller.repeatOne) accentColor else Color.White.copy(alpha = 0.45f)
                            )
                        }
                    }

                    Row(Modifier.fillMaxWidth(0.9f), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Slider(
                            value = controller.volume.toFloat(),
                            onValueChange = { controller.setVol(it.toInt()) },
                            valueRange = 0f..100f,
                            modifier = Modifier.weight(1f).padding(start = 8.dp)
                        )
                    }
                }

                // Правая часть: текст песни. Текущая строка по центру, соседние мягко гаснут.
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    val visualizerColor = palette.accent ?: LocalTint.current.swatch
                    if (lyrics.isEmpty()) {
                        // Текста нет: визуалайзер занимает всю правую часть.
                        Visualizer(controller, track.path, visualizerColor, Modifier.fillMaxWidth().weight(1f))
                    } else if (lyrics.none { it.timed }) {
                        // Обычный текст без таймкодов: аккуратный читаемый курсив (Lora Italic).
                        val plainCursiveFamily = remember {
                            FontFamily(
                                Font(resource = "fonts/Lora.ttf", weight = FontWeight.Normal, style = FontStyle.Italic),
                                Font(resource = "fonts/Lora.ttf", weight = FontWeight.Medium, style = FontStyle.Italic)
                            )
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(lyrics) { idx, line ->
                                Text(
                                    text = line.text,
                                    modifier = Modifier.clickable {
                                        val dur = controller.durationMs.coerceAtLeast(1L)
                                        val target = (dur * idx / lyrics.size.coerceAtLeast(1)).coerceIn(0L, dur)
                                        controller.seek(target)
                                    },
                                    style = MaterialTheme.typography.titleLarge.copy(
                                        fontFamily = plainCursiveFamily,
                                        fontStyle = FontStyle.Italic,
                                        fontWeight = FontWeight.Normal,
                                        fontSize = 20.sp,
                                        lineHeight = 28.sp,
                                        letterSpacing = 0.3.sp
                                    ),
                                    color = Color.White.copy(alpha = 0.92f)
                                )
                            }
                        }
                        Visualizer(controller, track.path, visualizerColor, Modifier.fillMaxWidth().height(96.dp))
                    } else {
                        var offsetMs by remember(track.id, track.lyricOffsetMs) { mutableStateOf(track.lyricOffsetMs) }
                        fun shiftOffset(deltaMs: Long) {
                            val next = (offsetMs + deltaMs).coerceIn(-15_000L, 15_000L)
                            offsetMs = next
                            controller.updateTrackLyricOffset(track.id, next)
                            Database.setTrackLyricOffset(track.id, next)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End
                        ) {
                            androidx.compose.material3.OutlinedButton(
                                onClick = { shiftOffset(-100L) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("-0.1s", style = MaterialTheme.typography.labelSmall)
                            }
                            val secText = String.format("%+.1f%s", offsetMs / 1000.0, tr("с"))
                            Text(
                                "${tr("Смещение текста")}: $secText",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                            androidx.compose.material3.OutlinedButton(
                                onClick = { shiftOffset(100L) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("+0.1s", style = MaterialTheme.typography.labelSmall)
                            }
                            if (offsetMs != 0L) {
                                IconButton(
                                    onClick = { shiftOffset(-offsetMs) },
                                    modifier = Modifier.size(28.dp).padding(start = 4.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.RestartAlt,
                                        contentDescription = tr("Сбросить"),
                                        modifier = Modifier.size(16.dp),
                                        tint = Color.White.copy(alpha = 0.7f)
                                    )
                                }
                            }
                        }
                        Box(Modifier.fillMaxWidth().weight(1f)) {
                            LyricsCanvas(
                                lyrics = lyrics,
                                clock = clock,
                                offsetMs = offsetMs,
                                rhythmInfo = rhythmInfo,
                                onSeek = { rawLineMs -> controller.seek((rawLineMs + offsetMs).coerceAtLeast(0L)) },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Visualizer(controller, track.path, visualizerColor, Modifier.fillMaxWidth().height(96.dp))
                    }
                }
            }
        }
    }
}

/**
 * Визуалайзер в цвете обложки трека (или оттенка темы, если обложки нет). Столбики покачиваются, пока трек играет.
 * Цикл кадров работает только когда есть что рисовать: при паузе он останавливается, когда столбики
 * опустились, и не запускается вовсе в упрощённом режиме. Не чаще 30 раз в секунду, чтобы не мешать тексту.
 */
@Composable
private fun Visualizer(controller: PlaybackController, trackPath: String, color: Color, modifier: Modifier) {
    val playing = controller.isPlaying
    val calm = CalmMode.on
    val dynamic = DynamicVisualizerMode.on
    val bars = AudioBeatAnalyzer.BANDS
    val heights = remember { FloatArray(bars) }
    val rawBands = remember { FloatArray(bars) }
    val smoothedTargets = remember { FloatArray(bars) }
    val frame = remember { mutableStateOf(0L) }

    val spectrum by produceState<AudioBeatAnalyzer.TrackSpectrum?>(
        initialValue = AudioBeatAnalyzer.getCached(trackPath),
        key1 = trackPath
    ) {
        value = AudioBeatAnalyzer.analyze(trackPath)
    }

    LaunchedEffect(playing, calm, dynamic, trackPath) {
        if (calm) {
            heights.fill(0.05f)
            frame.value++
            return@LaunchedEffect
        }
        var last = 0L
        var clockInitialized = false
        var smoothPosMs = controller.precisePositionMs()
        val frameIntervalNs = if (dynamic) 14_000_000L else 28_000_000L
        while (true) {
            var idle = false
            withFrameNanos { nanos ->
                if (last == 0L || nanos - last >= frameIntervalNs) {
                    val dtSec = if (last == 0L) 0.016f else ((nanos - last) / 1e9).toFloat().coerceIn(0.004f, 0.08f)
                    val dtMs = dtSec * 1000.0
                    last = nanos
                    val time = nanos / 1e9

                    // Монотонные ФАПЧ-часы (как у текста): гасят скачки ±35 мс от тиков VLC каждые 250 мс.
                    val targetPosMs = controller.precisePositionMs(nanos)
                    if (!clockInitialized || !playing) {
                        smoothPosMs = targetPosMs
                        clockInitialized = true
                    } else {
                        val err = targetPosMs - smoothPosMs
                        smoothPosMs = when {
                            abs(err) > 320.0 -> targetPosMs
                            abs(err) < 42.0 -> smoothPosMs + dtMs
                            else -> smoothPosMs + dtMs + err * 0.12
                        }
                    }

                    val activeSpectrum = spectrum ?: AudioBeatAnalyzer.getCached(trackPath)
                    val beat = if (playing && activeSpectrum != null) {
                        activeSpectrum.sample(smoothPosMs, rawBands)
                    } else {
                        -1f
                    }
                    val hasRealAudio = playing && beat >= 0f

                    if (hasRealAudio) {
                        // 5-точечное гауссово сглаживание по соседним полосам для плавной волны без «пилы».
                        for (i in 0 until bars) {
                            val b0 = rawBands[maxOf(0, i - 2)]
                            val b1 = rawBands[maxOf(0, i - 1)]
                            val b2 = rawBands[i]
                            val b3 = rawBands[minOf(bars - 1, i + 1)]
                            val b4 = rawBands[minOf(bars - 1, i + 2)]
                            val blended = b0 * 0.08f + b1 * 0.22f + b2 * 0.40f + b3 * 0.22f + b4 * 0.08f
                            smoothedTargets[i] = if (dynamic) {
                                blended
                            } else {
                                0.05f + (blended - 0.05f) * 0.58f
                            }
                        }
                    }

                    val attackRate = if (dynamic) 17.5f else 10.5f
                    val releaseRate = if (dynamic) 7.5f else 5.5f
                    val attackAlpha = 1f - kotlin.math.exp(-dtSec * attackRate)
                    val releaseAlpha = 1f - kotlin.math.exp(-dtSec * releaseRate)

                    var maxDelta = 0f
                    for (i in 0 until bars) {
                        val target = when {
                            !playing -> 0.05f
                            hasRealAudio -> smoothedTargets[i].coerceIn(0.04f, 0.98f)
                            else -> {
                                val x = i / bars.toDouble()
                                val a = 0.5 + 0.5 * sin(time * (2.1 + 1.7 * sin(i * 0.37)) + i * 0.9)
                                val b = 0.5 + 0.5 * sin(time * 3.3 + i * 1.3)
                                ((0.10 + 0.70 * a * (0.55 + 0.45 * b)) * (1.0 - 0.55 * x)).toFloat()
                            }
                        }
                        val alpha = if (target > heights[i]) attackAlpha else releaseAlpha
                        val step = (target - heights[i]) * alpha
                        heights[i] += step
                        maxDelta = maxOf(maxDelta, abs(step))
                    }
                    frame.value++
                    idle = !playing && maxDelta < 0.001f
                }
            }
            if (idle) break
        }
    }

    Canvas(modifier) {
        frame.value // перерисовка по кадру, без пересборки композиции
        val gap = size.width / bars
        val barWidth = gap * 0.6f
        for (i in 0 until bars) {
            val h = heights[i].coerceIn(0f, 1f) * size.height
            drawRoundRect(
                color = color.copy(alpha = 0.45f + 0.55f * heights[i].coerceIn(0f, 1f)),
                topLeft = Offset(i * gap + (gap - barWidth) / 2f, size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f)
            )
        }
    }
}

/**
 * Строка текста. Текущая строка окрашивается по символам: спетое белое, ещё не спетое приглушённое,
 * на границе плавный переход. Остальные строки мягко приглушены.
 */
@Composable
private fun LyricRow(text: String, active: Boolean, past: Boolean, charPos: () -> Float, modifier: Modifier) {
    val alpha by animateFloatAsState(
        targetValue = when {
            active -> 0.35f
            past -> 0.3f
            else -> 0.5f
        },
        animationSpec = if (CalmMode.on) snap() else tween(400),
        label = "lyric-alpha"
    )
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.titleLarge.copy(
        color = Color.White,
        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
    )
    // Раскладка считается прямо в фазе measure, без подкомпозиции (BoxWithConstraints на каждой строке
    // дёргал прокрутку). Рисование идёт в drawBehind, поэтому каждый кадр пересчитывается только подсветка.
    val holder = remember { LyricLayoutHolder() }
    Layout(
        content = {},
        modifier = modifier.padding(vertical = 8.dp).graphicsLayer().drawBehind {
            val tl = holder.layout ?: return@drawBehind
            drawText(tl, color = Color.White.copy(alpha = alpha))
            if (active) drawLitPart(tl, text, charPos())
        }
    ) { _, constraints ->
        val tl = measurer.measure(text = text, style = style, constraints = Constraints(maxWidth = constraints.maxWidth))
        holder.layout = tl
        layout(constraints.maxWidth, tl.size.height) {}
    }
}

/** Время и ползунок. Позиция читается только здесь, поэтому раз в 250 мс пересобирается лишь эта строка, а не весь плеер. */
@Composable
private fun SeekBar(controller: PlaybackController, modifier: Modifier) {
    var dragMs by remember { mutableStateOf<Float?>(null) }
    val duration = controller.durationMs.coerceAtLeast(1L).toFloat()
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            formatTime(dragMs?.toLong() ?: controller.positionMs),
            style = MaterialTheme.typography.labelSmall
        )
        Slider(
            value = dragMs ?: controller.positionMs.toFloat().coerceIn(0f, duration),
            onValueChange = { dragMs = it },
            onValueChangeFinished = {
                dragMs?.let { controller.seek(it.toLong()) }
                dragMs = null
            },
            valueRange = 0f..duration,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
        )
        Text(formatTime(controller.durationMs), style = MaterialTheme.typography.labelSmall)
    }
}

/**
 * Весь текст песни на одном холсте. Раскладка всех строк считается один раз (при смене текста или ширины),
 * а каждый кадр только сдвигается и перерисовывается: нет списка, нет композиции строк, нет пересчёта текста.
 * Прокрутка к текущей строке — одна анимация числа, подсветка символов считается прямо при рисовании.
 */
@Composable
private fun LyricsCanvas(lyrics: List<LyricLine>, clock: State<Double>, offsetMs: Long, rhythmInfo: LyricRhythmInfo?, onSeek: (Long) -> Unit, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = MaterialTheme.typography.titleLarge.copy(color = Color.White, fontWeight = FontWeight.Bold)
    var box by remember { mutableStateOf(IntSize.Zero) }
    val gap = with(density) { 18.dp.toPx() }

    val layouts = remember(lyrics, box.width, style) {
        if (box.width <= 0) emptyList()
        else lyrics.map {
            measurer.measure(it.text.ifBlank { "♪" }, style, constraints = Constraints(maxWidth = box.width))
        }
    }
    // Каждая строка один раз рисуется в картинку. На кадре строка просто вставляется картинкой:
    // не нужно каждый кадр заново рисовать глифы (для кириллицы и других шрифтов с запасными шрифтами это дорого).
    val images = remember(layouts) { layouts.map { renderLine(it, density) } }
    // Картинка попадает в видеопамять при первом показе. Чтобы не было рывка, когда строка впервые
    // выходит на экран, все строки один раз «прогреваются» при открытии (пиксель с 1% непрозрачности).
    val warmed = remember(images) { booleanArrayOf(false) }
    val tops = remember(layouts, gap) {
        val out = FloatArray(layouts.size)
        var y = 0f
        layouts.forEachIndexed { i, l ->
            out[i] = y
            y += l.size.height + gap
        }
        out
    }

    // Быстрый темп: высокая слоговая скорость речи или короткий средний интервал между строками.
    val fastTempo = remember(lyrics, rhythmInfo) {
        if (rhythmInfo != null && (rhythmInfo.calibratedSyllablesPerSec >= 6.8f || rhythmInfo.avgWordsPerLine >= 7.5f)) true
        else if (lyrics.size < 2) false
        else (lyrics.last().timeMs - lyrics.first().timeMs) / (lyrics.size - 1) < 2500L
    }
    val scrollPos = remember(lyrics) { mutableFloatStateOf(0f) }

    // Единый цикл прокрутки без промежуточных корутин: пружина с критическим затуханием
    // мгновенно реагирует на смену текущей строки без задержки в 2–3 кадра.
    LaunchedEffect(lyrics, layouts, tops, box.height, fastTempo) {
        if (layouts.isEmpty() || box.height <= 0) return@LaunchedEffect
        var placed = false
        var velocity = 0f
        var lastT = 0L
        while (true) {
            withFrameNanos { t ->
                val idx = currentLyricIndex(lyrics, (clock.value - offsetMs).toLong()).coerceIn(0, layouts.size - 1)
                val center = tops[idx] + layouts[idx].size.height * 0.5f
                val target = center - box.height * 0.38f

                if (!placed || CalmMode.on) {
                    scrollPos.floatValue = target
                    velocity = 0f
                    lastT = t
                    placed = true
                    return@withFrameNanos
                }

                val dt = if (lastT == 0L) (1f / AppSettings.getFpsLimit().toFloat())
                else ((t - lastT) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastT = t

                val x = scrollPos.floatValue
                val diff = target - x
                if (abs(diff) > 0.02f || abs(velocity) > 0.1f) {
                    // Точное аналитическое интегрирование пружины с критическим затуханием:
                    // идеально плавно на любой частоте кадров (60, 90, 120, 144, 165, 240 Гц).
                    val omega = if (fastTempo) 13.5f else 9.5f
                    val expTerm = kotlin.math.exp(-omega * dt)
                    val deltaX = x - target
                    val newDeltaX = (deltaX + (velocity + omega * deltaX) * dt) * expTerm
                    velocity = (velocity - omega * (velocity + omega * deltaX) * dt) * expTerm
                    scrollPos.floatValue = target + newDeltaX
                } else {
                    scrollPos.floatValue = target
                    velocity = 0f
                }
            }
        }
    }

    Canvas(
        modifier
            .clipToBounds()
            .onSizeChanged { box = it }
            .pointerInput(layouts, tops) {
                detectTapGestures { p ->
                    val y = p.y + scrollPos.floatValue
                    val i = layouts.indices.firstOrNull {
                        y >= tops[it] - gap / 2 && y < tops[it] + layouts[it].size.height + gap / 2
                    }
                    if (i != null) onSeek(lyrics[i].timeMs)
                }
            }
    ) {
        val nowMs = clock.value - offsetMs
        val idx = currentLyricIndex(lyrics, nowMs.toLong())
        val off = scrollPos.floatValue
        if (!warmed[0] && images.isNotEmpty()) {
            warmed[0] = true
            clipRect(0f, 0f, 1f, 1f) { images.forEach { drawImage(it, alpha = 0.01f) } }
        }
        for (i in layouts.indices) {
            val layout = layouts[i]
            val y = tops[i] - off
            if (y + layout.size.height < 0f) continue
            if (y > size.height) break
            val line = lyrics[i]
            val image = images[i]
            when {
                i == idx -> {
                    drawImage(image, topLeft = Offset(0f, y), alpha = 0.35f)
                    val next = lyrics.getOrNull(i + 1)?.timeMs ?: (line.timeMs + 4000L)
                    val charPos = rhythmInfo?.charPosAt(line, i, nowMs) ?: karaokeCharPos(line, next, nowMs.toLong())
                    drawLitImage(image, layout, line.text.ifBlank { "♪" }, charPos, y)
                }
                i == idx - 1 -> {
                    // Только что спетая строка плавно гаснет.
                    val t = (((nowMs - lyrics[idx].timeMs) / 400.0).toFloat()).coerceIn(0f, 1f)
                    drawImage(image, topLeft = Offset(0f, y), alpha = 1f - 0.7f * t)
                }
                else -> drawImage(image, topLeft = Offset(0f, y), alpha = if (i < idx) 0.3f else 0.5f)
            }
        }
    }
}

/** Двигает фон полного плеера. Отдельный компонент, чтобы каждый кадр перерисовывался только он. */
@Composable
private fun ShimmerDriver(phase: MutableFloatState) {
    val shimmer = rememberInfiniteTransition(label = "background")
    val p by shimmer.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse),
        label = "phase"
    )
    SideEffect { phase.floatValue = p }
}

/** Последняя раскладка строки: её считает measure, а рисует drawBehind. */
private class LyricLayoutHolder {
    var layout: TextLayoutResult? = null
}

/** Рисует строку белым текстом в картинку по размеру её раскладки. */
private fun renderLine(layout: TextLayoutResult, density: Density): ImageBitmap {
    val w = layout.size.width.coerceAtLeast(1)
    val h = layout.size.height.coerceAtLeast(1)
    val image = ImageBitmap(w, h)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, GfxCanvas(image), Size(w.toFloat(), h.toFloat())) {
        drawText(layout, color = Color.White)
    }
    return image
}

/** То же, что drawLitPart, но из готовой картинки строки: спетая часть белая, y — верх строки на холсте. */
private fun DrawScope.drawLitImage(image: ImageBitmap, layout: TextLayoutResult, text: String, charPos: Float, y: Float) {
    val pos = charPos.coerceIn(0f, text.length.toFloat())
    val idx = pos.toInt()
    if (idx >= text.length) {
        drawImage(image, topLeft = Offset(0f, y))
        return
    }
    val frac = pos - idx
    val line = layout.getLineForOffset(idx)
    val top = layout.getLineTop(line)
    val bottom = layout.getLineBottom(line)
    val start = layout.getHorizontalPosition(idx, usePrimaryDirection = true)
    val lineEnd = layout.getLineEnd(line, visibleEnd = true)
    val next = if (idx + 1 < lineEnd) {
        layout.getHorizontalPosition(idx + 1, usePrimaryDirection = true)
    } else {
        layout.getLineRight(line)
    }
    val x = start + (next - start).coerceAtLeast(0f) * frac
    if (top > 0f) {
        clipRect(0f, y, size.width, y + top) { drawImage(image, topLeft = Offset(0f, y)) }
    }
    clipRect(0f, y + top, x, y + bottom) { drawImage(image, topLeft = Offset(0f, y)) }
}

/** Рисует спетую часть строки белым: все строки выше текущей и текущая строка до позиции курсора. */
private fun DrawScope.drawLitPart(layout: TextLayoutResult, text: String, charPos: Float) {
    val pos = charPos.coerceIn(0f, text.length.toFloat())
    val idx = pos.toInt()
    if (idx >= text.length) {
        drawText(layout, color = Color.White)
        return
    }
    val frac = pos - idx
    val line = layout.getLineForOffset(idx)
    val top = layout.getLineTop(line)
    val bottom = layout.getLineBottom(line)
    val start = layout.getHorizontalPosition(idx, usePrimaryDirection = true)
    val next = if (idx + 1 <= layout.getLineEnd(line)) layout.getHorizontalPosition(idx + 1, usePrimaryDirection = true) else start
    val x = start + (next - start) * frac
    if (top > 0f) {
        clipRect(0f, 0f, size.width, top) { drawText(layout, color = Color.White) }
    }
    clipRect(0f, top, x, bottom) { drawText(layout, color = Color.White) }
}

/** Окрашивает каждый символ: до charPos — цвет lit, после — base, на границе плавный переход шириной в несколько символов. */
private fun karaokeText(text: String, charPos: Float, base: Color, lit: Color): AnnotatedString {
    val soft = 2.5f
    return buildAnnotatedString {
        text.forEachIndexed { i, ch ->
            val fill = ((charPos - i) / soft).coerceIn(0f, 1f)
            withStyle(SpanStyle(color = lerp(base, lit, fill))) { append(ch) }
        }
    }
}
