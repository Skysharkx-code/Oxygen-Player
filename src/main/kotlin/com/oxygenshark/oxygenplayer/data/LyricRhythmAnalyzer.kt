package com.oxygenshark.oxygenplayer.data

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min

/**
 * Языковой фонетико-просодический профиль речевого ритма:
 * - baseSyllablesPerSec: базовый слоговой темп языка (слогов или мор в секунду)
 * - phraseEndStretch: естественное распевание/удлинение последнего слова строки
 * - pulseSharpness: мягкий акцентный контур внутри слова (без резких рывков вперёд)
 * - consonantWeight: вклад стечений согласных в длительность артикуляции слова
 */
enum class LyricLanguage(
    val code: String,
    val baseSyllablesPerSec: Float,
    val phraseEndStretch: Float,
    val pulseSharpness: Float,
    val consonantWeight: Float
) {
    RUSSIAN("RU", baseSyllablesPerSec = 4.6f, phraseEndStretch = 1.22f, pulseSharpness = 0.10f, consonantWeight = 0.14f),
    ENGLISH("EN", baseSyllablesPerSec = 4.1f, phraseEndStretch = 1.18f, pulseSharpness = 0.12f, consonantWeight = 0.16f),
    ROMANCE("ES/FR", baseSyllablesPerSec = 5.4f, phraseEndStretch = 1.12f, pulseSharpness = 0.06f, consonantWeight = 0.08f),
    GERMAN("DE", baseSyllablesPerSec = 4.3f, phraseEndStretch = 1.20f, pulseSharpness = 0.12f, consonantWeight = 0.18f),
    CJK("CJK", baseSyllablesPerSec = 4.5f, phraseEndStretch = 1.14f, pulseSharpness = 0.05f, consonantWeight = 0.04f),
    DEFAULT("INTL", baseSyllablesPerSec = 4.5f, phraseEndStretch = 1.16f, pulseSharpness = 0.09f, consonantWeight = 0.12f)
}

/** Расчётное временное окно одного слова или моры внутри строки с учётом микропаузы на пунктуации. */
data class WordTiming(
    val startChar: Int,
    val endChar: Int,
    val startMs: Long,
    val vocalEndMs: Long,
    val endMs: Long
)

/** Результат автоматического анализа конкретной строки текста. */
data class LineRhythm(
    val startMs: Long,
    val activeEndMs: Long,
    val rawEndMs: Long,
    val wordCount: Int,
    val syllableCount: Int,
    val isInstrumental: Boolean,
    val language: LyricLanguage,
    val cadenceScale: Float,
    val wordTimings: List<WordTiming>
)

