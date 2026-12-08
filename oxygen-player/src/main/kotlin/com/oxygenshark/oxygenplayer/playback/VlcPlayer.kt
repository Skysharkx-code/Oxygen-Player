package com.oxygenshark.oxygenplayer.playback

import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter

/** Тонкая обёртка над VLCj: только звук, без окна с видео. */
class VlcPlayer(
    onFinished: () -> Unit,
    onTimeChanged: (Long) -> Unit = {}
) {
    private val factory = MediaPlayerFactory("--no-video", "--quiet")
    private val mp: MediaPlayer = factory.mediaPlayers().newMediaPlayer()

    init {
        mp.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
            override fun finished(mediaPlayer: MediaPlayer) {
                onFinished()
            }

            override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) {
                if (newTime >= 0L) onTimeChanged(newTime)
            }
        })
    }

    fun play(path: String) {
        mp.media().play(path)
    }

    fun pause(paused: Boolean) {
        mp.controls().setPause(paused)
    }

    fun stop() {
        mp.controls().stop()
    }

    fun seek(ms: Long) {
        mp.controls().setTime(ms)
    }

    fun setVolume(percent: Int) {
        mp.audio().setVolume(percent.coerceIn(0, 100))
    }

    val positionMs: Long get() = mp.status().time()
    val durationMs: Long get() = mp.status().length()
    fun isPlaying(): Boolean = mp.status().isPlaying()

    fun release() {
        mp.release()
        factory.release()
    }
}
