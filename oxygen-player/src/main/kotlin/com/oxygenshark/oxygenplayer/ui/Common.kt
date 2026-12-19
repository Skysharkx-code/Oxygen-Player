package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.oxygenshark.oxygenplayer.data.AppPaths
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.CallbackVideoSurface
import uk.co.caprica.vlcj.player.embedded.videosurface.VideoSurfaceAdapters
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat

val AUDIO_FILTER = FileNameExtensionFilter("Аудио", "mp3", "flac", "m4a", "aac", "ogg", "opus", "wav")
val ZIP_FILTER = FileNameExtensionFilter("ZIP-архив", "zip")
val IMAGE_FILTER = FileNameExtensionFilter(
    "Картинки, GIF и MP4",
    "png", "jpg", "jpeg", "bmp", "webp", "gif", "mp4", "webm", "mkv", "mov", "m4v", "avi"
)
val PLAYLIST_COVER_FILTER = IMAGE_FILTER

private val COVER_GIF_EXT = setOf("gif", "webp")
private val COVER_VIDEO_EXT = setOf("mp4", "webm", "mkv", "mov", "m4v", "avi")

/**
 * Выделенный пул фоновых потоков с пониженным приоритетом специально для декодирования
 * анимированных обложек (GIF / MP4) отдельно от аудиоплеера, UI и синхронизированного текста.
 */
internal object CoverMediaExecutor {
    private val counter = AtomicInteger(1)
    val pool = Executors.newCachedThreadPool(ThreadFactory { r ->
        Thread(r, "OxygenCoverMedia-Thread-${counter.getAndIncrement()}").apply {
            isDaemon = true
            priority = (Thread.NORM_PRIORITY - 2).coerceAtLeast(Thread.MIN_PRIORITY)
        }
    })
}

/**
 * Системное окно выбора файлов или папки.
 * Сначала zenity (GTK, тёмная тема), потом AWT FileDialog, для папок в крайнем случае JFileChooser.
 * Возвращает пустой список, если отменили.
 */
fun chooseFiles(
    multi: Boolean = false,
    dirs: Boolean = false,
    filter: FileNameExtensionFilter? = null
): List<File> {
    val title = tr(if (dirs) "Выберите папку" else "Выберите файлы")
    val pattern = filter?.let { f -> tr(f.description) + " | " + f.extensions.joinToString(" ") { "*.$it" } }
    zenityFiles(title, multi, dirs, pattern)?.let { return it }
    if (dirs) return chooseWithSwing(multi = false, dirs = true, filter = null)

    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD).apply {
        isMultipleMode = multi
        if (filter != null) {
            setFilenameFilter { _, name -> filter.accept(File(name)) }
        }
    }
    dialog.isVisible = true
    val files = dialog.files ?: return emptyList()
    return files.toList()
}

/** Выбор картинки, GIF или MP4-обложки и копирование её в папку обложек. Возвращает путь или null, если отменили. */
fun pickAndStoreCover(allowGif: Boolean = true): String? {
    val filter = if (allowGif) PLAYLIST_COVER_FILTER else IMAGE_FILTER
    val picked = chooseFiles(filter = filter).firstOrNull() ?: return null
    val ext = picked.extension.lowercase()
    return runCatching {
        if (ext == "webp") {
            // Если это анимированный WebP — оставляем как есть, если статичный — переводим в PNG.
            val data = Data.makeFromBytes(picked.readBytes())
            val codec = runCatching { Codec.makeFromData(data) }.getOrNull()
            val frames = codec?.frameCount ?: 1
            codec?.close()
            if (frames > 1) {
                val target = File(AppPaths.coversDir, "${UUID.randomUUID()}.webp")
                picked.copyTo(target, overwrite = true)
                target.absolutePath
            } else {
                val image = ImageIO.read(picked) ?: error("Не удалось прочитать webp")
                val target = File(AppPaths.coversDir, "${UUID.randomUUID()}.png")
                ImageIO.write(image, "png", target)
                target.absolutePath
            }
        } else {
            val target = File(AppPaths.coversDir, "${UUID.randomUUID()}.$ext")
            picked.copyTo(target, overwrite = true)
            target.absolutePath
        }
    }.getOrNull()
}

