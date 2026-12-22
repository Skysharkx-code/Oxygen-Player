package com.oxygenshark.oxygenplayer.data

import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Журнал ошибок приложения: хранит последние записи в памяти и дописывает их в файл
 * `~/.local/share/oxygen-player/oxygen-player.log`. Нужен, чтобы при проблемах со звуком
 * можно было одной кнопкой скопировать отчёт (версия, система, mpv, последние события).
 */
object ErrorLog {
    const val APP_VERSION = "2.1.1"

    private const val MAX_LINES = 500
    private const val MAX_FILE_BYTES = 512 * 1024L

    private val lines = ArrayDeque<String>()
    private val lock = Any()
    private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val file: File by lazy { File(AppPaths.dataDir, "oxygen-player.log") }
    private var fileReady = false
    private var lastKey: String? = null
    private var dupCount = 0

    /** Добавляет запись. [source] — откуда она пришла: "mpv", "player", "app" и т.п. */
    fun log(source: String, message: String) {
        val text = message.trim().replace('\n', ' ').take(600)
        if (text.isEmpty()) return
        val key = "$source|$text"
        synchronized(lock) {
            // Одинаковые подряд идущие сообщения (например, повторяющиеся предупреждения mpv) не засоряют журнал.
            if (key == lastKey) {
                dupCount++
                return
            }
            if (dupCount > 0) {
                addLine("${LocalDateTime.now().format(timeFormat)} [app] предыдущая запись повторилась ещё $dupCount раз")
                dupCount = 0
            }
            lastKey = key
            addLine("${LocalDateTime.now().format(timeFormat)} [$source] $text")
        }
    }

    private fun addLine(line: String) {
        if (lines.size >= MAX_LINES) lines.removeFirst()
        lines.addLast(line)
        appendToFile(line)
    }

    /** Добавляет исключение вместе с первыми строками стека. */
    fun error(source: String, t: Throwable) {
        val trace = t.stackTrace.take(6).joinToString(" | ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        log(source, "${t.javaClass.simpleName}: ${t.message ?: ""} @ $trace")
    }

    fun snapshot(): List<String> = synchronized(lock) { lines.toList() }

    fun clear() {
        synchronized(lock) {
            lines.clear()
            lastKey = null
            dupCount = 0
            runCatching { file.writeText("") }
        }
    }

    /** Готовый отчёт для копирования: сведения о системе и последние записи журнала. Выполняет запуск mpv, вызывать не в UI-потоке. */
    fun report(extra: List<String> = emptyList()): String {
        val sb = StringBuilder()
        sb.appendLine("Oxygen Player $APP_VERSION")
        sb.appendLine("OS: ${System.getProperty("os.name")} ${System.getProperty("os.version")}")
        sb.appendLine("Java: ${System.getProperty("java.version")}")
        sb.appendLine("Session: ${System.getenv("XDG_SESSION_TYPE") ?: "?"} / ${System.getenv("XDG_CURRENT_DESKTOP") ?: "?"}")
        sb.appendLine("mpv: ${commandOutput(1, "mpv", "--version") ?: "не найден"}")
        sb.appendLine("PipeWire: ${commandOutput(3, "pipewire", "--version") ?: "?"}")
        extra.forEach { sb.appendLine(it) }
        sb.appendLine("--- Журнал ---")
        val snap = snapshot()
        if (snap.isEmpty()) sb.appendLine("(пусто)") else snap.forEach { sb.appendLine(it) }
        return sb.toString()
    }

    /** Первые [maxLines] строк вывода команды в одну строку или null, если команда не запускается. */
    private fun commandOutput(maxLines: Int, vararg cmd: String): String? = runCatching {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readLines().take(maxLines).joinToString(" | ") { it.trim() }
        if (!p.waitFor(2, TimeUnit.SECONDS)) p.destroyForcibly()
        out.ifBlank { null }
    }.getOrNull()

    private fun appendToFile(line: String) {
        try {
            if (!fileReady) {
                fileReady = true
                if (file.exists() && file.length() > MAX_FILE_BYTES) {
                    runCatching { file.renameTo(File(file.path + ".old")) }
                }
            }
            file.appendText(line + "\n")
        } catch (_: Throwable) {
            // Журнал не должен ломать приложение.
        }
    }
}
