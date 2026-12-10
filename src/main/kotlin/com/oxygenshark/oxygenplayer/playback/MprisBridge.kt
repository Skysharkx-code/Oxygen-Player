package com.oxygenshark.oxygenplayer.playback

import com.oxygenshark.oxygenplayer.data.AppPaths
import com.oxygenshark.oxygenplayer.data.Track
import java.io.BufferedWriter
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import javax.swing.SwingUtilities

/**
 * Связь с GNOME через MPRIS: благодаря ей Oxygen Player появляется в панели уведомлений
 * с кнопками «назад / пауза / вперёд». Работает через небольшой Python-скрипт (mpris_bridge.py),
 * которому нужен пакет python3-gobject. Если его нет, приложение работает как обычно, без панели.
 */
class MprisBridge(private val onCommand: (cmd: String, value: Long) -> Unit) {
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var lastSent = ""
    // Всё, что связано с процессом, выполняется в одном фоновом потоке, чтобы не тормозить интерфейс.
    private val io: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "mpris-io").apply { isDaemon = true } }

    fun start() {
        io.execute {
            runCatching {
                val script = File(AppPaths.dataDir, "mpris_bridge.py")
                MprisBridge::class.java.getResourceAsStream("/mpris_bridge.py")?.use { input ->
                    script.outputStream().use { input.copyTo(it) }
                }
                val p = ProcessBuilder("python3", script.absolutePath)
                    .redirectError(ProcessBuilder.Redirect.INHERIT)
                    .start()
                process = p
                writer = p.outputStream.bufferedWriter()
                Thread({
                    p.inputStream.bufferedReader().forEachLine { line -> parseCommand(line) }
                }, "mpris-reader").apply { isDaemon = true }.start()
            }
        }
    }

    /** Отправляет текущее состояние. Вызывается часто, поэтому отправляется только при реальном изменении. */
    fun update(track: Track?, playing: Boolean, positionMs: Long, durationMs: Long, hasNext: Boolean, hasPrev: Boolean) {
        val line = buildString {
            append('{')
            append("\"status\":\"").append(if (track == null) "Stopped" else if (playing) "Playing" else "Paused").append("\",")
            append("\"trackId\":").append(track?.id ?: 0L).append(',')
            append("\"title\":\"").append(escape(track?.title ?: "")).append("\",")
            append("\"artist\":\"").append(escape(track?.artist ?: "")).append("\",")
            append("\"lengthUs\":").append(durationMs * 1000).append(',')
            append("\"positionUs\":").append(positionMs * 1000).append(',')
            append("\"art\":\"").append(escape(track?.coverPath ?: "")).append("\",")
            append("\"canNext\":").append(hasNext).append(',')
            append("\"canPrev\":").append(hasPrev)
            append('}')
        }
        // Позиция меняется каждую секунду, но GNOME она нужна только для прогресса: отправляем раз в секунду.
        val key = line.substringBefore("\"positionUs\"")
        val second = positionMs / 1000
        val dedupe = "$key|$second"
        if (dedupe == lastSent) return
        lastSent = dedupe
        io.execute {
            runCatching {
                writer?.apply {
                    write(line)
                    newLine()
                    flush()
                }
            }
        }
    }

    private fun parseCommand(line: String) {
        val cmd = Regex("\"cmd\":\"(\\w+)\"").find(line)?.groupValues?.get(1) ?: return
        val value = Regex("\"(?:positionUs|offsetUs)\":(-?\\d+)").find(line)?.groupValues?.get(1)?.toLong() ?: 0L
        // Команды приходят из фонового потока, а плеер трогаем только в потоке интерфейса.
        SwingUtilities.invokeLater {
            when (cmd) {
                "seek" -> onCommand("seek", value)
                "seek_rel" -> onCommand("seek_rel", value)
                else -> onCommand(cmd, 0L)
            }
        }
    }

    private fun escape(s: String): String = buildString {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch < ' ') append(String.format("\\u%04x", ch.code)) else append(ch)
            }
        }
    }
}