/**
 * Системный диалог через zenity (GTK) с тёмной темой, как у приложения Файлы.
 * Возвращает null, если zenity не установлен. Пустой список — отмена.
 * pattern — фильтр в формате zenity, например "Аудио | *.mp3 *.flac".
 */
fun zenityFiles(title: String, multi: Boolean, dirs: Boolean, pattern: String?): List<File>? {
    return try {
        val cmd = mutableListOf("zenity", "--file-selection", "--title=$title", "--separator=\n")
        if (multi) cmd += "--multiple"
        if (dirs) cmd += "--directory"
        if (pattern != null) cmd += "--file-filter=$pattern"
        val builder = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD)
        builder.environment()["GTK_THEME"] = "Adwaita:dark"
        val process = builder.start()
        val out = process.inputStream.bufferedReader().readText()
        if (process.waitFor() != 0) emptyList()
        else out.lines().filter { it.isNotBlank() }.map { File(it) }
    } catch (e: Exception) {
        null
    }
}

private fun chooseWithSwing(multi: Boolean, dirs: Boolean, filter: FileNameExtensionFilter?): List<File> {
    val chooser = JFileChooser().apply {
        isMultiSelectionEnabled = multi
        fileSelectionMode = if (dirs) JFileChooser.DIRECTORIES_ONLY else JFileChooser.FILES_ONLY
        if (filter != null) fileFilter = filter
    }
    if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return emptyList()
    return if (multi) chooser.selectedFiles.toList() else listOf(chooser.selectedFile)
}

/** Миллисекунды в формат м:сс. */
fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

/**
 * Обложка трека или плейлиста: статичная картинка, анимированный GIF/WebP или видео (MP4/WebM/MKV).
 * GIF и видео декодируются в отдельном фоновом потоке CoverMediaExecutor.
 */
private object CoverBitmapCache {
    private const val MAX_ENTRIES = 48
    private val map = object : LinkedHashMap<String, ImageBitmap>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun get(key: String): ImageBitmap? = map[key]

    @Synchronized
    fun put(key: String, bmp: ImageBitmap) {
        map[key] = bmp
    }
}

private fun decodeCachedCover(path: String, maxPx: Int): ImageBitmap? {
    val file = File(path)
    if (!file.exists()) return null
    val key = "$path@${file.lastModified()}@$maxPx"
    CoverBitmapCache.get(key)?.let { return it }

    val decoded = runCatching {
        val rawBytes = file.readBytes()
        val skiaImg = SkiaImage.makeFromEncoded(rawBytes)
        val w = skiaImg.width
        val h = skiaImg.height
        val longest = max(w, h)
        if (longest <= maxPx || maxPx <= 0) {
            skiaImg.toComposeImageBitmap()
        } else {
            val scale = maxPx.toFloat() / longest
            val tw = max(1, (w * scale).roundToInt())
            val th = max(1, (h * scale).roundToInt())
            val info = ImageInfo.makeN32Premul(tw, th)
            val surface = org.jetbrains.skia.Surface.makeRaster(info)
            surface.canvas.drawImageRect(
                skiaImg,
                org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()),
                org.jetbrains.skia.Rect.makeWH(tw.toFloat(), th.toFloat()),
                org.jetbrains.skia.SamplingMode.LINEAR,
                null,
                true
            )
            val snapshot = surface.makeImageSnapshot()
            val scaled = snapshot.toComposeImageBitmap()
            snapshot.close()
            surface.close()
            skiaImg.close()
            scaled
        }
    }.getOrElse {
        runCatching { file.inputStream().use { loadImageBitmap(it) } }.getOrNull()
    }

    if (decoded != null) CoverBitmapCache.put(key, decoded)
    return decoded
}