/** Сводный профиль речевого ритма всего трека, вычисляемый автоматически при загрузке текста. */
data class LyricRhythmInfo(
    val dominantLanguage: LyricLanguage,
    val calibratedSyllablesPerSec: Float,
    val avgWordsPerLine: Float,
    val totalWords: Int,
    val lines: List<LineRhythm>
) {
    /** Возвращает плавную позицию караоке-подсветки в символах для строки [lineIndex] в момент [clockMs]. */
    fun charPosAt(line: LyricLine, lineIndex: Int, clockMs: Double): Float {
        val lineRhythm = lines.getOrNull(lineIndex)
        val lang = lineRhythm?.language ?: dominantLanguage
        val endMs = lineRhythm?.activeEndMs ?: (line.timeMs + 3500L)

        // Если LRC уже содержит пословные теги <mm:ss.xx>, используем их напрямую с мягкой языковой кривой.
        if (line.words.isNotEmpty()) {
            val words = line.words
            val i = words.indexOfLast { it.second <= clockMs }
            if (i < 0) return 0f
            val (offset, start) = words[i]
            val (nextOffset, rawNextStart) = words.getOrNull(i + 1) ?: (line.text.length to endMs)
            val effectiveNextStart = if (i == words.lastIndex) minOf(rawNextStart, endMs) else rawNextStart
            val span = (effectiveNextStart - start).coerceAtLeast(1L)
            val linear = ((clockMs - start).toFloat() / span).coerceIn(0f, 1f)
            val shaped = shapeProgress(linear, lang.pulseSharpness)
            return offset + (nextOffset - offset) * shaped
        }

        if (lineRhythm == null || lineRhythm.wordTimings.isEmpty()) {
            val span = (endMs - line.timeMs).coerceAtLeast(1L)
            val linear = ((clockMs - line.timeMs).toFloat() / span).coerceIn(0f, 1f)
            return shapeProgress(linear, lang.pulseSharpness) * line.text.length
        }

        if (clockMs <= lineRhythm.startMs) return 0f
        if (clockMs >= lineRhythm.activeEndMs) return line.text.length.toFloat()

        val timings = lineRhythm.wordTimings
        val idx = timings.indexOfLast { it.startMs <= clockMs }.coerceAtLeast(0)
        val wt = timings[idx]
        val nextStartChar = timings.getOrNull(idx + 1)?.startChar ?: line.text.length

        val hasPause = wt.endMs > wt.vocalEndMs
        // Если после слова есть пауза на знаке препинания (точка, запятая, тире),
        // слово заливается до wt.endChar, а во время паузы заливка плавно и монотонно
        // проходит сам знак препинания и пробел до nextStartChar без отскока назад.
        if (hasPause && clockMs >= wt.vocalEndMs) {
            val pauseSpan = (wt.endMs - wt.vocalEndMs).coerceAtLeast(1L)
            val pauseT = ((clockMs - wt.vocalEndMs).toFloat() / pauseSpan).coerceIn(0f, 1f)
            return wt.endChar + (nextStartChar - wt.endChar) * pauseT
        }

        val targetEndChar = if (hasPause) wt.endChar else nextStartChar
        val vocalSpan = (wt.vocalEndMs - wt.startMs).coerceAtLeast(1L)
        val linear = ((clockMs - wt.startMs).toFloat() / vocalSpan).coerceIn(0f, 1f)
        val shaped = shapeProgress(linear, lang.pulseSharpness)
        return wt.startChar + (targetEndChar - wt.startChar) * shaped
    }
}

private fun shapeProgress(linear: Float, sharpness: Float): Float {
    val t = linear.coerceIn(0f, 1f)
    if (sharpness <= 0.005f) return t
    val attackSustain = 1f - (1f - t) * (1f - t)
    return t * (1f - sharpness) + attackSustain * sharpness
}

object LyricRhythmAnalyzer {
    private val cache = ConcurrentHashMap<Long, LyricRhythmInfo>()

    private val EN_FUNCTION_WORDS = setOf(
        "a", "an", "the", "to", "in", "on", "at", "of", "for", "with", "by", "from",
        "and", "or", "but", "so", "if", "as", "is", "am", "are", "was", "were", "be",
        "it", "its", "i", "you", "he", "she", "we", "they", "me", "my", "your", "our",
        "that", "this", "than", "then", "into", "onto", "upon"
    )
    private val RU_CLITICS = setOf(
        "и", "в", "во", "на", "с", "со", "к", "ко", "о", "об", "обо", "у", "из", "изо",
        "за", "по", "не", "ни", "но", "а", "да", "же", "ли", "бы", "б", "я", "ты", "он",
        "мы", "вы", "им", "их", "её", "его", "мне", "мной", "тобой", "себя"
    )
    private val DE_FUNCTION_WORDS = setOf(
        "der", "die", "das", "den", "dem", "des", "und", "ich", "nicht", "ist", "ein",
        "eine", "einer", "eines", "mit", "auf", "für", "wir", "du", "er", "sie", "es",
        "in", "im", "an", "am", "zu", "zum", "zur", "von", "vom", "so", "als", "wie"
    )
    private val ROMANCE_FUNCTION_WORDS = setOf(
        "el", "la", "los", "las", "un", "una", "que", "por", "para", "con", "como", "pero",
        "más", "mi", "tu", "su", "del", "al", "se", "me", "te", "lo", "le", "les", "des",
        "est", "dans", "pour", "pas", "une", "je", "nous", "vous", "che", "non", "per", "il", "gli"
    )
    private val INSTRUMENTAL_MARKERS = setOf(
        "instrumental", "interlude", "intro", "outro", "solo", "break", "music",
        "инструментал", "проигрыш", "вступление", "соло", "музыка"
    )

    private data class WordToken(
        val text: String,
        val startChar: Int,
        val endChar: Int,
        val pauseStrength: Float,
        val isParenthetical: Boolean
    )

