package com.oxygenshark.oxygenplayer.playback

import com.oxygenshark.oxygenplayer.data.Database
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oxygenshark.oxygenplayer.data.Track
import javax.swing.SwingUtilities

/**
 * Состояние воспроизведения для интерфейса: очередь, текущий трек, позиция и громкость.
 * Учитывает точное время (в миллисекундах), сколько фактически играл каждый трек.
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

    private var vlc: VlcPlayer? = null
    private var currentPlayId: Long = -1L
    private var sessionListenedMs: Long = 0L
    private var lastTickMonoMs: Long = 0L
    private var lastFlushedMs: Long = 0L

    val current: Track? get() = queue.getOrNull(index)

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
    }

    fun toggleRepeat() {
        repeatOne = !repeatOne
    }

    fun playQueue(tracks: List<Track>, start: Int) {
        queue = tracks
        playedHistory.clear()
        playAt(start)
    }

    /** Запускает очередь со случайного трека и включает режим случайного порядка воспроизведения. */
    fun playShuffled(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        queue = tracks
        shuffleEnabled = true
        playedHistory.clear()
        playAt(tracks.indices.random())
    }

    fun playAt(i: Int) {
        val track = queue.getOrNull(i) ?: return
        val player = ensurePlayer() ?: return
        finalizeCurrentSession()
        index = i
        if (playedHistory.lastOrNull() != i) playedHistory.addLast(i)
        player.play(track.path)
        player.setVolume(volume)
        durationMs = track.durationMs
        positionMs = 0
        updateAnchor(0L)
        isPlaying = true
        sessionListenedMs = 0L
        lastFlushedMs = 0L
        lastTickMonoMs = System.currentTimeMillis()
        currentPlayId = runCatching { Database.recordPlay(track.id) }.getOrDefault(-1L)
    }

    fun toggle() {
        if (current == null) return
        val player = vlc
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

    fun next() {
        if (queue.isEmpty()) {
            stop()
            return
        }
        if (shuffleEnabled) {
            if (queue.size == 1) {
                playAt(0)
                return
            }
            val recentCount = (queue.size / 2).coerceAtLeast(1)
            val recentSet = playedHistory.takeLast(recentCount).toSet()
            val candidates = queue.indices.filter { it != index && it !in recentSet }
                .ifEmpty { queue.indices.filter { it != index } }
            playAt(candidates.random())
        } else {
            if (index + 1 < queue.size) playAt(index + 1) else stop()
        }
    }

    fun previous() {
        // Если трек уже пошёл дальше 3 секунд, сначала возвращаемся к его началу.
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
        vlc?.seek(clamped)
        positionMs = clamped
        updateAnchor(clamped)
    }

    fun setVol(percent: Int) {
        volume = percent.coerceIn(0, 100)
        vlc?.setVolume(volume)
    }

    fun stop() {
        finalizeCurrentSession()
        vlc?.stop()
        isPlaying = false
        positionMs = 0
        updateAnchor(0L)
    }

    /** Вызывается периодически: обновляет позицию ползунка, синхронизирует опорные часы и накапливает секунды прослушивания. */
    fun refresh() {
        val player = vlc ?: return
        if (!isPlaying) return
        accumulatePlaybackTime(forceFlush = false)
        val nowNano = System.nanoTime()
        val pos = player.positionMs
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

    fun release() {
        finalizeCurrentSession()
        vlc?.release()
        vlc = null
    }

    private fun onTrackFinished() {
        if (repeatOne && index in queue.indices) {
            playAt(index)
        } else {
            next()
        }
    }

    private fun ensurePlayer(): VlcPlayer? {
        vlc?.let { return it }
        return try {
            VlcPlayer(
                onFinished = { SwingUtilities.invokeLater { onTrackFinished() } },
                onTimeChanged = { newTime ->
                    if (isPlaying) {
                        updateAnchor(newTime, System.nanoTime())
                    }
                }
            ).also {
                vlc = it
                error = null
            }
        } catch (e: Throwable) {
            error = com.oxygenshark.oxygenplayer.ui.tr("Не удалось запустить VLC: ") + e.message
            null
        }
    }
}
