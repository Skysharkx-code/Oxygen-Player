package com.oxygenshark.oxygenplayer.data

/**
 * Строка текста с временем начала в миллисекундах.
 * words — тайминги по словам (если есть): пары (смещение символа, время в мс).
 * timed — true, если у строки есть реальный таймкод из LRC; false для обычного текста без таймингов.
 */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val words: List<Pair<Int, Long>> = emptyList(),
    val timed: Boolean = true
)

private val lineTag = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
private val wordTag = Regex("""<(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?>""")

private fun MatchResult.millis(): Long {
    val minutes = groupValues[1].toLong()
    val seconds = groupValues[2].toLong()
    val fraction = groupValues[3]
    val ms = if (fraction.isEmpty()) 0L else fraction.padEnd(3, '0').toLong()
    return minutes * 60_000 + seconds * 1000 + ms
}

/**
 * Разбирает текст с таймкодами (LRC) или обычный текст без таймкодов (plain).
 * Если в тексте есть таймкоды [mm:ss.xx] — возвращает синхронизированные строки.
 * Если таймкодов нет — возвращает непустые строки с timed = false, чтобы обычный текст тоже отображался в плеере.
 */
fun parseLyrics(raw: String): List<LyricLine> {
    if (raw.isBlank()) return emptyList()
    val result = mutableListOf<LyricLine>()
    for (line in raw.lines()) {
        val tags = lineTag.findAll(line).toList()
        if (tags.isEmpty()) continue
        val body = line.substring(tags.last().range.last + 1).trim()

        val words = mutableListOf<Pair<Int, Long>>()
        val plain = StringBuilder()
        var pos = 0
        for (m in wordTag.findAll(body)) {
            plain.append(body, pos, m.range.first)
            words += plain.length to m.millis()
            pos = m.range.last + 1
        }
        plain.append(body, pos, body.length)
        val text = plain.toString().trimEnd()

        for (tag in tags) {
            result += LyricLine(tag.millis(), text, words, timed = true)
        }
    }
    if (result.isNotEmpty()) return result.sortedBy { it.timeMs }

    // Обычный текст без таймкодов: отдаём каждую строку с timed = false
    return raw.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .mapIndexed { idx, text -> LyricLine(timeMs = idx * 3000L, text = text, timed = false) }
}

/** Индекс строки, которая звучит сейчас. -1, если текст ещё не начался. */
fun currentLyricIndex(lines: List<LyricLine>, positionMs: Long): Int {
    var index = -1
    for (i in lines.indices) {
        if (lines[i].timeMs <= positionMs) index = i else break
    }
    return index
}

/**
 * Позиция заливки в символах строки. По словам, если есть тайминги, иначе по времени строки.
 */
fun karaokeCharPos(line: LyricLine, endMs: Long, clockMs: Long): Float {
    val words = line.words
    if (words.isEmpty()) {
        val span = (endMs - line.timeMs).coerceAtLeast(1L)
        val f = ((clockMs - line.timeMs).toFloat() / span).coerceIn(0f, 1f)
        return f * line.text.length
    }
    val i = words.indexOfLast { it.second <= clockMs }
    if (i < 0) return 0f
    val (offset, start) = words[i]
    val (nextOffset, nextStart) = words.getOrNull(i + 1) ?: (line.text.length to endMs)
    val f = ((clockMs - start).toFloat() / (nextStart - start).coerceAtLeast(1L)).coerceIn(0f, 1f)
    return offset + (nextOffset - offset) * f
}
