package com.oxygenshark.oxygenplayer.playback

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oxygenshark.oxygenplayer.data.AppSettings
import com.oxygenshark.oxygenplayer.data.Database
import com.oxygenshark.oxygenplayer.data.ErrorLog
import com.oxygenshark.oxygenplayer.data.Track
import javax.swing.SwingUtilities
import kotlin.math.roundToInt

/**
 * Состояние воспроизведения для интерфейса: очередь, текущий трек, позиция, громкость,
 * плавный кроссфейд и нормализация громкости.
 */
class PlaybackController {
    var queue by mutableStateOf<List<Track>>(emptyList())
        private set
    var index by mutableStateOf(-1)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableStateOf(0L)
        private set
    var durationMs by mutableStateOf(0L)
        private set
    var volume by mutableStateOf(80)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var shuffleEnabled by mutableStateOf(false)
        private set
    var repeatOne by mutableStateOf(false)
        private set
    var currentPlaylistName by mutableStateOf<String?>(null)
        private set

    // Кроссфейд и нормализация
    var crossfadeSec by mutableStateOf(AppSettings.getCrossfadeSec())
        private set
    var normalizeVolume by mutableStateOf(AppSettings.getNormalizeVolume())
        private set

    // Устройство вывода звука ("auto" — выбор системы).
    var audioDevice by mutableStateOf(AppSettings.getAudioDevice())
        private set

    /** Индекс трека, который уже подготовлен в mpv для бесшовного перехода. */
    private var preloadedIndex: Int? = null

    @Volatile
    var anchorPosMs: Long = 0L
        private set

    @Volatile
    var anchorMonoNano: Long = System.nanoTime()
        private set

    /** Точная непрерывная позиция трека (в мс) на момент [nowNano] без шагов в 250 мс. */
    fun precisePositionMs(nowNano: Long = System.nanoTime()): Double {
        val base = anchorPosMs.toDouble()
        if (!isPlaying) return base
        val dtMs = ((nowNano - anchorMonoNano) / 1_000_000.0).coerceIn(0.0, 2000.0)
        val maxDur = durationMs.takeIf { it > 0L }?.toDouble() ?: Double.MAX_VALUE
        return (base + dtMs).coerceAtMost(maxDur)
    }

    private fun updateAnchor(posMs: Long, nano: Long = System.nanoTime()) {
        anchorPosMs = posMs.coerceAtLeast(0L)
        anchorMonoNano = nano
    }

    private var mpv: MpvPlayer? = null
    private var currentPlayId: Long = -1L
    private var sessionListenedMs: Long = 0L
    private var lastTickMonoMs: Long = 0L
    private var lastFlushedMs: Long = 0L

    private var trackGainMultiplier: Float = 1.0f
    private var crossfading: Boolean = false
    private var crossfadeStartMonoMs: Long = 0L
    private var crossfadeDurationMs: Long = 0L

    val current: Track? get() = queue.getOrNull(index)

    private fun effectiveVolume(rawPercent: Int = volume): Int {
        val base = rawPercent.coerceIn(0, 100)
        if (!normalizeVolume) return base
        return (base * trackGainMultiplier).roundToInt().coerceIn(0, 100)
    }

    private fun refreshTrackGain(path: String) {
        val cached = AudioBeatAnalyzer.getCached(path)
        trackGainMultiplier = cached?.recommendedGain() ?: 1.0f
        if (!crossfading) {
            mpv?.setVolume(effectiveVolume())
        }
    }

    fun updateCrossfade(seconds: Int) {
        val clamped = seconds.coerceIn(0, 8)
        crossfadeSec = clamped
        AppSettings.setCrossfadeSec(clamped)
        if (clamped > 0) mpv?.warmUp()
        schedulePreload()
        if (clamped == 0 && crossfading) {
            mpv?.completeCrossfade()
            crossfading = false
            mpv?.setVolume(effectiveVolume())
        }
    }

    fun updateNormalizeVolume(enabled: Boolean) {
        normalizeVolume = enabled
        AppSettings.setNormalizeVolume(enabled)
        current?.let { refreshTrackGain(it.path) } ?: mpv?.setVolume(effectiveVolume())
    }

