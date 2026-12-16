package com.oxygenshark.oxygenplayer.data

/** Трек в библиотеке. path — путь к файлу на диске, coverPath — извлечённая обложка (если есть). */
data class Track(
    val id: Long,
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val coverPath: String?,
    val lyricOffsetMs: Long = 0L
)