    private data class PreparedLine(
        val startMs: Long,
        val nextStartMs: Long?,
        val language: LyricLanguage,
        val isInstrumental: Boolean,
        val tokens: List<WordToken>,
        val weights: FloatArray,
        val totalWeight: Float,
        val syllableCount: Int
    )

    fun analyze(track: Track, lyrics: List<LyricLine>): LyricRhythmInfo {
        val contentHash = lyrics.fold(0) { acc, l ->
            acc * 31 + l.text.hashCode() + (l.timeMs and 0xFFFF).toInt()
        }
        val key = track.id * 37L + contentHash + (track.durationMs and 0xFFFF)
        cache[key]?.let { return it }

        if (lyrics.isEmpty()) {
            return LyricRhythmInfo(
                dominantLanguage = LyricLanguage.DEFAULT,
                calibratedSyllablesPerSec = LyricLanguage.DEFAULT.baseSyllablesPerSec,
                avgWordsPerLine = 0f,
                totalWords = 0,
                lines = emptyList()
            ).also { cache[key] = it }
        }

        // 1. Определяем язык каждой строки и доминирующий язык трека.
        val langCounts = mutableMapOf<LyricLanguage, Int>()
        val lineLanguages = lyrics.map { line ->
            val lang = detectLanguage(line.text)
            if (line.text.isNotBlank() && !isInstrumentalLine(line.text)) {
                langCounts[lang] = (langCounts[lang] ?: 0) + 1
            }
            lang
        }
        val dominantLang = langCounts.maxByOrNull { it.value }?.key ?: LyricLanguage.DEFAULT

        // 2. Разбираем строки на слова/моры и считаем фонетический вес каждого слова.
        val prepared = ArrayList<PreparedLine>(lyrics.size)
        val observedRates = mutableListOf<Float>()
        var totalWords = 0
        var nonEmptyLines = 0

        for (i in lyrics.indices) {
            val line = lyrics[i]
            val lang = lineLanguages[i]
            val startMs = line.timeMs
            val nextStartMs = lyrics.getOrNull(i + 1)?.timeMs
            val instrumental = isInstrumentalLine(line.text)
            val tokens = if (instrumental) emptyList() else tokenizeLine(line.text)

            if (tokens.isNotEmpty()) {
                totalWords += tokens.size
                nonEmptyLines++
            }

            val weights = FloatArray(tokens.size)
            var totalWeight = 0f
            var syllableSum = 0
            for (wIdx in tokens.indices) {
                val tok = tokens[wIdx]
                val syl = countSyllables(tok.text, lang)
                syllableSum += syl
                val w = computeWordWeight(
                    word = tok.text,
                    syllables = syl,
                    lang = lang,
                    isFirst = wIdx == 0,
                    isLast = wIdx == tokens.lastIndex,
                    pauseStrength = tok.pauseStrength,
                    isParenthetical = tok.isParenthetical
                )
                weights[wIdx] = w
                totalWeight += w
            }

            // Учитываем все обычные строки (от 0.8 до 8.5 с) без перекоса в сторону самых быстрых строк.
            if (!instrumental && tokens.isNotEmpty() && nextStartMs != null) {
                val gapSec = (nextStartMs - startMs) / 1000f
                if (gapSec in 0.8f..8.5f) {
                    val observedRate = (totalWeight / gapSec).coerceIn(1.8f, 10.5f)
                    observedRates += observedRate
                }
            }

            prepared += PreparedLine(
                startMs = startMs,
                nextStartMs = nextStartMs,
                language = lang,
                isInstrumental = instrumental,
                tokens = tokens,
                weights = weights,
                totalWeight = totalWeight,
                syllableCount = syllableSum
            )
        }

        // Медианный вокальный темп трека (сбалансированный с базовым темпом языка).
        val trackCalibrationRatio = if (observedRates.size >= 3) {
            val sorted = observedRates.sorted()
            val medianObserved = sorted[sorted.size / 2]
            val blended = medianObserved * 0.70f + dominantLang.baseSyllablesPerSec * 0.30f
            (blended / dominantLang.baseSyllablesPerSec).coerceIn(0.55f, 1.50f)
        } else {
            1.0f
        }
        val calibratedSps = dominantLang.baseSyllablesPerSec * trackCalibrationRatio

        // 3. Строим границы строк: заливка идёт равномерно по словам до конца вокальной фразы,
        //    не убегая раньше певца и не зависая в ожидании следующей строки.
        val analyzedLines = ArrayList<LineRhythm>(prepared.size)
        for (i in prepared.indices) {
            val p = prepared[i]
            val effectiveSps = p.language.baseSyllablesPerSec * trackCalibrationRatio

            if (p.tokens.isEmpty()) {
                val fallbackEnd = p.nextStartMs
                    ?: if (track.durationMs > p.startMs) min(track.durationMs, p.startMs + 3000L) else (p.startMs + 2500L)
                val rawEnd = max(fallbackEnd, p.startMs + 120L)
                analyzedLines += LineRhythm(
                    startMs = p.startMs,
                    activeEndMs = rawEnd,
                    rawEndMs = rawEnd,
                    wordCount = 0,
                    syllableCount = 0,
                    isInstrumental = p.isInstrumental,
                    language = p.language,
                    cadenceScale = 1f,
                    wordTimings = emptyList()
                )
                continue
            }

            val expectedVocalMs = ((p.totalWeight / effectiveSps) * 1000f)
                .toLong()
                .coerceAtLeast(600L)

            val rawEndMs: Long
            val activeEndMs: Long
            if (p.nextStartMs != null) {
                rawEndMs = max(p.nextStartMs, p.startMs + 120L)
                val rawGapMs = rawEndMs - p.startMs
                // Обрезаем хвост ТОЛЬКО если между строками действительно длинный инструментальный проигрыш
                // (> 8.5 секунд и более чем в 3 раза длиннее самой фразы). В обычных строках песни
                // вокал с распевом занимает всё окно до следующей строки [startMs .. nextStartMs].
                activeEndMs = if (rawGapMs > 8500L && rawGapMs > (expectedVocalMs * 3.0f).toLong()) {
                    val sustainedPhraseMs = max((expectedVocalMs * 2.1f).toLong(), 4200L)
                    p.startMs + min(rawGapMs - 400L, sustainedPhraseMs)
                } else {
                    rawEndMs
                }
            } else {
                val boundedTail = if (track.durationMs > p.startMs + 400L) {
                    min(expectedVocalMs.coerceIn(1400L, 6500L), track.durationMs - p.startMs)
                } else {
                    expectedVocalMs.coerceIn(1400L, 6500L)
                }
                rawEndMs = p.startMs + boundedTail.coerceAtLeast(400L)
                activeEndMs = rawEndMs
            }

            val actualActiveSpan = (activeEndMs - p.startMs).coerceAtLeast(120L)
            val cadenceScale = (expectedVocalMs.toFloat() / actualActiveSpan.toFloat()).coerceIn(0.4f, 3.0f)

            val wordTimings = ArrayList<WordTiming>(p.tokens.size)
            var cursorMs = p.startMs.toFloat()
            val safeTotalWeight = p.totalWeight.coerceAtLeast(0.001f)

            for (wIdx in p.tokens.indices) {
                val tok = p.tokens[wIdx]
                val slotMs = (p.weights[wIdx] / safeTotalWeight) * actualActiveSpan
                val wStart = cursorMs.toLong()
                val wEnd = if (wIdx == p.tokens.lastIndex) {
                    activeEndMs
                } else {
                    (cursorMs + slotMs).toLong().coerceAtLeast(wStart + 1L)
                }

                // Небольшая микропауза на запятых/тире (до 14% слота), чтобы слово не обрывалось, а мягко переходило.
                val totalSlotSpan = (wEnd - wStart).coerceAtLeast(1L)
                val pauseRatio = if (wIdx < p.tokens.lastIndex && tok.pauseStrength > 0f && totalSlotSpan >= 240L) {
                    (0.09f * tok.pauseStrength).coerceAtMost(0.14f)
                } else {
                    0f
                }
                val vocalEnd = if (pauseRatio > 0f) {
                    (wEnd - (totalSlotSpan * pauseRatio).toLong()).coerceIn(wStart + 1L, wEnd)
                } else {
                    wEnd
                }

                wordTimings += WordTiming(
                    startChar = tok.startChar,
                    endChar = tok.endChar,
                    startMs = wStart,
                    vocalEndMs = vocalEnd,
                    endMs = wEnd
                )
                cursorMs += slotMs
            }

            analyzedLines += LineRhythm(
                startMs = p.startMs,
                activeEndMs = activeEndMs,
                rawEndMs = rawEndMs,
                wordCount = p.tokens.size,
                syllableCount = p.syllableCount,
                isInstrumental = false,
                language = p.language,
                cadenceScale = cadenceScale,
                wordTimings = wordTimings
            )
        }

        val avgWords = if (nonEmptyLines > 0) totalWords.toFloat() / nonEmptyLines else 0f
        return LyricRhythmInfo(
            dominantLanguage = dominantLang,
            calibratedSyllablesPerSec = calibratedSps,
            avgWordsPerLine = avgWords,
            totalWords = totalWords,
            lines = analyzedLines
        ).also { cache[key] = it }
    }

