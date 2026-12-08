package com.oxygenshark.oxygenplayer.data

import java.io.File
import java.nio.charset.Charset
import java.util.UUID
import java.util.logging.Level
import java.util.logging.Logger
import java.util.zip.ZipFile
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey

/** Добавление треков в библиотеку: файлы, папки и ZIP-архивы. */
object Importer {
    private val AUDIO_EXT = setOf("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav")
    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "mp4", "webm", "mkv", "mov")
    private val COVER_NAMES = setOf("cover", "folder", "front", "album", "art", "artwork", "thumb")

    init {
        // jaudiotagger пишет много служебных сообщений, оставляем только ошибки.
        Logger.getLogger("org.jaudiotagger").level = Level.SEVERE
    }

    fun isAudio(file: File): Boolean =
        file.isFile && !file.name.startsWith(".") && file.extension.lowercase() in AUDIO_EXT

    /** Добавляет файлы и папки (папки обходятся рекурсивно). Возвращает число новых треков. */
    fun importPaths(paths: List<File>): Int {
        var added = 0
        for (p in paths) {
            val candidates = if (p.isDirectory) p.walkTopDown().filter { isAudio(it) }.toList()
            else listOf(p).filter { isAudio(it) }
            for (file in candidates) {
                if (addFile(file)) added++
            }
        }
        return added
    }

    /** Распаковывает аудио и локальную обложку из ZIP в папку приложения и добавляет в библиотеку. */
    fun importZip(zip: File): Int {
        val target = File(AppPaths.importedDir, UUID.randomUUID().toString()).apply { mkdirs() }
        val archive = runCatching { ZipFile(zip, Charsets.UTF_8) }
            .getOrElse { ZipFile(zip, Charset.forName("CP866")) }
        archive.use { zf ->
            val entries = zf.entries()
            var index = 0
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val rawName = entry.name.substringAfterLast('/').substringAfterLast('\\')
                val ext = rawName.substringAfterLast('.', "").lowercase()
                val baseLower = rawName.substringBeforeLast('.').lowercase()
                val isTrack = ext in AUDIO_EXT
                val isFolderCover = ext in IMAGE_EXT && baseLower in COVER_NAMES
                if (rawName.isBlank() || rawName.startsWith(".") || (!isTrack && !isFolderCover)) continue
                var out = File(target, rawName)
                if (out.exists()) {
                    index++
                    val base = rawName.substringBeforeLast('.')
                    out = File(target, "${base}_$index.$ext")
                }
                zf.getInputStream(entry).use { input ->
                    out.outputStream().buffered().use { output -> input.copyTo(output) }
                }
            }
        }
        return importPaths(listOf(target))
    }

    private fun addFile(file: File): Boolean = Database.insertTrack(readMeta(file)) != null

    /** Ищет локальную обложку рядом с файлом (cover.jpg, folder.png, либо одноимённую картинку). */
    private fun findSidecarCover(file: File): String? {
        val dir = file.parentFile ?: return null
        val siblings = dir.listFiles()?.filter { it.isFile && it.extension.lowercase() in IMAGE_EXT }.orEmpty()
        if (siblings.isEmpty()) return null
        val exactMatch = siblings.firstOrNull { it.nameWithoutExtension.equals(file.nameWithoutExtension, ignoreCase = true) }
            ?: siblings.firstOrNull { it.nameWithoutExtension.lowercase() in COVER_NAMES }
            ?: return null
        val out = File(AppPaths.coversDir, "${exactMatch.absolutePath.hashCode()}.${exactMatch.extension.lowercase()}")
        if (!out.exists()) runCatching { exactMatch.copyTo(out, overwrite = true) }
        return out.takeIf { it.exists() }?.absolutePath
    }

    /** Читает теги и обложку. Если тегов нет, название берётся из имени файла. */
    private fun readMeta(file: File): Track {
        var title = file.nameWithoutExtension
        var artist = "Неизвестный исполнитель"
        var album = "Без альбома"
        var duration = 0L
        var cover: String? = null

        runCatching {
            val audio = AudioFileIO.read(file)
            duration = audio.audioHeader.trackLength * 1000L
            audio.tag?.let { tag ->
                tag.getFirst(FieldKey.TITLE).takeIf { it.isNotBlank() }?.let { title = it }
                tag.getFirst(FieldKey.ARTIST).takeIf { it.isNotBlank() }?.let { artist = it }
                tag.getFirst(FieldKey.ALBUM).takeIf { it.isNotBlank() }?.let { album = it }
                tag.firstArtwork?.binaryData?.let { bytes ->
                    val out = File(AppPaths.coversDir, "${file.absolutePath.hashCode()}.jpg")
                    out.writeBytes(bytes)
                    cover = out.absolutePath
                }
            }
        }

        if (cover == null) {
            cover = findSidecarCover(file)
        }

        return Track(
            id = 0,
            path = file.absolutePath,
            title = title,
            artist = artist,
            album = album,
            durationMs = duration,
            coverPath = cover
        )
    }
}