    private fun accumulatePlaybackTime(forceFlush: Boolean = false) {
        val now = System.currentTimeMillis()
        if (isPlaying && lastTickMonoMs > 0L) {
            val delta = (now - lastTickMonoMs).coerceIn(0L, 2000L)
            sessionListenedMs += delta
        }
        lastTickMonoMs = if (isPlaying) now else 0L
        if (currentPlayId > 0L && (forceFlush || sessionListenedMs - lastFlushedMs >= 1000L)) {
            lastFlushedMs = sessionListenedMs
            val playId = currentPlayId
            val totalMs = sessionListenedMs
            runCatching { Database.updatePlayListenedMs(playId, totalMs) }
        }
    }

    private fun finalizeCurrentSession() {
        accumulatePlaybackTime(forceFlush = true)
        currentPlayId = -1L
        sessionListenedMs = 0L
        lastTickMonoMs = 0L
        lastFlushedMs = 0L
    }

    private val playedHistory = ArrayDeque<Int>()

    fun toggleShuffle() {
        shuffleEnabled = !shuffleEnabled
        playedHistory.clear()
        if (shuffleEnabled && index in queue.indices) {
            playedHistory.addLast(index)
        }
        schedulePreload()
    }

    fun toggleRepeat() {
        repeatOne = !repeatOne
        schedulePreload()
    }

    fun updateAudioDevice(name: String) {
        audioDevice = name
        AppSettings.setAudioDevice(name)
        mpv?.useAudioDevice(name)
        ErrorLog.log("app", "Устройство вывода звука: $name")
    }

    /** Подготавливает в mpv следующий трек, чтобы переход на него был без паузы. Кроссфейд заменяет эту подготовку. */
    private fun schedulePreload() {
        val player = mpv ?: return
        val nextIdx = when {
            crossfadeSec > 0 || index !in queue.indices -> null
            repeatOne -> index
            else -> pickNextIndex()
        }
        val track = nextIdx?.let { queue.getOrNull(it) }
        if (nextIdx == null || track == null) {
            preloadedIndex = null
            player.preloadNext(null)
        } else {
            preloadedIndex = nextIdx
            player.preloadNext(track.path)
        }
    }

    fun playQueue(tracks: List<Track>, start: Int, playlistName: String? = null) {
        queue = tracks
        currentPlaylistName = playlistName?.takeIf { it.isNotBlank() }
        playedHistory.clear()
        playAt(start)
    }

    /** Запускает очередь со случайного трека и включает режим случайного порядка воспроизведения. */
    fun playShuffled(tracks: List<Track>, playlistName: String? = null) {
        if (tracks.isEmpty()) return
        queue = tracks
        currentPlaylistName = playlistName?.takeIf { it.isNotBlank() }
        shuffleEnabled = true
        playedHistory.clear()
        playAt(tracks.indices.random())
    }

    fun playAt(i: Int) {
        val track = queue.getOrNull(i) ?: return
        val player = ensurePlayer() ?: return
        beginTrack(i, track)
        player.play(track.path)
        schedulePreload()
    }

    /** Общее состояние начала трека: индекс, история, громкость, счётчики прослушивания, запись в статистику. */
    private fun beginTrack(i: Int, track: Track) {
        finalizeCurrentSession()
        crossfading = false
        index = i
        if (playedHistory.lastOrNull() != i) playedHistory.addLast(i)
        trackGainMultiplier = AudioBeatAnalyzer.getCached(track.path)?.recommendedGain() ?: 1.0f
        mpv?.setVolume(effectiveVolume())
        durationMs = track.durationMs
        positionMs = 0
        updateAnchor(0L, System.nanoTime())
        isPlaying = true
        sessionListenedMs = 0L
        lastFlushedMs = 0L
        lastTickMonoMs = System.currentTimeMillis()
        currentPlayId = runCatching { Database.recordPlay(track.id) }.getOrDefault(-1L)
    }

    /** mpv сам перешёл к подготовленному треку без паузы: обновляем состояние, но не запускаем трек заново. */
    private fun onTrackAdvanced() {
        val i = preloadedIndex
        val track = i?.let { queue.getOrNull(it) }
        preloadedIndex = null
        if (i == null || track == null) {
            onTrackFinished()
            return
        }
        beginTrack(i, track)
        schedulePreload()
    }

    fun toggle() {
        if (current == null) return
        val player = mpv
        when {
            isPlaying -> {
                accumulatePlaybackTime(forceFlush = true)
                player?.pause(true)
                val exact = player?.positionMs?.takeIf { it >= 0L } ?: positionMs
                positionMs = exact
                updateAnchor(exact)
                isPlaying = false
                lastTickMonoMs = 0L
            }
            player != null && positionMs in 1 until durationMs - 500 -> {
                updateAnchor(positionMs)
                player.pause(false)
                isPlaying = true
                lastTickMonoMs = System.currentTimeMillis()
            }
            else -> playAt(index)
        }
    }

