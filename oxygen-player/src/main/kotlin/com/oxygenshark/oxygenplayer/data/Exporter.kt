package com.oxygenshark.oxygenplayer.data

import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.ArtworkFactory

/** Экспорт треков библиотеки или плейлиста в ZIP с вшитыми метаданными, обложками и текстами песен. */
object Exporter {
    private val STATIC_IMAGE_EXT = setOf("jpg", "jpeg", "png", "bmp")

    fun exportToZip(tracks: List<Track>, targetZip: File, numbered: Boolean = false): Int {
        if (tracks.isEmpty()) return 0

        val tempDir = Files.createTempDirectory("oxygen-export-${UUID.randomUUID()}").toFile()
        val usedNames = mutableSetOf<String>()
        var exportedCount = 0
        val padWidth = if (tracks.size >= 100) 3 else 2

        try {
            targetZip.outputStream().buffered().use { rawOut ->
                ZipOutputStream(rawOut).use { zip ->
                    for ((idx, track) in tracks.withIndex()) {
                        val sourceFile = File(track.path)
                        if (!sourceFile.exists() || !sourceFile.isFile) continue

                        val ext = sourceFile.extension.lowercase()
                        val rawBaseName = if (numbered) {
                            val prefix = (idx + 1).toString().padStart(padWidth, '0')
                            "$prefix - ${buildBaseName(track)}"
                        } else {
                            buildBaseName(track)
                        }
                        val uniqueBase = makeUniqueBaseName(rawBaseName, ext, usedNames)

                        val tempAudio = File(tempDir, "$uniqueBase.$ext")
                        sourceFile.copyTo(tempAudio, overwrite = true)

                        val lyricsText = Database.getLyrics(track.id)
                        embedMetadata(tempAudio, track, lyricsText)

                        // 1. Кладём аудиофайл с вшитыми тегами и обложкой
                        zip.putNextEntry(ZipEntry("$uniqueBase.$ext"))
                        tempAudio.inputStream().buffered().use { it.copyTo(zip) }
                        zip.closeEntry()

                        // 2. Если есть текст — кладём рядом .lrc или .txt для плееров, читающих внешние файлы
                        if (lyricsText.isNotBlank()) {
                            val isSynced = Regex("""\[\d{1,2}:\d{2}""").containsMatchIn(lyricsText)
                            val lyricExt = if (isSynced) "lrc" else "txt"
                            zip.putNextEntry(ZipEntry("$uniqueBase.$lyricExt"))
                            zip.write(lyricsText.toByteArray(Charsets.UTF_8))
                            zip.closeEntry()
                        }

                        tempAudio.delete()
                        exportedCount++
                    }
                }
            }
        } finally {
            tempDir.deleteRecursively()
        }

        return exportedCount
    }

    private fun embedMetadata(audioFile: File, track: Track, lyricsText: String) {
        runCatching {
            val audio = AudioFileIO.read(audioFile)
            val tag = audio.tagOrCreateAndSetDefault

            if (track.title.isNotBlank()) {
                tag.setField(FieldKey.TITLE, track.title)
            }
            if (track.artist.isNotBlank()) {
                tag.setField(FieldKey.ARTIST, track.artist)
            }
            if (track.album.isNotBlank() && track.album != "Без альбома") {
                tag.setField(FieldKey.ALBUM, track.album)
            }
            if (lyricsText.isNotBlank()) {
                tag.setField(FieldKey.LYRICS, lyricsText)
            }

            val coverFile = track.coverPath?.let { File(it) }?.takeIf { it.exists() && it.isFile }
            if (coverFile != null && coverFile.extension.lowercase() in STATIC_IMAGE_EXT) {
                val artwork = ArtworkFactory.createArtworkFromFile(coverFile)
                tag.deleteArtworkField()
                tag.setField(artwork)
            }

            audio.commit()
        }
    }

    private fun buildBaseName(track: Track): String {
        val raw = listOf(track.artist, track.title)
            .filter { it.isNotBlank() }
            .joinToString(" - ")
            .ifBlank { File(track.path).nameWithoutExtension }
        return sanitizeFileName(raw)
    }

    private fun sanitizeFileName(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|]"""), "_")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifBlank { "track" }

    private fun makeUniqueBaseName(base: String, ext: String, used: MutableSet<String>): String {
        var candidate = base
        var counter = 2
        while ("$candidate.$ext".lowercase() in used) {
            candidate = "$base ($counter)"
            counter++
        }
        used.add("$candidate.$ext".lowercase())
        return candidate
    }
}
