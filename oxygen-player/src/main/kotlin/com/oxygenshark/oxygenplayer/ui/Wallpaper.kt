package com.oxygenshark.oxygenplayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.oxygenshark.oxygenplayer.ui.theme.Tint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.imageio.ImageIO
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

object WallpaperDiagnostics {
    var status by mutableStateOf<String?>(null)
}

sealed interface Wallpaper {
    data object None : Wallpaper
    data class Still(val path: String) : Wallpaper
    data class Animated(val path: String) : Wallpaper

    fun encode(): String = when (this) {
        None -> "none"
        is Still -> "still:$path"
        is Animated -> "animated:$path"
    }

    companion object {
        fun decode(text: String?): Wallpaper = when {
            text == null || text == "none" -> None
            text.startsWith("still:") -> Still(text.removePrefix("still:"))
            text.startsWith("animated:") -> Animated(text.removePrefix("animated:"))
            else -> None
        }

        val STILL_EXT = setOf("png", "jpg", "jpeg", "bmp")
        val ANIMATED_IMAGE_EXT = setOf("gif", "webp")
        val VIDEO_EXT = setOf("mp4", "webm", "mkv", "avi", "mov", "m4v")
        val ALL_EXT = STILL_EXT + ANIMATED_IMAGE_EXT + VIDEO_EXT

        private fun extension(path: String): String = path.substringAfterLast('.', "").lowercase()

        fun isStillImage(path: String): Boolean = extension(path) in STILL_EXT
        fun isAnimatedImage(path: String): Boolean = extension(path) in ANIMATED_IMAGE_EXT
        fun isVideo(path: String): Boolean = extension(path) in VIDEO_EXT
        fun isAnimatedMedia(path: String): Boolean = isAnimatedImage(path) || isVideo(path)
        fun isSupported(path: String): Boolean = extension(path) in ALL_EXT
    }
}

@Composable
fun WallpaperBackground(wallpaper: Wallpaper, tint: Tint, isWindowFocused: Boolean = true) {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(tint.center, tint.mid, tint.edge),
                    radius = 1400f
                )
            )
    )

    when (wallpaper) {
        is Wallpaper.Still -> {
            WallpaperDiagnostics.status = null
            StillLayer(wallpaper.path)
        }
        is Wallpaper.Animated -> AnimatedLayer(wallpaper.path, isWindowFocused)
        Wallpaper.None -> WallpaperDiagnostics.status = null
    }
}

@Composable
private fun StillLayer(path: String) {
    val blur = Appearance.blur
    val bitmap by produceState<ImageBitmap?>(initialValue = null, path, blur) {
        value = withContext(Dispatchers.IO) {
            runCatching { loadWallpaperBitmap(path, blur) }.getOrNull()
        }
    }
    bitmap?.let {
        Image(
            bitmap = it,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = Appearance.dim.coerceIn(0f, 1f))))
    }
}

@Composable
private fun AnimatedLayer(path: String, isWindowFocused: Boolean) {
    val blur = Appearance.blur
    val frameState = remember(path) { mutableStateOf<ImageBitmap?>(null) }
    val pausedState = rememberUpdatedState(!isWindowFocused)
    val blurState = rememberUpdatedState(blur)

    DisposableEffect(path) {
        val engine = AnimatedWallpaperEngine(
            path = path,
            paused = { pausedState.value },
            blurRadius = { blurState.value },
            onFrame = { bmp -> frameState.value = bmp }
        )
        engine.start()
        onDispose { engine.stop() }
    }

    val currentBitmap = frameState.value
    if (currentBitmap != null) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val srcW = currentBitmap.width.toFloat()
            val srcH = currentBitmap.height.toFloat()
            if (srcW > 0f && srcH > 0f) {
                val scale = max(size.width / srcW, size.height / srcH)
                val dstW = (srcW * scale).roundToInt()
                val dstH = (srcH * scale).roundToInt()
                val offsetX = ((size.width - dstW) / 2f).roundToInt()
                val offsetY = ((size.height - dstH) / 2f).roundToInt()

                drawImage(
                    image = currentBitmap,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(currentBitmap.width, currentBitmap.height),
                    dstOffset = IntOffset(offsetX, offsetY),
                    dstSize = IntSize(dstW, dstH),
                    filterQuality = FilterQuality.Low
                )
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = Appearance.dim.coerceIn(0f, 1f))))
    }
}

