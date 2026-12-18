package com.oxygenshark.oxygenplayer.playback

import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.Equalizer
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import java.util.concurrent.Executors

/** Обёртка над VLCj: воспроизведение звука, 10-полосный эквалайзер и второй канал для кроссфейда. */
class VlcPlayer(
    private val onFinished: () -> Unit,
    private val onTimeChanged: (Long) -> Unit = {}
) {
    private val factory = MediaPlayerFactory("--no-video", "--quiet", "--file-caching=150")
    // Все вызовы управления libVLC сериализуются в одном потоке, чтобы stop/play/volume/release не конфликтовали.
    private val audioExec = Executors.newSingleThreadExecutor { r ->
        Thread(r, "oxygen-vlc-audio").apply { isDaemon = true }
    }
    @Volatile
    private var primaryMp: MediaPlayer = factory.mediaPlayers().newMediaPlayer()
    @Volatile
    private var secondaryMp: MediaPlayer = factory.mediaPlayers().newMediaPlayer()
    private var primaryEq: Equalizer? = null
    private var secondaryEq: Equalizer? = null
    @Volatile
    private var eqEnabled = false
    @Volatile
    private var eqPreamp = 0f
    @Volatile
    private var eqBands = FloatArray(10)
    @Volatile
    private var isCrossfading = false
    @Volatile
    private var pendingVolume = 80
    @Volatile
    private var playGeneration = 0L

    init {
        attachListener(primaryMp)
        attachListener(secondaryMp)
    }

    private fun attachListener(player: MediaPlayer) {
        player.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer: MediaPlayer) {
                val gen = playGeneration
                if (mediaPlayer === primaryMp && !isCrossfading) {
                    audioExec.execute {
                        if (gen != playGeneration || mediaPlayer !== primaryMp || isCrossfading) return@execute
                        runCatching {
                            mediaPlayer.audio().setMute(false)
                            mediaPlayer.audio().setVolume(pendingVolume)
                            if (eqEnabled) {
                                val eq = primaryEq ?: factory.equalizer().newEqualizer().also { primaryEq = it }
                                fillEq(eq)
                                mediaPlayer.audio().setEqualizer(eq)
                            }
                        }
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

    private fun fillEq(eq: Equalizer) {
        eq.setPreamp(eqPreamp.coerceIn(-20f, 20f))
        for (i in 0 until 10) {
            eq.setAmp(i, eqBands.getOrElse(i) { 0f }.coerceIn(-20f, 20f))
        }
    }

    fun applyEqualizer(enabled: Boolean, preamp: Float, bands: FloatArray) {
        eqEnabled = enabled
        eqPreamp = preamp
        eqBands = bands.copyOf(10)
        audioExec.execute {
            runCatching {
                if (!enabled) {
                    primaryMp.audio().setEqualizer(null)
                    secondaryMp.audio().setEqualizer(null)
                    return@execute
                }
                val pEq = primaryEq ?: factory.equalizer().newEqualizer().also { primaryEq = it }
                val sEq = secondaryEq ?: factory.equalizer().newEqualizer().also { secondaryEq = it }
                fillEq(pEq)
                fillEq(sEq)
                primaryMp.audio().setEqualizer(pEq)
                secondaryMp.audio().setEqualizer(sEq)
            }
        }
    }

    fun play(path: String) {
        val gen = ++playGeneration
        val targetVol = pendingVolume
        audioExec.execute {
            if (gen != playGeneration) return@execute
            if (isCrossfading) {
                isCrossfading = false
                runCatching { secondaryMp.controls().stop() }
            }
            val mp = primaryMp
            runCatching { mp.controls().stop() }
            runCatching {
                mp.media().play(path)
                mp.audio().setMute(false)
                mp.audio().setVolume(targetVol)
            }
        }
    }

    fun pause(paused: Boolean) {
        audioExec.execute {
            runCatching { primaryMp.controls().setPause(paused) }
            if (isCrossfading) {
                runCatching { secondaryMp.controls().setPause(paused) }
            }
        }
    }

    fun stop() {
        ++playGeneration
        audioExec.execute {
            if (isCrossfading) {
                isCrossfading = false
                runCatching { secondaryMp.controls().stop() }
            }
            runCatching { primaryMp.controls().stop() }
        }
    }

    fun seek(ms: Long) {
        audioExec.execute {
            if (isCrossfading) {
                completeCrossfadeInternal()
            }
            runCatching { primaryMp.controls().setTime(ms) }
        }
    }

    fun setVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        pendingVolume = clamped
        if (!isCrossfading) {
            audioExec.execute {
                if (!isCrossfading) {
                    runCatching {
                        primaryMp.audio().setMute(false)
                        primaryMp.audio().setVolume(clamped)
                    }
                }
            }
        }
    }

    /** Запускает следующий трек во втором канале с нулевой громкостью для плавного кроссфейда. */
    fun startCrossfade(nextPath: String, initialPercent: Int) {
        val gen = ++playGeneration
        val initVol = initialPercent.coerceIn(0, 100)
        isCrossfading = true
        audioExec.execute {
            if (gen != playGeneration) return@execute
            val mp = secondaryMp
            runCatching { mp.controls().stop() }
            runCatching {
                mp.media().play(nextPath)
                mp.audio().setMute(false)
                mp.audio().setVolume(initVol)
            }
        }
    }

    /** Обновляет баланс громкости между уходящим и входящим треками. */
    fun setCrossfadeVolumes(outgoingPercent: Int, incomingPercent: Int) {
        if (!isCrossfading) return
        val outVol = outgoingPercent.coerceIn(0, 100)
        val inVol = incomingPercent.coerceIn(0, 100)
        audioExec.execute {
            if (!isCrossfading) return@execute
            runCatching { primaryMp.audio().setVolume(outVol) }
            runCatching { secondaryMp.audio().setVolume(inVol) }
        }
    }

    private fun completeCrossfadeInternal() {
        if (!isCrossfading) return
        isCrossfading = false
        val oldPrimary = primaryMp
        val oldEq = primaryEq
        primaryMp = secondaryMp
        primaryEq = secondaryEq
        secondaryMp = oldPrimary
        secondaryEq = oldEq
        runCatching { oldPrimary.controls().stop() }
        runCatching {
            primaryMp.audio().setMute(false)
            primaryMp.audio().setVolume(pendingVolume)
        }
    }

    /** Завершает кроссфейд: останавливает старый трек и делает новый основным. */
    fun completeCrossfade() {
        if (!isCrossfading) return
        audioExec.execute { completeCrossfadeInternal() }
    }

    /** Отменяет незавершённый кроссфейд (например, при ручном переключении трека). */
    fun cancelCrossfade() {
        if (!isCrossfading) return
        isCrossfading = false
        audioExec.execute { runCatching { secondaryMp.controls().stop() } }
    }

    val positionMs: Long
        get() = runCatching {
            if (isCrossfading) secondaryMp.status().time() else primaryMp.status().time()
        }.getOrDefault(0L)

    val durationMs: Long
        get() = runCatching {
            if (isCrossfading) secondaryMp.status().length() else primaryMp.status().length()
        }.getOrDefault(0L)

    fun isPlaying(): Boolean = runCatching {
        if (isCrossfading) secondaryMp.status().isPlaying() else primaryMp.status().isPlaying()
    }.getOrDefault(false)

    fun release() {
        ++playGeneration
        audioExec.shutdownNow()
        runCatching { primaryMp.release() }
        runCatching { secondaryMp.release() }
        primaryEq = null
        secondaryEq = null
        runCatching { factory.release() }
    }
}