    fun clear(trackId: Long) {
        cache.keys.removeIf { (it - (it and 0xFFFF)) / 37L == trackId }
    }

    private fun isInstrumentalLine(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return true
        val stripped = trimmed.trim('[', ']', '(', ')', '*', '♪', '♫', '-', '—', ' ', '.')
        if (stripped.isEmpty()) return true
        return stripped.lowercase() in INSTRUMENTAL_MARKERS
    }

    /** Определяет язык строки по письменности, диакритике и служебным маркерам. */
    fun detectLanguage(text: String): LyricLanguage {
        if (text.isBlank()) return LyricLanguage.DEFAULT
        var cyrillic = 0
        var cjk = 0
        var latin = 0
        var germanChars = 0
        var romanceChars = 0

        for (ch in text) {
            when {
                ch in '\u0400'..'\u04FF' -> cyrillic++
                ch in '\u3040'..'\u30FF' || ch in '\u4E00'..'\u9FFF' || ch in '\uAC00'..'\uD7AF' -> cjk++
                ch in 'A'..'Z' || ch in 'a'..'z' -> latin++
                ch in "äöüßÄÖÜ" -> {
                    latin++
                    germanChars++
                }
                ch in "áéíóúñüàèùçêôãõÁÉÍÓÚÑÜÀÈÙÇÊÔÃÕ" -> {
                    latin++
                    romanceChars++
                }
            }
        }

        val totalLetters = cyrillic + cjk + latin
        if (totalLetters == 0) return LyricLanguage.DEFAULT
        if (cjk * 3 >= totalLetters) return LyricLanguage.CJK
        if (cyrillic * 2 >= totalLetters) return LyricLanguage.RUSSIAN

        val lowerWords = text.lowercase()
            .split(Regex("""[^\p{L}']+"""))
            .filter { it.isNotEmpty() }

        if (germanChars > 0 || lowerWords.count { it in DE_FUNCTION_WORDS } >= 2) {
            return LyricLanguage.GERMAN
        }
        if (romanceChars > 0 || lowerWords.count { it in ROMANCE_FUNCTION_WORDS } >= 2) {
            return LyricLanguage.ROMANCE
        }
        if (latin > 0) {
            return LyricLanguage.ENGLISH
        }
        return LyricLanguage.DEFAULT
    }