    private fun pickNextIndex(): Int? {
        if (queue.isEmpty()) return null
        if (shuffleEnabled) {
            if (queue.size == 1) return 0
            val recentCount = (queue.size / 2).coerceAtLeast(1)
            val recentSet = playedHistory.takeLast(recentCount).toSet()
            val candidates = queue.indices.filter { it != index && it !in recentSet }
                .ifEmpty { queue.indices.filter { it != index } }
            return candidates.randomOrNull()
        }
        return if (index + 1 < queue.size) index + 1 else null
    }

    fun next() {
        // Если следующий трек уже подготовлен (в том числе случайный при шафле), берём именно его.
        val nextIdx = (if (repeatOne) null else preloadedIndex) ?: pickNextIndex()
        if (nextIdx != null) playAt(nextIdx) else stop()
    }

    fun previous() {
        if (positionMs > 3000) {
            seek(0)
            return
        }
        if (shuffleEnabled && playedHistory.size >= 2) {
            playedHistory.removeLast()
            val prevIdx = playedHistory.last()
            if (prevIdx in queue.indices) {
                playAt(prevIdx)
                return
            }
        }
        if (index <= 0) seek(0) else playAt(index - 1)
    }

    fun seek(ms: Long) {
        val clamped = ms.coerceAtLeast(0L)
        if (crossfading) {
            mpv?.completeCrossfade()
            crossfading = false
            mpv?.setVolume(effectiveVolume())
        }
        mpv?.seek(clamped)
        positionMs = clamped
        updateAnchor(clamped)
    }

    fun setVol(percent: Int) {
        volume = percent.coerceIn(0, 100)
        if (!crossfading) {
            mpv?.setVolume(effectiveVolume())
        }
    }

    fun stop() {
        preloadedIndex = null
        finalizeCurrentSession()
        crossfading = false
        mpv?.stop()
        isPlaying = false
        positionMs = 0
        updateAnchor(0L)
        currentPlaylistName = null
    }

    /** Вызывается периодически: обновляет позицию ползунка, управляет кроссфейдом и накапливает секунды прослушивания. */
    fun refresh() {
        val player = mpv ?: return
        if (!isPlaying) return
        accumulatePlaybackTime(forceFlush = false)

        // Подхватываем нормализованное усиление, как только фоновый анализатор спектра закончил разбор трека.
        current?.path?.let { p ->
            val cached = AudioBeatAnalyzer.getCached(p)
            if (cached != null && cached.ready) {
                val g = cached.recommendedGain()
                if (kotlin.math.abs(g - trackGainMultiplier) > 0.01f) {
                    trackGainMultiplier = g
                    if (!crossfading) player.setVolume(effectiveVolume())
                }
            }
        }

        val nowNano = System.nanoTime()
        val pos = player.positionMs
        val dur = player.durationMs.takeIf { it > 0L } ?: durationMs

        // Проверка запуска плавного кроссфейда в конце трека.
        val cfSec = crossfadeSec
        if (!crossfading && cfSec > 0 && !repeatOne && pos > 0L && dur > (cfSec * 1000L + 2500L)) {
            val remainingMs = dur - pos
            val cfWindowMs = cfSec * 1000L
            if (remainingMs in 150L..cfWindowMs) {
                val nextIdx = pickNextIndex()
                val nextTrack = nextIdx?.let { queue.getOrNull(it) }
                if (nextIdx != null && nextTrack != null) {
                    finalizeCurrentSession()
                    index = nextIdx
                    if (playedHistory.lastOrNull() != nextIdx) playedHistory.addLast(nextIdx)
                    trackGainMultiplier = AudioBeatAnalyzer.getCached(nextTrack.path)?.recommendedGain() ?: 1.0f
                    player.startCrossfade(nextTrack.path, 0)
                    durationMs = nextTrack.durationMs
                    positionMs = 0L
                    updateAnchor(0L, nowNano)
                    sessionListenedMs = 0L
                    lastFlushedMs = 0L
                    lastTickMonoMs = System.currentTimeMillis()
                    currentPlayId = runCatching { Database.recordPlay(nextTrack.id) }.getOrDefault(-1L)
                    crossfading = true
                    crossfadeStartMonoMs = System.currentTimeMillis()
                    crossfadeDurationMs = remainingMs.coerceAtLeast(1000L)
                    return
                }
            }
        }

        // Обновление плавного баланса громкости во время кроссфейда.
        if (crossfading) {
            val elapsed = (System.currentTimeMillis() - crossfadeStartMonoMs).coerceAtLeast(0L)
            val progress = (elapsed.toFloat() / crossfadeDurationMs.toFloat()).coerceIn(0f, 1f)
            val targetVol = effectiveVolume()
            val outVol = (targetVol * (1f - progress)).roundToInt().coerceIn(0, 100)
            val inVol = (targetVol * progress).roundToInt().coerceIn(0, 100)
            player.setCrossfadeVolumes(outVol, inVol)
            if (progress >= 1f) {
                player.completeCrossfade()
                crossfading = false
                player.setVolume(targetVol)
            }
        }

        if (pos >= 0L) {
            positionMs = pos
            updateAnchor(pos, nowNano)
        }
        player.durationMs.takeIf { it > 0 }?.let { durationMs = it }
    }

