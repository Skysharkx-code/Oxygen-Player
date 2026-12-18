package com.oxygenshark.oxygenplayer.playback

import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.Equalizer
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter

/** Обёртка над VLCj: воспроизведение звука, 10-полосный эквалайзер и второй канал для кроссфейда. */
class VlcPlayer(
    private val onFinished: () -> Unit,
    private val onTimeChanged: (Long) -> Unit = {}
) {
    private val factory = MediaPlayerFactory("--no-video", "--quiet", "--file-caching=150")
    private var primaryMp: MediaPlayer = factory.mediaPlayers().newMediaPlayer()
    private var secondaryMp: MediaPlayer = factory.mediaPlayers().newMediaPlayer()
    private var equalizer: Equalizer? = null
    private var isCrossfading = false
    @Volatile
    private var pendingVolume = 80

    init {
        attachListener(primaryMp)
        attachListener(secondaryMp)
    }

    private fun attachListener(player: MediaPlayer) {
        player.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer: MediaPlayer) {
                if (mediaPlayer === primaryMp && !isCrossfading) {
                    runCatching {
                        mediaPlayer.audio().setMute(false)
                        mediaPlayer.audio().setVolume(pendingVolume)
                    }
                }
            }

            override fun finished(mediaPlayer: MediaPlayer) {
                if (mediaPlayer === primaryMp && !isCrossfading) {
                    onFinished()
                }
            }

            override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) {
                if (newTime >= 0L) {
                    if (!isCrossfading && mediaPlayer === primaryMp) {
                        onTimeChanged(newTime)
                    } else if (isCrossfading && mediaPlayer === secondaryMp) {
                        onTimeChanged(newTime)
                    }
                }
            }
        })
    }

    fun applyEqualizer(enabled: Boolean, preamp: Float, bands: FloatArray) {
        runCatching {
            if (!enabled) {
                primaryMp.audio().setEqualizer(null)
                secondaryMp.audio().setEqualizer(null)
                return
            }
            val eq = equalizer ?: factory.equalizer().newEqualizer().also { equalizer = it }
            eq.setPreamp(preamp.coerceIn(-20f, 20f))
            for (i in 0 until 10) {
                eq.setAmp(i, bands.getOrElse(i) { 0f }.coerceIn(-20f, 20f))
            }
            primaryMp.audio().setEqualizer(eq)
            secondaryMp.audio().setEqualizer(eq)
        }
    }

    fun play(path: String) {
        cancelCrossfade()
        // Сброс предыдущего состояния перед запуском (исправляет тишину при повторе трека в libVLC)
        primaryMp.controls().stop()
        primaryMp.media().play(path)
        runCatching {
            primaryMp.audio().setMute(false)
            primaryMp.audio().setVolume(pendingVolume)
        }
    }

    fun pause(paused: Boolean) {
        primaryMp.controls().setPause(paused)
        if (isCrossfading) {
            secondaryMp.controls().setPause(paused)
        }
    }

    fun stop() {
        cancelCrossfade()
        primaryMp.controls().stop()
    }

    fun seek(ms: Long) {
        if (isCrossfading) {
            completeCrossfade()
        }
        primaryMp.controls().setTime(ms)
    }

    fun setVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        pendingVolume = clamped
        if (!isCrossfading) {
            runCatching {
                primaryMp.audio().setMute(false)
                primaryMp.audio().setVolume(clamped)
            }
        }
    }

    /** Запускает следующий трек во втором канале с нулевой громкостью для плавного кроссфейда. */
    fun startCrossfade(nextPath: String, initialPercent: Int) {
        isCrossfading = true
        secondaryMp.controls().stop()
        secondaryMp.media().play(nextPath)
        runCatching {
            secondaryMp.audio().setMute(false)
            secondaryMp.audio().setVolume(initialPercent.coerceIn(0, 100))
        }
    }

    /** Обновляет баланс громкости между уходящим и входящим треками. */
    fun setCrossfadeVolumes(outgoingPercent: Int, incomingPercent: Int) {
        if (!isCrossfading) return
        primaryMp.audio().setVolume(outgoingPercent.coerceIn(0, 100))
        secondaryMp.audio().setVolume(incomingPercent.coerceIn(0, 100))
    }

    /** Завершает кроссфейд: останавливает старый трек и делает новый основным. */
    fun completeCrossfade() {
        if (!isCrossfading) return
        isCrossfading = false
        primaryMp.controls().stop()
        val oldPrimary = primaryMp
        primaryMp = secondaryMp
        secondaryMp = oldPrimary
        runCatching {
            primaryMp.audio().setMute(false)
            primaryMp.audio().setVolume(pendingVolume)
        }
    }

    /** Отменяет незавершённый кроссфейд (например, при ручном переключении трека). */
    fun cancelCrossfade() {
        if (!isCrossfading) return
        isCrossfading = false
        secondaryMp.controls().stop()
    }

    val positionMs: Long
        get() = if (isCrossfading) secondaryMp.status().time() else primaryMp.status().time()

    val durationMs: Long
        get() = if (isCrossfading) secondaryMp.status().length() else primaryMp.status().length()

    fun isPlaying(): Boolean =
        if (isCrossfading) secondaryMp.status().isPlaying() else primaryMp.status().isPlaying()

    fun release() {
        equalizer = null
        primaryMp.release()
        secondaryMp.release()
        factory.release()
    }
}