@Composable
fun CoverImage(path: String?, size: Dp, corner: Dp = 10.dp) {
    val ext = path?.substringAfterLast('.', "")?.lowercase().orEmpty()
    if (path != null && ext in COVER_VIDEO_EXT) {
        AnimatedCoverVideo(path = path, size = size, corner = corner)
        return
    }
    if (path != null && ext in COVER_GIF_EXT) {
        AnimatedCoverGif(path = path, size = size, corner = corner)
        return
    }
    val maxPx = if (size <= 96.dp) 256 else 640
    val initial = remember(path, maxPx) {
        if (path == null) null else CoverBitmapCache.get("$path@${File(path).lastModified()}@$maxPx")
    }
    val bitmap by produceState<ImageBitmap?>(initialValue = initial, path, maxPx) {
        value = if (path == null) null else withContext(Dispatchers.IO) {
            decodeCachedCover(path, maxPx)
        }
    }
    val shape = RoundedCornerShape(corner)
    val loaded = bitmap
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = null,
            modifier = Modifier.size(size).clip(shape),
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            Modifier.size(size).clip(shape).background(Color.White.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color.White.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun AnimatedCoverGif(path: String, size: Dp, corner: Dp) {
    var frame by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    val calm = CalmMode.on

    DisposableEffect(path, calm) {
        val running = AtomicBoolean(true)
        val future = CoverMediaExecutor.pool.submit {
            try {
                val file = File(path)
                if (!file.exists()) return@submit
                val data = Data.makeFromBytes(file.readBytes())
                val codec = Codec.makeFromData(data)
                val frameCount = codec.frameCount
                val info = ImageInfo.makeN32Premul(codec.width, codec.height)

                if (frameCount <= 1 || calm) {
                    val bmp = Bitmap().apply { allocPixels(info) }
                    codec.readPixels(bmp, 0)
                    frame = bmp.asComposeImageBitmap()
                    codec.close()
                    return@submit
                }

                val frameInfos = codec.framesInfo
                var index = 0
                try {
                    while (running.get() && !Thread.currentThread().isInterrupted) {
                        val bmp = Bitmap().apply { allocPixels(info) }
                        codec.readPixels(bmp, index)
                        frame = bmp.asComposeImageBitmap()

                        val durationMs = frameInfos.getOrNull(index)?.duration?.toLong() ?: 60L
                        val safeDelay = if (durationMs <= 10L) 60L else durationMs
                        index = (index + 1) % frameCount
                        Thread.sleep(safeDelay)
                    }
                } finally {
                    runCatching { codec.close() }
                }
            } catch (_: InterruptedException) {
            } catch (_: Throwable) {
            }
        }
        onDispose {
            running.set(false)
            future.cancel(true)
        }
    }

    val shape = RoundedCornerShape(corner)
    val loaded = frame
    if (loaded != null) {
        Image(
            bitmap = loaded,
            contentDescription = null,
            modifier = Modifier.size(size).clip(shape),
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            Modifier.size(size).clip(shape).background(Color.White.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color.White.copy(alpha = 0.6f))
        }
    }
}

/**
 * Видео-обложка (MP4/WebM/MKV): играет без звука в зацикленном режиме в отдельном фоновом потоке
 * CoverMediaExecutor через независимый экземпляр libVLC, не затрагивая звук и основной UI-поток.
 */
@Composable
private fun AnimatedCoverVideo(path: String, size: Dp, corner: Dp) {
    var frame by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    val calm = CalmMode.on

    DisposableEffect(path, calm) {
        val running = AtomicBoolean(true)
        val future = CoverMediaExecutor.pool.submit {
            val file = File(path)
            if (!file.exists()) return@submit

            var factory: MediaPlayerFactory? = null
            var player: EmbeddedMediaPlayer? = null
            val pendingFrame = AtomicReference<ByteArray?>(null)
            val frameDims = AtomicReference(0 to 0)

            try {
                factory = MediaPlayerFactory(
                    "--no-audio",
                    "--quiet",
                    "--no-video-title-show",
                    "--input-repeat=65535",
                    "--avcodec-hw=none"
                )
                player = factory.mediaPlayers().newEmbeddedMediaPlayer()

                val formatCallback = object : BufferFormatCallback {
                    override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
                        // Для квадратной обложки ограничиваем сторону до 480px в отдельном потоке декодера
                        val maxDim = 480.0
                        val scale = min(1.0, maxDim / max(1, max(sourceWidth, sourceHeight)))
                        val w = (max(16, (sourceWidth * scale).roundToInt()) / 2) * 2
                        val h = (max(16, (sourceHeight * scale).roundToInt()) / 2) * 2
                        frameDims.set(w to h)
                        return RV32BufferFormat(w, h)
                    }

                    override fun allocatedBuffers(buffers: Array<ByteBuffer>) {}
                }

                val renderCallback = RenderCallback { _, nativeBuffers, bufferFormat ->
                    if (!running.get()) return@RenderCallback
                    val buf = nativeBuffers[0]
                    val sizeBytes = bufferFormat.width * bufferFormat.height * 4
                    if (buf.remaining() >= sizeBytes) {
                        val copy = ByteArray(sizeBytes)
                        buf.get(copy)
                        pendingFrame.set(copy)
                    }
                }

                player.videoSurface().set(
                    CallbackVideoSurface(
                        formatCallback,
                        renderCallback,
                        true,
                        VideoSurfaceAdapters.getVideoSurfaceAdapter()
                    )
                )

                player.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                    override fun finished(mediaPlayer: MediaPlayer) {
                        if (running.get() && !calm) {
                            mediaPlayer.controls().setPosition(0f)
                            mediaPlayer.controls().play()
                        }
                    }
                })

                player.media().start(file.absolutePath)

                var firstRendered = false
                while (running.get() && !Thread.currentThread().isInterrupted) {
                    val bytes = pendingFrame.getAndSet(null)
                    if (bytes != null) {
                        val (w, h) = frameDims.get()
                        if (w > 0 && h > 0 && bytes.size == w * h * 4) {
                            val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
                            var i = 3
                            while (i < bytes.size) { bytes[i] = 0xFF.toByte(); i += 4 }
                            val rasterImg = SkiaImage.makeRaster(info, bytes, w * 4)
                            frame = rasterImg.toComposeImageBitmap()
                            rasterImg.close()
                            firstRendered = true
                            if (calm) {
                                player.controls().pause()
                                break
                            }
                        }
                    }
                    Thread.sleep(if (firstRendered) 20L else 10L)
                }
            } catch (_: InterruptedException) {
            } catch (_: Throwable) {
            } finally {
                runCatching { player?.controls()?.stop() }
                runCatching { player?.release() }
                runCatching { factory?.release() }
            }
        }

        onDispose {
            running.set(false)
            future.cancel(true)
        }
    }

    val shape = RoundedCornerShape(corner)
    val loaded = frame
    if (loaded != null) {
        Canvas(modifier = Modifier.size(size).clip(shape)) {
            val srcW = loaded.width.toFloat()
            val srcH = loaded.height.toFloat()
            if (srcW > 0f && srcH > 0f) {
                val scale = max(this.size.width / srcW, this.size.height / srcH)
                val dstW = (srcW * scale).roundToInt()
                val dstH = (srcH * scale).roundToInt()
                val offsetX = ((this.size.width - dstW) / 2f).roundToInt()
                val offsetY = ((this.size.height - dstH) / 2f).roundToInt()

                drawImage(
                    image = loaded,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(loaded.width, loaded.height),
                    dstOffset = IntOffset(offsetX, offsetY),
                    dstSize = IntSize(dstW, dstH),
                    filterQuality = FilterQuality.Low
                )
            }
        }
    } else {
        Box(
            Modifier.size(size).clip(shape).background(Color.White.copy(alpha = 0.1f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color.White.copy(alpha = 0.6f))
        }
    }
}