    /** Обновляет данные трека в очереди (после редактирования), не трогая воспроизведение. */
    fun replaceTrack(track: Track) {
        queue = queue.map { if (it.id == track.id) track else it }
    }

    /** Обновляет смещение текста для текущего трека в очереди. */
    fun updateTrackLyricOffset(trackId: Long, offsetMs: Long) {
        queue = queue.map { if (it.id == trackId) it.copy(lyricOffsetMs = offsetMs) else it }
    }

    fun release() {
        finalizeCurrentSession()
        crossfading = false
        mpv?.release()
        mpv = null
    }

    /** Перезапускает PipeWire/PulseAudio и пересоздаёт процесс mpv. */
    fun resetAudio(onResult: (ok: Boolean, message: String) -> Unit = { _, _ -> }) {
        val wasPlaying = isPlaying
        val savedIndex = index
        val savedPos = positionMs
        val hadTrack = current != null

        Thread {
            try {
                SwingUtilities.invokeAndWait {
                    crossfading = false
                    mpv?.release()
                    mpv = null
                }
                val proc = ProcessBuilder("systemctl", "--user", "restart", "pipewire", "pipewire-pulse", "wireplumber")
                    .redirectErrorStream(true)
                    .start()
                val exit = proc.waitFor()
                Thread.sleep(600)
                SwingUtilities.invokeLater {
                    if (hadTrack && savedIndex in queue.indices && wasPlaying) {
                        playAt(savedIndex)
                        if (savedPos > 1000L) {
                            seek(savedPos)
                        }
                    }
                    if (exit == 0) {
                        onResult(true, com.oxygenshark.oxygenplayer.ui.tr("Звук перезапущен"))
                    } else {
                        onResult(false, com.oxygenshark.oxygenplayer.ui.tr("Не удалось перезапустить PipeWire"))
                    }
                }
            } catch (e: Throwable) {
                ErrorLog.error("player", e)
                SwingUtilities.invokeLater {
                    onResult(false, com.oxygenshark.oxygenplayer.ui.tr("Ошибка сброса звука: ") + (e.message ?: ""))
                }
            }
        }.apply {
            isDaemon = true
            name = "oxygen-audio-reset"
            start()
        }
    }

    private fun onTrackFinished() {
        if (repeatOne && index in queue.indices) {
            playAt(index)
        } else {
            next()
        }
    }

    private fun ensurePlayer(): MpvPlayer? {
        mpv?.let { return it }
        return try {
            MpvPlayer(
                onFinished = { SwingUtilities.invokeLater { onTrackFinished() } },
                onTimeChanged = { newTime ->
                    if (isPlaying) {
                        updateAnchor(newTime, System.nanoTime())
                    }
                },
                onAdvanced = { SwingUtilities.invokeLater { onTrackAdvanced() } },
                initialAudioDevice = audioDevice,
                onError = { message ->
                    SwingUtilities.invokeLater {
                        error = com.oxygenshark.oxygenplayer.ui.tr("Ошибка воспроизведения: ") + message
                        isPlaying = false
                    }
                }
            ).also {
                mpv = it
                error = null
                if (crossfadeSec > 0) it.warmUp()
            }
        } catch (e: Throwable) {
            ErrorLog.error("player", e)
            error = com.oxygenshark.oxygenplayer.ui.tr("Не удалось запустить mpv: ") + e.message
            null
        }
    }
}
