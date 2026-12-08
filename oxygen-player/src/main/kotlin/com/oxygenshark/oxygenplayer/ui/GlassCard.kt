package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.ui.theme.Tint
import com.oxygenshark.oxygenplayer.ui.theme.presetTints

/** Оттенок темы. App задаёт его на весь интерфейс, стеклянные карточки берут цвет отсюда. */
val LocalTint = staticCompositionLocalOf<Tint> { presetTints.first() }

/**
 * Стеклянная карточка: полупрозрачная заливка оттенка, светлая обводка и блик сверху.
 * Настоящего преломления в Compose Desktop нет, это приближение.
 *
 * @param minAlpha минимальная непрозрачность стекла (0f — стандартная из настроек;
 *                 значения 0.7..0.85 делают подложку плотнее для читаемости на ярких обоях).
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    minAlpha: Float = 0f,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    // Скругление и плотность стекла берутся из настроек внешнего вида.
    val radius = cornerRadius * Appearance.radius
    val shape = RoundedCornerShape(radius)
    val tint = LocalTint.current
    val density = Appearance.glass
    val clear = Appearance.glassStyle == "clear"
    val effectiveDensity = if (minAlpha > 0f) maxOf(density, minAlpha / 0.46f) else density
    val a = { v: Float -> (v * effectiveDensity).coerceIn(0f, 0.94f) }

    // Жидкое стекло: заливка берёт цвет краски оттенка (swatch) и переливается от центра к краям.
    // Прозрачное стекло: почти без заливки, только тонкая светлая кромка, сквозь него видны обои
    // (если не задан minAlpha для экранов с плотным текстом вроде «Статистики»).
    val fill = if (clear) {
        if (minAlpha > 0f) {
            val smoked = lerp(Color(0xFF0D1017), tint.edge, 0.35f)
            Brush.linearGradient(
                listOf(
                    smoked.copy(alpha = minAlpha.coerceIn(0f, 0.94f)),
                    smoked.copy(alpha = (minAlpha + 0.06f).coerceIn(0f, 0.96f))
                )
            )
        } else {
            Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = a(0.03f)),
                    Color.White.copy(alpha = a(0.01f))
                )
            )
        }
    } else if (minAlpha > 0f) {
        // Плотный вариант жидкого стекла: слегка приглушаем яркость, чтобы белый текст
        // контрастно читался поверх любых светлых обоев.
        val baseDark = Color(0xFF0B0E14)
        Brush.linearGradient(
            listOf(
                lerp(lerp(tint.swatch, Color.White, 0.15f), baseDark, 0.38f).copy(alpha = a(0.38f)),
                lerp(lerp(tint.swatch, tint.mid, 0.55f), baseDark, 0.32f).copy(alpha = a(0.46f)),
                lerp(lerp(tint.swatch, tint.edge, 0.60f), baseDark, 0.25f).copy(alpha = a(0.52f))
            )
        )
    } else {
        Brush.linearGradient(
            listOf(
                lerp(tint.swatch, Color.White, 0.25f).copy(alpha = a(0.38f)),
                lerp(tint.swatch, tint.mid, 0.55f).copy(alpha = a(0.46f)),
                lerp(tint.swatch, tint.edge, 0.6f).copy(alpha = a(0.52f))
            )
        )
    }
    val rim = if (clear && minAlpha <= 0f) {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.55f),
                Color.White.copy(alpha = 0.04f),
                Color.White.copy(alpha = 0.18f),
                Color.White.copy(alpha = 0.03f)
            )
        )
    } else {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.60f),
                Color.White.copy(alpha = 0.08f),
                Color.White.copy(alpha = 0.25f),
                Color.White.copy(alpha = 0.04f)
            )
        )
    }
    val radiusPx = with(androidx.compose.ui.platform.LocalDensity.current) { radius.toPx() }

    Box(
        modifier = modifier
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .background(fill, shape)
            .border(1.dp, rim, shape)
            .drawWithContent {
                drawGlassHighlight(radiusPx, if (clear && minAlpha <= 0f) 0.08f else 0.16f)
                drawContent()
            }
    ) {
        content()
    }
}

private fun DrawScope.drawGlassHighlight(radiusPx: Float, strength: Float) {
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(Color.White.copy(alpha = strength), Color.Transparent),
            center = Offset(size.width * 0.2f, 0f),
            radius = size.maxDimension * 0.7f
        ),
        cornerRadius = CornerRadius(radiusPx, radiusPx)
    )
}