/** Системное окно сохранения ZIP-архива (zenity или AWT FileDialog). */
fun chooseSaveZipFile(defaultName: String = "oxygen-library.zip"): File? {
    val title = tr("Сохранить ZIP-архив")
    runCatching {
        val builder = ProcessBuilder(
            "zenity",
            "--file-selection",
            "--save",
            "--confirm-overwrite",
            "--title=$title",
            "--filename=$defaultName",
            "--file-filter=ZIP | *.zip"
        ).redirectError(ProcessBuilder.Redirect.DISCARD)
        builder.environment()["GTK_THEME"] = "Adwaita:dark"
        val process = builder.start()
        val out = process.inputStream.bufferedReader().readText().trim()
        if (process.waitFor() == 0 && out.isNotBlank()) {
            val f = File(out)
            return if (f.extension.equals("zip", ignoreCase = true)) f else File("${f.absolutePath}.zip")
        }
        if (process.exitValue() != 127) return null
    }

    val dialog = FileDialog(null as Frame?, title, FileDialog.SAVE).apply {
        file = defaultName
    }
    dialog.isVisible = true
    val selected = dialog.file ?: return null
    val f = File(dialog.directory, selected)
    return if (f.extension.equals("zip", ignoreCase = true)) f else File("${f.absolutePath}.zip")
}