    private fun isCjkChar(ch: Char): Boolean =
        ch in '\u3040'..'\u30FF' || ch in '\u4E00'..'\u9FFF' || ch in '\uAC00'..'\uD7AF'

    private fun isSmallKana(ch: Char): Boolean =
        ch in "ゃゅょぁぃぅぇぉっャュョァィゥェォッー"

    /** Разбивает строку на слова (или моры для CJK) с учётом пунктуационных пауз и бэк-вокала в скобках. */
    private fun tokenizeLine(text: String): List<WordToken> {
        val tokens = mutableListOf<WordToken>()
        val n = text.length
        var i = 0
        var parenDepth = 0

        while (i < n) {
            val ch = text[i]
            if (ch == '(' || ch == '[') {
                parenDepth++
                i++
                continue
            } else if (ch == ')' || ch == ']') {
                if (parenDepth > 0) parenDepth--
                i++
                continue
            }

            if (isCjkChar(ch)) {
                val start = i
                i++
                while (i < n && isSmallKana(text[i])) i++
                val pause = readTrailingPause(text, i)
                tokens += WordToken(
                    text = text.substring(start, i),
                    startChar = start,
                    endChar = i,
                    pauseStrength = pause,
                    isParenthetical = parenDepth > 0
                )
            } else if (ch.isLetterOrDigit()) {
                val start = i
                i++
                while (i < n && (text[i].isLetterOrDigit() || text[i] == '\'' || text[i] == '’' || text[i] == '-')) {
                    i++
                }
                val pause = readTrailingPause(text, i)
                tokens += WordToken(
                    text = text.substring(start, i),
                    startChar = start,
                    endChar = i,
                    pauseStrength = pause,
                    isParenthetical = parenDepth > 0
                )
            } else {
                i++
            }
        }
        return tokens
    }