private class AnimatedWallpaperEngine(
    private val path: String,
    private val paused: () -> Boolean,
    private val blurRadius: () -> Int,
    private val onFrame: (ImageBitmap) -> Unit
) {
    private val running = AtomicBoolean(true)
    private var thread: Thread? = null

    fun start() {
        val worker = Thread({
            try {
                if (Wallpaper.isVideo(path)) {
                    runVideoLoop()
                } else {
                    runAnimatedImageLoop()
                }
            } catch (_: InterruptedException) {
            } catch (t: Throwable) {
                WallpaperDiagnostics.status = "Ошибка обоев: ${t.message ?: t.javaClass.simpleName}"
            }
        }, "OxygenWallpaper-Decoder").apply {
            isDaemon = true
            priority = (Thread.NORM_PRIORITY - 2).coerceAtLeast(Thread.MIN_PRIORITY)
        }
        thread = worker
        worker.start()
    }

    fun stop() {
        running.set(false)
        thread?.interrupt()
        thread = null
    }

    private fun runAnimatedImageLoop() {
        val file = File(path)
        if (!file.exists()) {
            WallpaperDiagnostics.status = "Файл обоев не найден: $path"
            return
        }
        val data = Data.makeFromBytes(file.readBytes())
        val codec = Codec.makeFromData(data)
        val frameCount = codec.frameCount
        val srcW = codec.width
        val srcH = codec.height
        val info = ImageInfo(srcW, srcH, ColorType.BGRA_8888, ColorAlphaType.PREMUL)

        if (frameCount <= 1) {
            val bmp = Bitmap().apply { allocPixels(info) }
            codec.readPixels(bmp, 0)
            val raw = bmp.readPixels(info, srcW * 4, 0, 0)
            bmp.close()
            codec.close()
            if (raw != null) {
                onFrame(buildImageBitmap(raw, srcW, srcH, blurRadius()))
                WallpaperDiagnostics.status = null
            }
            return
        }

        val frameInfos = codec.framesInfo
        val decodeBmp = Bitmap().apply { allocPixels(info) }
        var frameIndex = 0
        WallpaperDiagnostics.status = null

        try {
            while (running.get() && !Thread.currentThread().isInterrupted) {
                if (paused()) {
                    Thread.sleep(150)
                    continue
                }

                codec.readPixels(decodeBmp, frameIndex)
                val raw = decodeBmp.readPixels(info, srcW * 4, 0, 0)
                if (raw != null) {
                    onFrame(buildImageBitmap(raw, srcW, srcH, blurRadius()))
                }

                val durationMs = frameInfos.getOrNull(frameIndex)?.duration?.toLong() ?: 50L
                val safeDelay = if (durationMs <= 10L) 50L else durationMs
                frameIndex = (frameIndex + 1) % frameCount
                Thread.sleep(safeDelay)
            }
        } finally {
            runCatching { decodeBmp.close() }
            runCatching { codec.close() }
        }
    }

    private fun runVideoLoop() {
        val file = File(path)
        if (!file.exists()) {
            WallpaperDiagnostics.status = "Файл видео не найден: $path"
            return
        }

        WallpaperDiagnostics.status = "Запуск видеообоев..."

        // 1. Сначала пробуем GStreamer (предустановлен на Fedora, поддерживает OpenH264 и VA-API)
        if (runVideoWithGStreamer(file)) return

        // 2. Затем пробуем ffmpeg в отдельном фоновом процессе
        if (running.get() && !Thread.currentThread().isInterrupted) {
            if (runVideoWithFfmpeg(file)) return
        }

        // 3. Резерв: встроенный libVLC
        if (running.get() && !Thread.currentThread().isInterrupted) {
            if (runVideoWithVlc(file)) return
        }

        if (running.get()) {
            WallpaperDiagnostics.status = "Не удалось декодировать MP4. Установите gstreamer1-plugins-bad-free / ffmpeg или libvlc."
        }
    }

    private fun runVideoWithGStreamer(file: File): Boolean {
        val w = 960
        val h = 540
        val frameBytes = w * h * 4
        var anyFrame = false

        while (running.get() && !Thread.currentThread().isInterrupted) {
            if (paused()) {
                Thread.sleep(150)
                continue
            }
            var proc: Process? = null
            try {
                val sinkCaps = "video/x-raw,format=BGRA,width=$w,height=$h,framerate=60/1"
                val videoSink = "videoconvert ! videoscale ! videorate ! $sinkCaps ! fdsink fd=1 sync=true"
                proc = ProcessBuilder(
                    "gst-launch-1.0", "-q",
                    "playbin",
                    "uri=${file.toURI()}",
                    "audio-sink=fakesink",
                    "video-sink=$videoSink"
                ).redirectError(ProcessBuilder.Redirect.DISCARD).start()

                val input = proc.inputStream
                val buf = ByteArray(frameBytes)
                while (running.get() && !Thread.currentThread().isInterrupted) {
                    if (paused()) {
                        Thread.sleep(150)
                        continue
                    }
                    if (!readFully(input, buf)) break
                    val copy = buf.copyOf()
                    forceOpaqueAlpha(copy)
                    onFrame(buildImageBitmap(copy, w, h, blurRadius()))
                    if (!anyFrame) {
                        anyFrame = true
                        WallpaperDiagnostics.status = null
                    }
                }
                if (!anyFrame) return false
            } catch (_: Throwable) {
                return anyFrame
            } finally {
                runCatching { proc?.destroyForcibly() }
            }
        }
        return anyFrame
    }

    private fun runVideoWithFfmpeg(file: File): Boolean {
        val w = 960
        val h = 540
        val frameBytes = w * h * 4
        var anyFrame = false

        while (running.get() && !Thread.currentThread().isInterrupted) {
            if (paused()) {
                Thread.sleep(150)
                continue
            }
            var proc: Process? = null
            try {
                proc = ProcessBuilder(
                    "ffmpeg", "-nostdin", "-loglevel", "quiet",
                    "-stream_loop", "-1",
                    "-re",
                    "-i", file.absolutePath,
                    "-vf", "scale=$w:$h:force_original_aspect_ratio=increase,crop=$w:$h",
                    "-pix_fmt", "bgra",
                    "-f", "rawvideo",
                    "pipe:1"
                ).redirectError(ProcessBuilder.Redirect.DISCARD).start()

                val input = proc.inputStream
                val buf = ByteArray(frameBytes)
                while (running.get() && !Thread.currentThread().isInterrupted) {
                    if (paused()) {
                        Thread.sleep(150)
                        continue
                    }
                    if (!readFully(input, buf)) break
                    val copy = buf.copyOf()
                    forceOpaqueAlpha(copy)
                    onFrame(buildImageBitmap(copy, w, h, blurRadius()))
                    if (!anyFrame) {
                        anyFrame = true
                        WallpaperDiagnostics.status = null
                    }
                }
                if (!anyFrame) return false
            } catch (_: Throwable) {
                return anyFrame
            } finally {
                runCatching { proc?.destroyForcibly() }
            }
        }
        return anyFrame
    }

    private fun runVideoWithVlc(file: File): Boolean {
        var factory: MediaPlayerFactory? = null
        var player: EmbeddedMediaPlayer? = null
        val pendingFrame = AtomicReference<ByteArray?>(null)
        val frameDims = AtomicReference(0 to 0)
        var anyFrameDelivered = false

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
                    val maxDim = 1280.0
                    val scale = min(1.0, maxDim / max(1, max(sourceWidth, sourceHeight)))
                    val w = (max(16, (sourceWidth * scale).roundToInt()) / 2) * 2
                    val h = (max(16, (sourceHeight * scale).roundToInt()) / 2) * 2
                    frameDims.set(w to h)
                    return RV32BufferFormat(w, h)
                }

                override fun allocatedBuffers(buffers: Array<ByteBuffer>) {}
            }

            val renderCallback = RenderCallback { _, nativeBuffers, bufferFormat ->
                if (!running.get() || paused()) return@RenderCallback
                val buf = nativeBuffers[0]
                val size = bufferFormat.width * bufferFormat.height * 4
                if (buf.remaining() >= size) {
                    val copy = ByteArray(size)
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
                    if (running.get()) {
                        mediaPlayer.controls().setPosition(0f)
                        mediaPlayer.controls().play()
                    }
                }
            })

            player.media().start(file.absolutePath)

            var wasPaused = false
            val startDeadline = System.currentTimeMillis() + 3000L

            while (running.get() && !Thread.currentThread().isInterrupted) {
                val isPausedNow = paused()
                if (isPausedNow != wasPaused) {
                    wasPaused = isPausedNow
                    if (isPausedNow) player.controls().pause() else player.controls().play()
                }
                if (isPausedNow) {
                    Thread.sleep(150)
                    continue
                }

                val bytes = pendingFrame.getAndSet(null)
                if (bytes != null) {
                    val (w, h) = frameDims.get()
                    if (w > 0 && h > 0 && bytes.size == w * h * 4) {
                        forceOpaqueAlpha(bytes)
                        onFrame(buildImageBitmap(bytes, w, h, blurRadius()))
                        if (!anyFrameDelivered) {
                            anyFrameDelivered = true
                            WallpaperDiagnostics.status = null
                        }
                    }
                } else if (!anyFrameDelivered && System.currentTimeMillis() > startDeadline) {
                    break
                }
                Thread.sleep(16)
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { player?.controls()?.stop() }
            runCatching { player?.release() }
            runCatching { factory?.release() }
        }
        return anyFrameDelivered
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }

    private fun forceOpaqueAlpha(bgra: ByteArray) {
        var i = 3
        while (i < bgra.size) {
            bgra[i] = 0xFF.toByte()
            i += 4
        }
    }

    private fun buildImageBitmap(rawBgra: ByteArray, w: Int, h: Int, blur: Int): ImageBitmap {
        if (blur <= 0) {
            val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
            val raster = SkiaImage.makeRaster(info, rawBgra, w * 4)
            val bmp = raster.toComposeImageBitmap()
            raster.close()
            return bmp
        }

        val scale = min(1.0, 480.0 / max(1, max(w, h)))
        val sw = max(8, (w * scale).toInt())
        val sh = max(8, (h * scale).toInt())

        val small = IntArray(sw * sh)
        for (y in 0 until sh) {
            val sy = (y * h) / sh
            for (x in 0 until sw) {
                val sx = (x * w) / sw
                val idx = (sy * w + sx) * 4
                val b = rawBgra[idx].toInt() and 0xFF
                val g = rawBgra[idx + 1].toInt() and 0xFF
                val r = rawBgra[idx + 2].toInt() and 0xFF
                val a = rawBgra[idx + 3].toInt() and 0xFF
                small[y * sw + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        val scaledBlur = max(1, (blur * scale * 1.5).roundToInt())
        val tmp = IntArray(small.size)
        blurPass(small, tmp, sw, sh, scaledBlur, horizontal = true)
        blurPass(tmp, small, sw, sh, scaledBlur, horizontal = false)

        val outBytes = ByteArray(sw * sh * 4)
        for (i in small.indices) {
            val p = small[i]
            val o = i * 4
            outBytes[o] = (p and 0xFF).toByte()
            outBytes[o + 1] = ((p shr 8) and 0xFF).toByte()
            outBytes[o + 2] = ((p shr 16) and 0xFF).toByte()
            outBytes[o + 3] = ((p ushr 24) and 0xFF).toByte()
        }

        val outInfo = ImageInfo(sw, sh, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
        val raster = SkiaImage.makeRaster(outInfo, outBytes, sw * 4)
        val bmp = raster.toComposeImageBitmap()
        raster.close()
        return bmp
    }
}

fun extractWallpaperPreviewFrame(path: String): BufferedImage? {
    val file = File(path)
    if (!file.exists()) return null

    if (Wallpaper.isStillImage(path)) {
        return runCatching { ImageIO.read(file) }.getOrNull()
    }

    if (Wallpaper.isAnimatedImage(path)) {
        return runCatching {
            val codec = Codec.makeFromData(Data.makeFromBytes(file.readBytes()))
            val w = codec.width
            val h = codec.height
            val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
            val bmp = Bitmap().apply { allocPixels(info) }
            codec.readPixels(bmp, 0)
            val raw = bmp.readPixels(info, w * 4, 0, 0)
            bmp.close()
            codec.close()
            raw ?: return@runCatching null
            bgraBytesToBufferedImage(raw, w, h)
        }.getOrNull()
    }

    if (Wallpaper.isVideo(path)) {
        var result: BufferedImage? = null
        val done = AtomicBoolean(false)
        val factory = runCatching {
            MediaPlayerFactory("--no-audio", "--quiet", "--no-video-title-show", "--avcodec-hw=none")
        }.getOrNull() ?: return null

        try {
            val player = factory.mediaPlayers().newEmbeddedMediaPlayer()
            val formatCallback = object : BufferFormatCallback {
                override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
                    val scale = min(1.0, 320.0 / max(1, max(sourceWidth, sourceHeight)))
                    val w = max(16, (sourceWidth * scale).roundToInt())
                    val h = max(16, (sourceHeight * scale).roundToInt())
                    return RV32BufferFormat(w, h)
                }

                override fun allocatedBuffers(buffers: Array<ByteBuffer>) {}
            }
            val renderCallback = RenderCallback { _, nativeBuffers, bufferFormat ->
                if (!done.getAndSet(true)) {
                    val buf = nativeBuffers[0]
                    val size = bufferFormat.width * bufferFormat.height * 4
                    if (buf.remaining() >= size) {
                        val bytes = ByteArray(size)
                        buf.get(bytes)
                        result = bgraBytesToBufferedImage(bytes, bufferFormat.width, bufferFormat.height)
                    }
                }
            }
            player.videoSurface().set(
                CallbackVideoSurface(formatCallback, renderCallback, true, VideoSurfaceAdapters.getVideoSurfaceAdapter())
            )
            player.media().start(file.absolutePath)

            val deadline = System.currentTimeMillis() + 2500L
            while (!done.get() && System.currentTimeMillis() < deadline) {
                Thread.sleep(25)
            }
            player.controls().stop()
            player.release()
        } catch (_: Throwable) {
        } finally {
            runCatching { factory.release() }
        }
        return result
    }

    return null
}

private fun bgraBytesToBufferedImage(bytes: ByteArray, w: Int, h: Int): BufferedImage {
    val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
    val argb = IntArray(w * h)
    for (i in argb.indices) {
        val o = i * 4
        val b = bytes[o].toInt() and 0xFF
        val g = bytes[o + 1].toInt() and 0xFF
        val r = bytes[o + 2].toInt() and 0xFF
        argb[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
    img.setRGB(0, 0, w, h, argb, 0, w)
    return img
}

private fun loadWallpaperBitmap(path: String, blur: Int): ImageBitmap? {
    if (blur <= 0) {
        val file = File(path)
        if (!file.exists()) return null
        return runCatching {
            val skiaImg = SkiaImage.makeFromEncoded(file.readBytes())
            val w = skiaImg.width
            val h = skiaImg.height
            val longest = max(w, h)
            if (longest <= 1920) {
                skiaImg.toComposeImageBitmap()
            } else {
                val scale = 1920f / longest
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
            file.inputStream().use { loadImageBitmap(it) }
        }
    }
    val src = ImageIO.read(File(path)) ?: return null
    val scale = minOf(1.0, 960.0 / src.width)
    val w = maxOf(1, (src.width * scale).toInt())
    val h = maxOf(1, (src.height * scale).toInt())
    val small = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
    val g = small.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    g.drawImage(src, 0, 0, w, h, null)
    g.dispose()

    val px = IntArray(w * h)
    small.getRGB(0, 0, w, h, px, 0, w)
    val tmp = IntArray(px.size)
    repeat(2) {
        blurPass(px, tmp, w, h, blur, horizontal = true)
        blurPass(tmp, px, w, h, blur, horizontal = false)
    }
    small.setRGB(0, 0, w, h, px, 0, w)

    val out = ByteArrayOutputStream()
    ImageIO.write(small, "png", out)
    return out.toByteArray().inputStream().use { loadImageBitmap(it) }
}

private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
    val lines = if (horizontal) h else w
    val len = if (horizontal) w else h
    val n = 2 * r + 1
    for (line in 0 until lines) {
        var sa = 0
        var sr = 0
        var sg = 0
        var sb = 0
        for (i in -r..r) {
            val c = i.coerceIn(0, len - 1)
            val p = src[if (horizontal) line * w + c else c * w + line]
            sa += p ushr 24
            sr += (p shr 16) and 255
            sg += (p shr 8) and 255
            sb += p and 255
        }
        for (i in 0 until len) {
            dst[if (horizontal) line * w + i else i * w + line] =
                ((sa / n) shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
            val ai = (i + r + 1).coerceAtMost(len - 1)
            val ri = (i - r).coerceAtLeast(0)
            val add = src[if (horizontal) line * w + ai else ai * w + line]
            val rem = src[if (horizontal) line * w + ri else ri * w + line]
            sa += (add ushr 24) - (rem ushr 24)
            sr += ((add shr 16) and 255) - ((rem shr 16) and 255)
            sg += ((add shr 8) and 255) - ((rem shr 8) and 255)
            sb += (add and 255) - (rem and 255)
        }
    }
}
