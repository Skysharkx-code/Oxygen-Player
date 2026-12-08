package com.oxygenshark.oxygenplayer.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Оттенок Liquid Glass: цвет акцента и три точки градиента фона.
 * Пресеты взяты из Android-версии, свой цвет строится через [customTint].
 */
data class Tint(
    val id: String,
    val title: String,
    val swatch: Color,
    val center: Color,
    val mid: Color,
    val edge: Color,
    /** Светлый оттенок: иконки боковой панели на нём чёрные. */
    val light: Boolean = false
)

val presetTints: List<Tint> = listOf(
    Tint("mint", "Mint", Color(0xFF1FA58A), Color(0xFF1B3B36), Color(0xFF1E1338), Color(0xFF070709)),
    Tint("ocean", "Ocean", Color(0xFF2E8BFF), Color(0xFF16406E), Color(0xFF0E1C36), Color(0xFF05080F)),
    Tint("violet", "Violet", Color(0xFF9B6BFF), Color(0xFF2E1B52), Color(0xFF1A1030), Color(0xFF070709)),
    Tint("graphite", "Graphite", Color(0xFF9AA0A6), Color(0xFF30353A), Color(0xFF1A1D21), Color(0xFF0A0B0D)),
    Tint("black", "Black", Color(0xFF101010), Color(0xFF1C1C1C), Color(0xFF0B0B0B), Color(0xFF000000)),
    Tint("sky", "Sky", Color(0xFF5EC8FF), Color(0xFF1C3F55), Color(0xFF0F2433), Color(0xFF05090D)),
    Tint("cyan", "Cyan", Color(0xFF2EE6D6), Color(0xFF144443), Color(0xFF0C2A2B), Color(0xFF050B0B)),
    Tint("forest", "Forest", Color(0xFF3E8E4A), Color(0xFF1C3A22), Color(0xFF10201A), Color(0xFF060A07)),
    Tint("amber", "Amber", Color(0xFFFFB347), Color(0xFF4A3414), Color(0xFF2A1D0C), Color(0xFF0A0806)),
    Tint("mocha", "Mocha", Color(0xFFA47551), Color(0xFF3A2A20), Color(0xFF24190F), Color(0xFF080605)),
    Tint("sakura", "Sakura", Color(0xFFE88FB0), Color(0xFF4A2433), Color(0xFF2A1420), Color(0xFF0A0708)),
    Tint("crimson", "Crimson", Color(0xFFD9364A), Color(0xFF4A1820), Color(0xFF2A0F16), Color(0xFF080405)),
    Tint("white", "White", Color(0xFFF4F4F4), Color(0xFFFFFFFF), Color(0xFFE4E4E6), Color(0xFFC9CBD0), light = true),
    Tint("lime", "Lime", Color(0xFFB5E655), Color(0xFF2F4A1A), Color(0xFF1C2D10), Color(0xFF080C05)),
    Tint("coral", "Coral", Color(0xFFFF6F61), Color(0xFF4D1E1B), Color(0xFF2D1110), Color(0xFF090404)),
    Tint("lavender", "Lavender", Color(0xFFB8A1FF), Color(0xFF2B224D), Color(0xFF18132E), Color(0xFF06050B)),
    Tint("gold", "Gold", Color(0xFFFFD54F), Color(0xFF473A12), Color(0xFF29210A), Color(0xFF090804)),
    Tint("emerald", "Emerald", Color(0xFF10B981), Color(0xFF103F30), Color(0xFF09261D), Color(0xFF030A08)),
    Tint("cobalt", "Cobalt", Color(0xFF3B82F6), Color(0xFF142A54), Color(0xFF0C1933), Color(0xFF04070D)),
    Tint("rose", "Rose", Color(0xFFF43F5E), Color(0xFF4B1421), Color(0xFF2C0B14), Color(0xFF090305)),
    Tint("turquoise", "Turquoise", Color(0xFF06B6D4), Color(0xFF103E4A), Color(0xFF09252D), Color(0xFF03090B)),
    Tint("peach", "Peach", Color(0xFFFF9E7D), Color(0xFF4D2B1F), Color(0xFF2E1912), Color(0xFF0A0605)),
    Tint("indigo", "Indigo", Color(0xFF6366F1), Color(0xFF1E2052), Color(0xFF121333), Color(0xFF04050D)),
    Tint("magenta", "Magenta", Color(0xFFE879F9), Color(0xFF451C4D), Color(0xFF29102E), Color(0xFF08040A))
)

/** Свой цвет: градиент строится затемнением акцентного цвета. */
fun customTint(swatch: Color): Tint = Tint(
    id = "custom",
    title = "Свой",
    swatch = swatch,
    center = lerp(swatch, Color.Black, 0.75f),
    mid = lerp(swatch, Color.Black, 0.85f),
    edge = lerp(swatch, Color.Black, 0.94f)
)

/** Ищет оттенок по id. Для "custom:#RRGGBB" строит свой цвет, для неизвестного id возвращает Mint. */
fun resolveTint(id: String): Tint {
    if (id.startsWith("custom:")) {
        parseHex(id.removePrefix("custom:"))?.let { return customTint(it) }
    }
    return presetTints.firstOrNull { it.id == id } ?: presetTints.first()
}

/** Разбирает #RRGGBB или RRGGBB. Возвращает null при ошибке. */
fun parseHex(text: String): Color? {
    val hex = text.trim().removePrefix("#")
    if (hex.length != 6) return null
    val value = hex.toLongOrNull(16) ?: return null
    return Color(0xFF000000L or value)
}
