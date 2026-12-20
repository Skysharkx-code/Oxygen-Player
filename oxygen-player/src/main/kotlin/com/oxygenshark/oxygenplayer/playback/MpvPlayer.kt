package com.oxygenshark.oxygenplayer.playback

import com.oxygenshark.oxygenplayer.data.ErrorLog
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Проигрыватель звука на mpv.
 *
 * mpv запускается отдельным процессом (`--idle`, без окна) и управляется через JSON IPC по unix-сокету.
 * Вывод звука идёт напрямую в PipeWire (`--ao=pipewire`, запасные: pulse, alsa). Процесс живёт между треками,
 * поэтому звуковой поток не пересоздаётся на каждый трек.
 *
 * Для кроссфейда используется второй процесс mpv: он создаётся лениво и остаётся запасным, роли меняются местами.
 *
 * Публичный интерфейс совпадает с прежним VlcPlayer, чтобы PlaybackController почти не менялся.
 */
class MpvPlayer(
    private val onFinished: () -> Unit,
    private val onTimeChanged: (Long) -> Unit = {},
    private val onError: (String) -> Unit = {},
    /** mpv сам перешёл к заранее подготовленному следующему треку (бесшовное воспроизведение). */
    private val onAdvanced: () -> Unit = {},
    initialAudioDevice: String = "auto"
) {
    /** Неизменяемый снимок ролей каналов: читается из любых потоков без блокировок. */
    private class State(val primary: MpvChannel, val secondary: MpvChannel?, val crossfading: Boolean)

    // Все команды управления выполняются в одном потоке, чтобы порядок play/stop/seek/volume сохранялся.
    private val exec = Executors.newSingleThreadExecutor { r ->
        Thread(r, "oxygen-mpv-control").apply { isDaemon = true }
    }
    private val channelCounter = AtomicInteger(0)
    private val allChannels = CopyOnWriteArrayList<MpvChannel>()
    private val stateLock = Any()

    @Volatile
    private var pendingVolume = 80
    @Volatile
    private var audioDevice = initialAudioDevice
    @Volatile
    private var playGeneration = 0L

    private val shutdownHook = Thread({ allChannels.forEach { it.shutdown(waitForExit = false) } }, "oxygen-mpv-shutdown")

    @Volatile
    private var st: State

    init {
        killStaleProcesses()
        val first = newChannel()
        st = State(first, null, false)
        runCatching { Runtime.getRuntime().addShutdownHook(shutdownHook) }
    }

    private fun newChannel(): MpvChannel {
        val n = channelCounter.incrementAndGet()
        val path = File(socketDir(), "oxygen-mpv-${ProcessHandle.current().pid()}-$n.sock").absolutePath
        val ch = MpvChannel(
            id = n,
            socketPath = path,
            startVolume = pendingVolume,
            audioDevice = audioDevice,
            onTime = { c, ms -> handleTime(c, ms) },
            onEof = { c -> handleEof(c) },
            onAdvance = { c -> handleAdvance(c) },
            onFileError = { c, msg -> handleFileError(c, msg) }
        )
        ch.start()
        allChannels.add(ch)
        return ch
    }

    private fun updateState(f: (State) -> State): State = synchronized(stateLock) {
        val next = f(st)
        st = next
        next
    }

    private fun handleTime(ch: MpvChannel, ms: Long) {
        val s = st
        if (!s.crossfading && ch === s.primary) {
            onTimeChanged(ms)
        } else if (s.crossfading && ch === s.secondary) {
            onTimeChanged(ms)
        }
    }

    private fun handleEof(ch: MpvChannel) {
        val s = st
        if (!s.crossfading && ch === s.primary) {
            onFinished()
        }
    }

    private fun handleAdvance(ch: MpvChannel) {
        val s = st
        if (!s.crossfading && ch === s.primary) {
            onAdvanced()
        }
    }

    private fun handleFileError(ch: MpvChannel, message: String) {
        val s = st
        if (ch === s.primary || ch === s.secondary) {
            ErrorLog.log("mpv", message)
            onError(message)
        }
    }

    /** Запускает трек. Процесс mpv уже работает, поэтому старт почти мгновенный. */
    fun play(path: String) {
        val gen = ++playGeneration
        val vol = pendingVolume
        // Сразу сбрасываем кэш времени, чтобы интерфейс не подхватил позицию предыдущего трека.
        st.primary.resetState()
        exec.execute {
            if (gen != playGeneration) return@execute
            try {
                var s = st
                if (s.crossfading) {
                    s.secondary?.stopPlayback()
                    s = updateState { State(it.primary, it.secondary, false) }
                }
                var ch = s.primary
                if (ch.isDead) {
                    ch.shutdown(waitForExit = false)
                    allChannels.remove(ch)
                    val fresh = newChannel()
                    updateState { State(fresh, it.secondary, false) }
                    ch = fresh
                }
                ch.load(path, vol)
            } catch (e: Throwable) {
                ErrorLog.error("mpv", e)
                onError(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun pause(paused: Boolean) {
        exec.execute {
            val s = st
            s.primary.setPause(paused)
            if (s.crossfading) s.secondary?.setPause(paused)
        }
    }

    fun stop() {
        ++playGeneration
        exec.execute {
            val s = st
            if (s.crossfading) {
                s.secondary?.stopPlayback()
                updateState { State(it.primary, it.secondary, false) }
            }
            s.primary.stopPlayback()
        }
    }

    fun seek(ms: Long) {
        exec.execute {
            if (st.crossfading) completeCrossfadeInternal()
            st.primary.seek(ms)
        }
    }

    fun setVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        pendingVolume = clamped
        if (!st.crossfading) {
            exec.execute {
                if (!st.crossfading) st.primary.setVolume(clamped)
            }
        }
    }

    /**
     * Готовит следующий трек для бесшовного перехода: mpv сам начнёт его сразу после конца текущего.
     * null — отменить подготовку. При включённом кроссфейде подготовка не нужна.
     */
    fun preloadNext(path: String?) {
        exec.execute {
            val s = st
            if (s.crossfading) return@execute
            if (path == null) s.primary.clearPreload() else s.primary.preloadNext(path)
        }
    }

    /** Меняет устройство вывода на лету во всех процессах mpv. "auto" — выбор системы. */
    fun useAudioDevice(name: String) {
        audioDevice = name
        exec.execute {
            allChannels.forEach { if (!it.isDead) it.useAudioDevice(name) }
        }
    }

    /** Заранее поднимает второй процесс mpv, чтобы первый кроссфейд не ждал его запуска. */
    fun warmUp() {
        exec.execute {
            runCatching {
                val existing = st.secondary
                if (existing == null || existing.isDead) {
                    existing?.shutdown(waitForExit = false)
                    if (existing != null) allChannels.remove(existing)
                    val sec = newChannel()
                    updateState { State(it.primary, sec, it.crossfading) }
                }
            }
        }
    }

    /** Запускает следующий трек во втором процессе mpv с заданной громкостью для плавного кроссфейда. */
    fun startCrossfade(nextPath: String, initialPercent: Int) {
        val gen = ++playGeneration
        val initVol = initialPercent.coerceIn(0, 100)
        updateState { State(it.primary, it.secondary, true) }
        exec.execute {
            if (gen != playGeneration) return@execute
            try {
                st.primary.clearPreload()
                val existing = st.secondary
                val sec: MpvChannel = if (existing == null || existing.isDead) {
                    existing?.shutdown(waitForExit = false)
                    if (existing != null) allChannels.remove(existing)
                    val created = newChannel()
                    updateState { State(it.primary, created, it.crossfading) }
                    created
                } else {
                    existing
                }
                sec.load(nextPath, initVol)
            } catch (e: Throwable) {
                updateState { State(it.primary, it.secondary, false) }
                ErrorLog.error("mpv", e)
                onError(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** Обновляет баланс громкости между уходящим и входящим треками. */
    fun setCrossfadeVolumes(outgoingPercent: Int, incomingPercent: Int) {
        if (!st.crossfading) return
        val outVol = outgoingPercent.coerceIn(0, 100)
        val inVol = incomingPercent.coerceIn(0, 100)
        exec.execute {
            val s = st
            if (!s.crossfading) return@execute
            s.primary.setVolume(outVol)
            s.secondary?.setVolume(inVol)
        }
    }

    private fun completeCrossfadeInternal() {
        val s = st
        if (!s.crossfading) return
        val next = s.secondary
        if (next == null) {
            updateState { State(it.primary, it.secondary, false) }
            return
        }
        val old = s.primary
        // Одним снимком: новый трек становится основным, старый процесс остаётся запасным для следующего кроссфейда.
        updateState { State(next, old, false) }
        old.stopPlayback()
        next.setVolume(pendingVolume)
    }

    /** Завершает кроссфейд: останавливает старый трек и делает новый основным. */
    fun completeCrossfade() {
        if (!st.crossfading) return
        exec.execute { completeCrossfadeInternal() }
    }

    /** Отменяет незавершённый кроссфейд (например, при ручном переключении трека). */
    fun cancelCrossfade() {
        if (!st.crossfading) return
        val s = updateState { State(it.primary, it.secondary, false) }
        exec.execute { s.secondary?.stopPlayback() }
    }

    /** Позиция активного трека в мс или -1, если mpv ещё не сообщил время нового трека. */
    val positionMs: Long
        get() {
            val s = st
            val ch = if (s.crossfading) s.secondary else s.primary
            return ch?.posMs ?: -1L
        }

    val durationMs: Long
        get() {
            val s = st
            val ch = if (s.crossfading) s.secondary else s.primary
            return ch?.durMs ?: 0L
        }

    fun isPlaying(): Boolean {
        val s = st
        val ch = (if (s.crossfading) s.secondary else s.primary) ?: return false
        return !ch.isDead && !ch.paused && ch.posMs >= 0L
    }

    fun release() {
        ++playGeneration
        exec.shutdownNow()
        allChannels.forEach { it.shutdown(waitForExit = true) }
        allChannels.clear()
        runCatching { Runtime.getRuntime().removeShutdownHook(shutdownHook) }
    }

    companion object {
        fun socketDir(): File {
            val xdg = System.getenv("XDG_RUNTIME_DIR")
            if (!xdg.isNullOrBlank() && File(xdg).isDirectory) return File(xdg)
            return File(System.getProperty("java.io.tmpdir"))
        }

        /**
         * Если приложение было убито без нормального выхода, его процессы mpv остаются работать.
         * Находим сокеты от уже не существующих экземпляров приложения и гасим их процессы mpv.
         */
        private fun killStaleProcesses() {
            runCatching {
                val files = socketDir().listFiles { f ->
                    f.name.startsWith("oxygen-mpv-") && f.name.endsWith(".sock")
                } ?: return@runCatching
                for (f in files) {
                    val pid = f.name.removePrefix("oxygen-mpv-").substringBefore('-').toLongOrNull() ?: continue
                    if (ProcessHandle.of(pid).isPresent) continue // тот экземпляр приложения ещё жив
                    val needle = "--input-ipc-server=" + f.absolutePath
                    ProcessHandle.allProcesses().forEach { ph ->
                        val args = ph.info().arguments().orElse(null)
                        if (args != null && args.any { it == needle }) ph.destroy()
                    }
                    f.delete()
                }
            }
        }
    }
}

/** Один процесс mpv и соединение с ним по JSON IPC. */
private class MpvChannel(
    val id: Int,
    private val socketPath: String,
    private val startVolume: Int,
    private val audioDevice: String,
    private val onTime: (MpvChannel, Long) -> Unit,
    private val onEof: (MpvChannel) -> Unit,
    private val onAdvance: (MpvChannel) -> Unit,
    private val onFileError: (MpvChannel, String) -> Unit
) {
    @Volatile
    var posMs: Long = -1L
    @Volatile
    var durMs: Long = 0L
    @Volatile
    var paused: Boolean = false

    /** В плейлисте mpv после текущего файла стоит подготовленный следующий. */
    @Volatile
    var preloaded: Boolean = false

    @Volatile
    private var closed = false
    @Volatile
    private var failed = false
    @Volatile
    private var socket: SocketChannel? = null
    private var process: Process? = null
    private val ready = CountDownLatch(1)
    private val requestId = AtomicInteger(1)
    private val writeLock = Any()

    val isDead: Boolean
        get() = closed || failed || process?.isAlive == false

    fun start() {
        val cmd = ArrayList<String>(listOf(
            "mpv",
            "--no-config",
            "--idle=yes",
            "--no-video",
            "--no-terminal",
            "--really-quiet",
            "--force-window=no",
            "--audio-display=no",
            "--load-scripts=no",
            "--ytdl=no",
            "--no-input-default-bindings",
            "--ao=pipewire,pulse,alsa,",
            "--audio-client-name=Oxygen Player",
            "--volume-max=100",
            "--volume=$startVolume",
            "--gapless-audio=yes",
            "--input-ipc-server=$socketPath"
        ))
        if (audioDevice.isNotBlank() && audioDevice != "auto") cmd.add("--audio-device=$audioDevice")
        val pb = ProcessBuilder(cmd)
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD)
        pb.redirectError(ProcessBuilder.Redirect.DISCARD)
        val p = pb.start() // IOException, если mpv не установлен
        process = p
        runCatching { p.outputStream.close() }
        val reader = Thread({ connectAndRead() }, "oxygen-mpv-reader-$id")
        reader.isDaemon = true
        reader.start()
    }

    private fun connectAndRead() {
        val address = UnixDomainSocketAddress.of(socketPath)
        val deadline = System.nanoTime() + 8_000_000_000L
        var connected: SocketChannel? = null
        while (!closed && System.nanoTime() < deadline) {
            val p = process
            if (p != null && !p.isAlive) break
            val c = runCatching { SocketChannel.open(StandardProtocolFamily.UNIX) }.getOrNull()
            if (c != null) {
                val ok = runCatching { c.connect(address) }.isSuccess
                if (ok) {
                    connected = c
                    break
                }
                runCatching { c.close() }
            }
            runCatching { Thread.sleep(40) }
        }
        if (connected == null) {
            failed = true
            val p = process
            val code = if (p != null && !p.isAlive) " (код выхода ${p.exitValue()})" else ""
            ErrorLog.log("mpv", "Не удалось подключиться к mpv$code. Проверьте, что mpv установлен и поддерживает выбранные параметры.")
            ready.countDown()
            return
        }
        socket = connected
        try {
            // Подписка на изменения времени, длительности и паузы.
            writeRaw(commandJson("observe_property", 1, "time-pos"))
            writeRaw(commandJson("observe_property", 2, "duration"))
            writeRaw(commandJson("observe_property", 3, "pause"))
            writeRaw(commandJson("request_log_messages", "warn"))
        } catch (e: Throwable) {
            failed = true
            ready.countDown()
            return
        }
        ready.countDown()

        try {
            val reader = BufferedReader(InputStreamReader(Channels.newInputStream(connected), Charsets.UTF_8))
            while (!closed) {
                val line = reader.readLine() ?: break
                handleLine(line)
            }
        } catch (e: Throwable) {
            // Соединение закрыто или mpv завершился.
        }
        if (!closed) failed = true
    }

    private fun handleLine(line: String) {
        if (line.isBlank()) return
        val parsed = try {
            MiniJson.parse(line)
        } catch (e: Throwable) {
            return
        }
        val msg = parsed as? Map<*, *> ?: return
        when (msg["event"] as? String) {
            "log-message" -> {
                val text = (msg["text"] as? String) ?: return
                val prefix = (msg["prefix"] as? String) ?: "mpv"
                val level = (msg["level"] as? String) ?: "warn"
                ErrorLog.log("mpv/$prefix", "$level: $text")
            }
            "property-change" -> {
                val data = msg["data"]
                when (msg["name"] as? String) {
                    "time-pos" -> {
                        val sec = data as? Double ?: return
                        val ms = (sec * 1000.0).toLong().coerceAtLeast(0L)
                        posMs = ms
                        onTime(this, ms)
                    }
                    "duration" -> {
                        val sec = data as? Double ?: return
                        durMs = (sec * 1000.0).toLong().coerceAtLeast(0L)
                    }
                    "pause" -> paused = data == true
                }
            }
            "end-file" -> {
                when (msg["reason"] as? String) {
                    "eof" -> {
                        if (preloaded) {
                            // mpv уже сам запускает подготовленный трек, останавливать и перезапускать его не нужно.
                            preloaded = false
                            resetState()
                            onAdvance(this)
                        } else {
                            onEof(this)
                        }
                    }
                    "error" -> onFileError(this, (msg["file_error"] as? String) ?: "mpv: ошибка воспроизведения файла")
                    // "stop", "quit", "redirect": трек заменён или остановлен нами, конец трека не наступил.
                }
            }
        }
    }

    fun resetState() {
        posMs = -1L
        durMs = 0L
    }

    fun load(path: String, volume: Int) {
        resetState()
        paused = false
        preloaded = false
        send("set_property", "volume", volume)
        send("set_property", "pause", false)
        send("loadfile", path, "replace")
    }

    fun setPause(value: Boolean) {
        send("set_property", "pause", value)
    }

    fun setVolume(percent: Int) {
        send("set_property", "volume", percent.coerceIn(0, 100))
    }

    fun seek(ms: Long) {
        val sec = ms.coerceAtLeast(0L) / 1000.0
        posMs = ms.coerceAtLeast(0L)
        send("seek", sec, "absolute+exact")
    }

    fun stopPlayback() {
        preloaded = false
        send("stop")
        posMs = -1L
    }

    /** Добавляет следующий трек в плейлист mpv: после конца текущего он стартует без паузы. */
    fun preloadNext(path: String) {
        send("playlist-clear")
        send("loadfile", path, "append")
        preloaded = true
    }

    fun clearPreload() {
        if (!preloaded) return
        preloaded = false
        send("playlist-clear")
    }

    fun useAudioDevice(name: String) {
        send("set_property", "audio-device", name)
    }

    private fun send(vararg parts: Any) {
        if (closed) return
        try {
            if (socket == null) ready.await(8, TimeUnit.SECONDS)
            writeRaw(commandJson(*parts))
        } catch (e: Throwable) {
            failed = true
        }
    }

    private fun writeRaw(text: String) {
        val ch = socket ?: throw IllegalStateException("mpv socket is not connected")
        val buf = ByteBuffer.wrap(text.toByteArray(Charsets.UTF_8))
        synchronized(writeLock) {
            while (buf.hasRemaining()) ch.write(buf)
        }
    }

    private fun commandJson(vararg parts: Any): String {
        val sb = StringBuilder("{\"command\":[")
        for ((i, p) in parts.withIndex()) {
            if (i > 0) sb.append(',')
            appendJson(sb, p)
        }
        sb.append("],\"request_id\":").append(requestId.getAndIncrement()).append("}\n")
        return sb.toString()
    }

    private fun appendJson(sb: StringBuilder, value: Any) {
        when (value) {
            is String -> {
                sb.append('"')
                for (c in value) {
                    when {
                        c == '"' -> sb.append("\\\"")
                        c == '\\' -> sb.append("\\\\")
                        c == '\n' -> sb.append("\\n")
                        c == '\r' -> sb.append("\\r")
                        c == '\t' -> sb.append("\\t")
                        c < ' ' -> sb.append(String.format("\\u%04x", c.code))
                        else -> sb.append(c)
                    }
                }
                sb.append('"')
            }
            is Boolean -> sb.append(if (value) "true" else "false")
            else -> sb.append(value.toString())
        }
    }

    fun shutdown(waitForExit: Boolean) {
        if (closed) return
        closed = true
        val sc = socket
        if (sc != null) {
            runCatching {
                val buf = ByteBuffer.wrap(commandJson("quit").toByteArray(Charsets.UTF_8))
                synchronized(writeLock) { while (buf.hasRemaining()) sc.write(buf) }
            }
            runCatching { sc.close() }
        }
        val p = process
        if (p != null) {
            if (waitForExit) {
                val exited = runCatching { p.waitFor(500, TimeUnit.MILLISECONDS) }.getOrDefault(false)
                if (!exited) {
                    p.destroy()
                    val exited2 = runCatching { p.waitFor(500, TimeUnit.MILLISECONDS) }.getOrDefault(false)
                    if (!exited2) p.destroyForcibly()
                }
            } else {
                p.destroy()
            }
        }
        runCatching { File(socketPath).delete() }
    }
}

/** Минимальный разбор JSON: объекты, массивы, строки, числа (Double), true/false/null. Хватает для сообщений mpv. */
private object MiniJson {
    fun parse(text: String): Any? = Parser(text).parseValue()

    private class Parser(private val s: String) {
        private var i = 0

        fun parseValue(): Any? {
            skipWs()
            if (i >= s.length) throw IllegalArgumentException("unexpected end")
            return when (s[i]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> parseNumber()
            }
        }

        private fun skipWs() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        private fun expect(word: String) {
            if (!s.startsWith(word, i)) throw IllegalArgumentException("expected $word")
            i += word.length
        }

        private fun parseObject(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            i++ // '{'
            skipWs()
            if (i < s.length && s[i] == '}') {
                i++
                return map
            }
            while (true) {
                skipWs()
                val key = parseString()
                skipWs()
                if (i >= s.length || s[i] != ':') throw IllegalArgumentException("expected ':'")
                i++
                map[key] = parseValue()
                skipWs()
                if (i >= s.length) throw IllegalArgumentException("unterminated object")
                val c = s[i++]
                if (c == '}') return map
                if (c != ',') throw IllegalArgumentException("expected ',' or '}'")
            }
        }

        private fun parseArray(): List<Any?> {
            val list = ArrayList<Any?>()
            i++ // '['
            skipWs()
            if (i < s.length && s[i] == ']') {
                i++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWs()
                if (i >= s.length) throw IllegalArgumentException("unterminated array")
                val c = s[i++]
                if (c == ']') return list
                if (c != ',') throw IllegalArgumentException("expected ',' or ']'")
            }
        }

        private fun parseString(): String {
            if (i >= s.length || s[i] != '"') throw IllegalArgumentException("expected string")
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) throw IllegalArgumentException("bad escape")
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) throw IllegalArgumentException("bad unicode escape")
                                sb.append(s.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }
                            else -> throw IllegalArgumentException("bad escape \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("unterminated string")
        }

        private fun parseNumber(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '-' || s[i] == '+' || s[i] == '.' || s[i] == 'e' || s[i] == 'E')) i++
            if (start == i) throw IllegalArgumentException("unexpected character")
            return s.substring(start, i).toDouble()
        }
    }
}
