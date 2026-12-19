package com.oxygenshark.oxygenplayer.playback

import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Обёртка над VLCj: воспроизведение звука и второй канал для кроссфейда.
 *
 * Важно: libVLC 3 держит аудиовыход (PipeWire/PulseAudio) внутри конкретного MediaPlayer и переиспользует его
 * для всех следующих треков. Если после конца трека (повтор) выход «залип», звук не возвращается ни при
 * повторе, ни при переключении на другой трек. Поэтому на каждый запуск трека берётся НОВЫЙ MediaPlayer,
 * а старый останавливается и освобождается в фоне.
 */
class VlcPlayer(
    private val onFinished: () -> Unit,
    private val onTimeChanged: (Long) -> Unit = {}
) {
    private val factory = MediaPlayerFactory("--no-video", "--quiet", "--file-caching=150")

    // Все вызовы управления libVLC сериализуются в одном потоке, чтобы stop/play/volume/release не конфликтовали.
    private val audioExec = Executors.newSingleThreadExecutor { r ->
        Thread(r, "oxygen-vlc-audio").apply { isDaemon = true }
    }

    // Остановка и освобождение старых плееров: отдельные потоки, чтобы зависший stop() не блокировал воспроизведение.
    private val disposer = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "oxygen-vlc-dispose").apply { isDaemon = true }
    }

    @Volatile
    private var isCrossfading = false
    @Volatile
    private var pendingVolume = 80
    @Volatile
    private var playGeneration = 0L
    @Volatile
    private var lastPlayedPath: String? = null
    @Volatile
    private var needsAudioKick = false
    @Volatile
    private var userPaused = false

    @Volatile
    private var primaryMp: MediaPlayer = createPlayer()
    @Volatile
    private var secondaryMp: MediaPlayer? = null

    private fun createPlayer(): MediaPlayer {
        val mp = factory.mediaPlayers().newMediaPlayer()
        attachListener(mp)
        return mp
    }

    /** Останавливает и освобождает плеер в фоне. Освобождение отложено, чтобы не гонять нативный вызов с чтением позиции. */
    private fun disposeAsync(mp: MediaPlayer) {
        runCatching {
            disposer.execute {
                runCatching { mp.controls().stop() }
                runCatching { Thread.sleep(600) }
                runCatching { mp.release() }
            }
        }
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
                        }
                        // На PipeWire/PulseAudio аудиовыход может «залипнуть» в тишине после старта/переключения до паузы/снятия паузы.
                        if (needsAudioKick && !userPaused) {
                            needsAudioKick = false
                            runCatching { mediaPlayer.controls().setPause(true) }
                            runCatching { Thread.sleep(60) }
                            if (gen != playGeneration || mediaPlayer !== primaryMp || isCrossfading || userPaused) return@execute
                            runCatching {
                                mediaPlayer.controls().setPause(false)
                                mediaPlayer.audio().setMute(false)
                                mediaPlayer.audio().setVolume(pendingVolume)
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
                // Если VLC присылает событие времени для свежего трека, но он только-только стартовал (буферизация),
                // VLC иногда может прислать сразу 1500-2500 мс (зависит от file-caching).
                // В этом случае (и вообще всегда для активного плеера) мы отдаём время наверх.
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

    /** Запускает трек в новом MediaPlayer (см. комментарий к классу), старые плееры освобождаются в фоне. */
    fun play(path: String, audioKick: Boolean = true) {
        val gen = ++playGeneration
        val targetVol = pendingVolume
        // На PipeWire/PulseAudio звук может не пойти при ручном переключении на новый MediaPlayer
        // (прошлый/следующий трек, повтор), поэтому «будим» аудиовыход паузой/снятием паузы.
        // При автопереходе (audioKick = false) этого не делаем: пауза в фазе буферизации съедает начало трека.
        needsAudioKick = audioKick
        lastPlayedPath = path
        userPaused = false
        audioExec.execute {
            if (gen != playGeneration) return@execute
            isCrossfading = false
            val oldPrimary = primaryMp
            val oldSecondary = secondaryMp
            val fresh = createPlayer()
            primaryMp = fresh
            secondaryMp = null
            disposeAsync(oldPrimary)
            oldSecondary?.let { disposeAsync(it) }
            runCatching {
                fresh.media().play(path)
                fresh.audio().setMute(false)
                fresh.audio().setVolume(targetVol)
            }
        }
    }

    fun pause(paused: Boolean) {
        userPaused = paused
        audioExec.execute {
            runCatching { primaryMp.controls().setPause(paused) }
            if (isCrossfading) {
                runCatching { secondaryMp?.controls()?.setPause(paused) }
            }
        }
    }

    fun stop() {
        ++playGeneration
        audioExec.execute {
            if (isCrossfading) {
                isCrossfading = false
                runCatching { secondaryMp?.controls()?.stop() }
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

    /** Запускает следующий трек во втором (новом) плеере с заданной громкостью для плавного кроссфейда. */
    fun startCrossfade(nextPath: String, initialPercent: Int) {
        val gen = ++playGeneration
        val initVol = initialPercent.coerceIn(0, 100)
        isCrossfading = true
        audioExec.execute {
            if (gen != playGeneration) return@execute
            val oldSecondary = secondaryMp
            val fresh = createPlayer()
            secondaryMp = fresh
            oldSecondary?.let { disposeAsync(it) }
            runCatching {
                fresh.media().play(nextPath)
                fresh.audio().setMute(false)
                fresh.audio().setVolume(initVol)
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
            runCatching { secondaryMp?.audio()?.setVolume(inVol) }
        }
    }

    private fun completeCrossfadeInternal() {
        if (!isCrossfading) return
        isCrossfading = false
        val next = secondaryMp ?: return
        val old = primaryMp
        primaryMp = next
        secondaryMp = null
        disposeAsync(old)
        runCatching {
            next.audio().setMute(false)
            next.audio().setVolume(pendingVolume)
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
        audioExec.execute {
            secondaryMp?.let {
                secondaryMp = null
                disposeAsync(it)
            }
        }
    }

    val positionMs: Long
        get() = runCatching {
            if (isCrossfading) secondaryMp?.status()?.time() ?: 0L else primaryMp.status().time()
        }.getOrDefault(0L)

    val durationMs: Long
        get() = runCatching {
            if (isCrossfading) secondaryMp?.status()?.length() ?: 0L else primaryMp.status().length()
        }.getOrDefault(0L)

    fun isPlaying(): Boolean = runCatching {
        if (isCrossfading) secondaryMp?.status()?.isPlaying() ?: false else primaryMp.status().isPlaying()
    }.getOrDefault(false)

    fun release() {
        ++playGeneration
        audioExec.shutdownNow()
        runCatching { primaryMp.release() }
        runCatching { secondaryMp?.release() }
        disposer.shutdown()
        runCatching { disposer.awaitTermination(3, TimeUnit.SECONDS) }
        runCatching { factory.release() }
    }
}