    private fun readTrailingPause(text: String, pos: Int): Float {
        if (pos >= text.length) return 0f
        return when (text[pos]) {
            ',', ';', ':' -> 0.85f
            '—', '–', '…' -> 1.15f
            '.', '!', '?' -> 1.25f
            else -> 0f
        }
    }

    private fun countSyllables(word: String, lang: LyricLanguage): Int {
        if (lang == LyricLanguage.CJK) return 1
        val lower = word.lowercase()
        val vowels = when (lang) {
            LyricLanguage.RUSSIAN -> "аеёиоуыэюя"
            LyricLanguage.GERMAN -> "aeiouyäöü"
            LyricLanguage.ROMANCE -> "aeiouyáéíóúüàèùêôãõ"
            else -> "aeiouy"
        }
        var count = 0
        var prevVowel = false
        for (ch in lower) {
            val isV = ch in vowels
            if (isV && !prevVowel) count++
            prevVowel = isV
        }
        if (lang == LyricLanguage.ENGLISH && lower.length > 3 && lower.endsWith('e') && !lower.endsWith("le") && count > 1) {
            count--
        }
        if (lang == LyricLanguage.ROMANCE && (lower.contains('\'') || lower.contains('’')) && count > 1) {
            val prefix = lower.substringBefore('\'').substringBefore('’')
            if (prefix.length <= 2) count--
        }
        return max(1, count)
    }

    private fun maxConsonantCluster(word: String, lang: LyricLanguage): Int {
        if (lang == LyricLanguage.CJK) return 0
        val vowels = "aeiouyäöüáéíóúàèùêôãõаеёиоуыэюя"
        var maxRun = 0
        var run = 0
        for (ch in word.lowercase()) {
            if (ch.isLetter() && ch !in vowels) {
                run++
                if (run > maxRun) maxRun = run
            } else {
                run = 0
            }
        }
        return maxRun
    }

    private fun computeWordWeight(
        word: String,
        syllables: Int,
        lang: LyricLanguage,
        isFirst: Boolean,
        isLast: Boolean,
        pauseStrength: Float,
        isParenthetical: Boolean
    ): Float {
        val lower = word.lowercase()
        val syl = syllables.toFloat()
        val cluster = maxConsonantCluster(word, lang)
        val clusterBonus = if (cluster >= 3) (cluster - 2) * lang.consonantWeight else 0f

        var weight = when (lang) {
            LyricLanguage.ENGLISH -> {
                val base = 0.62f + syl * 0.86f + clusterBonus
                if (lower in EN_FUNCTION_WORDS) base * 0.72f else base
            }
            LyricLanguage.RUSSIAN -> {
                val base = 0.68f + syl * 0.90f + clusterBonus
                if (lower in RU_CLITICS) base * 0.68f else base
            }
            LyricLanguage.ROMANCE -> {
                0.36f + syl * 0.96f + clusterBonus
            }
            LyricLanguage.GERMAN -> {
                val base = 0.72f + syl * 0.92f + clusterBonus
                if (lower in DE_FUNCTION_WORDS) base * 0.74f else base
            }
            LyricLanguage.CJK -> {
                1.0f
            }
            LyricLanguage.DEFAULT -> {
                0.64f + syl * 0.88f + clusterBonus
            }
        }

        if (isParenthetical) weight *= 0.86f
        if (isFirst) weight *= 1.03f
        if (isLast) weight *= lang.phraseEndStretch
        if (pauseStrength > 0f && !isLast) weight *= (1f + 0.14f * pauseStrength)
        return weight.coerceAtLeast(0.32f)
    }
}
