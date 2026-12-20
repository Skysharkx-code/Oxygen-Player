package com.oxygenshark.oxygenplayer.playback

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.Collections
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Извлекает реальный 40-полосный частотный спектр и энергию басовых ударов (beat onset)
 * из аудиофайла трека, чтобы визуалайзер реагировал точно в такт музыке.
 */
object AudioBeatAnalyzer {
    const val BANDS = 40
    private const val SAMPLE_RATE = 16000
    private const val FFT_SIZE = 512
    private const val HOP_SAMPLES = 320 // 20 мс на кадр (50 кадров/сек)
    private const val FRAME_MS = 20

    class TrackSpectrum(val path: String) {
        @Volatile
        var frames: Array<FloatArray> = emptyArray()

        @Volatile
        var beats: FloatArray = FloatArray(0)

        @Volatile
        var rmsLoudness: Float = 0.16f

        @Volatile
        var ready: Boolean = false

        /** Коэффициент выравнивания громкости относительно целевого уровня RMS 0.16. */
        fun recommendedGain(): Float {
            val rms = rmsLoudness
            if (rms <= 0.005f) return 1.0f
            return (0.16f / rms).coerceIn(0.55f, 1.25f)
        }

        fun sample(posMs: Double, outBands: FloatArray): Float {
            val f = frames
            val b = beats
            if (f.isEmpty()) return -1f
            val exactIdx = (posMs / FRAME_MS.toDouble()).coerceIn(0.0, (f.size - 1).toDouble())
            val i0 = exactIdx.toInt()
            val i1 = min(i0 + 1, f.size - 1)
            val frac = (exactIdx - i0).toFloat()
            val row0 = f[i0]
            val row1 = f[i1]
            val count = min(outBands.size, row0.size)
            for (k in 0 until count) {
                outBands[k] = row0[k] + (row1[k] - row0[k]) * frac
            }
            val b0 = b.getOrElse(i0) { 0f }
            val b1 = b.getOrElse(i1) { b0 }
            return b0 + (b1 - b0) * frac
        }
    }

    private val cache: MutableMap<String, TrackSpectrum> = Collections.synchronizedMap(
        object : LinkedHashMap<String, TrackSpectrum>(12, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TrackSpectrum>?): Boolean {
                return size > 8
            }
        }
    )

    private val hannWindow = FloatArray(FFT_SIZE) { n ->
        (0.5 * (1.0 - cos(2.0 * PI * n / (FFT_SIZE - 1)))).toFloat()
    }

    private val cosTable = FloatArray(FFT_SIZE / 2) { k -> cos(2.0 * PI * k / FFT_SIZE).toFloat() }
    private val sinTable = FloatArray(FFT_SIZE / 2) { k -> sin(2.0 * PI * k / FFT_SIZE).toFloat() }

    // Логарифмическая сетка 40 частотных полос от 45 Гц (саб-бас/кик) до 7600 Гц (тарелки/воздух).
    private val bandStartBin = IntArray(BANDS)
    private val bandEndBin = IntArray(BANDS)
    private val bandGain = FloatArray(BANDS)

    init {
        val minFreq = 45.0
        val maxFreq = 7600.0
        val nyquist = SAMPLE_RATE / 2.0
        val maxBin = FFT_SIZE / 2 - 1
        for (b in 0 until BANDS) {
            val f0 = minFreq * (maxFreq / minFreq).pow(b.toDouble() / BANDS)
            val f1 = minFreq * (maxFreq / minFreq).pow((b + 1).toDouble() / BANDS)
            val bin0 = ((f0 / nyquist) * maxBin).toInt().coerceIn(1, maxBin)
            val bin1 = max(bin0, ((f1 / nyquist) * maxBin).toInt().coerceIn(bin0, maxBin))
            bandStartBin[b] = bin0
            bandEndBin[b] = bin1
            // Подчёркиваем саб-бас/ударные (первые ~10 полос) и высокие частоты, выравнивая спад розового шума музыки.
            val norm = b.toFloat() / (BANDS - 1).toFloat()
            val bassPunch = if (norm < 0.25f) 1.32f - norm * 0.9f else 1.0f
            val trebleLift = 0.85f + 0.85f * norm.pow(1.25f)
            bandGain[b] = bassPunch * trebleLift
        }
    }

    fun getCached(path: String): TrackSpectrum? = cache[path]

    suspend fun analyze(path: String): TrackSpectrum = withContext(Dispatchers.IO) {
        cache[path]?.let { if (it.ready || it.frames.isNotEmpty()) return@withContext it }

        val spectrum = TrackSpectrum(path)
        cache[path] = spectrum

        val file = File(path)
        if (!file.exists() || !file.isFile) return@withContext spectrum

        // Декодируем в моно PCM 16 кГц. Порядок: mpv (он и так нужен для воспроизведения), затем ffmpeg, затем cvlc.
        val decoders = listOf(
            listOf(
                "mpv", "--no-config", "--no-video", "--no-terminal", "--really-quiet",
                "--load-scripts=no", "--ytdl=no", "--audio-display=no",
                "--audio-channels=mono", "--audio-samplerate=$SAMPLE_RATE", "--audio-format=s16",
                "--ao=pcm", "--ao-pcm-waveheader=no", "--ao-pcm-file=/dev/stdout",
                file.absolutePath
            ),
            listOf(
                "ffmpeg", "-v", "error", "-nostdin",
                "-i", file.absolutePath,
                "-f", "s16le", "-ac", "1", "-ar", SAMPLE_RATE.toString(),
                "-"
            ),
            listOf(
                "cvlc", "-I", "dummy", "--no-video", "--quiet",
                "--sout", "#transcode{acodec=s16l,channels=1,samplerate=$SAMPLE_RATE}:std{access=file,mux=raw,dst=-}",
                file.absolutePath,
                "vlc://quit"
            )
        )
        for (cmd in decoders) {
            runDecoder(cmd, spectrum)
            if (spectrum.frames.isNotEmpty()) break
        }

        spectrum.ready = true
        spectrum
    }

    private fun runDecoder(cmd: List<String>, target: TrackSpectrum): Boolean {
        val process = try {
            ProcessBuilder(cmd)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        } catch (_: Throwable) {
            return false
        }

        return try {
            process.inputStream.use { stream ->
                parsePcmStream(stream, target)
            }
            process.waitFor()
            target.frames.isNotEmpty()
        } catch (_: Throwable) {
            runCatching { process.destroyForcibly() }
            target.frames.isNotEmpty()
        }
    }

    private fun parsePcmStream(stream: InputStream, target: TrackSpectrum) {
        val byteBuf = ByteArray(8192)
        val ring = FloatArray(FFT_SIZE)
        var ringFill = 0
        var samplesSinceHop = 0

        val real = FloatArray(FFT_SIZE)
        val imag = FloatArray(FFT_SIZE)
        val mag = FloatArray(FFT_SIZE / 2)

        val frameList = ArrayList<FloatArray>(4096)
        val beatList = ArrayList<Float>(4096)

        var prevBassEnergy = 0f
        var runningPeak = 0.08f
        var beatEnvelope = 0f
        var beatCooldownFrames = 0
        val smoothedBands = FloatArray(BANDS) { 0.04f }
        var sumSq = 0.0
        var totalSamples = 0L

        var pendingByte: Int? = null

        while (true) {
            val read = stream.read(byteBuf)
            if (read <= 0) break

            var idx = 0
            if (pendingByte != null) {
                val lo = pendingByte
                val hi = byteBuf[0].toInt()
                val sample = ((hi shl 8) or (lo and 0xFF)).toShort() / 32768f
                pendingByte = null
                idx = 1

                if (ringFill < FFT_SIZE) {
                    ring[ringFill++] = sample
                } else {
                    System.arraycopy(ring, 1, ring, 0, FFT_SIZE - 1)
                    ring[FFT_SIZE - 1] = sample
                }
                samplesSinceHop++
            }

            while (idx + 1 < read) {
                val lo = byteBuf[idx].toInt() and 0xFF
                val hi = byteBuf[idx + 1].toInt()
                idx += 2
                val sample = ((hi shl 8) or lo).toShort() / 32768f
                sumSq += sample * sample
                totalSamples++

                if (ringFill < FFT_SIZE) {
                    ring[ringFill++] = sample
                } else {
                    System.arraycopy(ring, 1, ring, 0, FFT_SIZE - 1)
                    ring[FFT_SIZE - 1] = sample
                }
                samplesSinceHop++

                if (ringFill == FFT_SIZE && samplesSinceHop >= HOP_SAMPLES) {
                    samplesSinceHop = 0

                    for (n in 0 until FFT_SIZE) {
                        real[n] = ring[n] * hannWindow[n]
                        imag[n] = 0f
                    }
                    fft512(real, imag)

                    val half = FFT_SIZE / 2
                    for (k in 1 until half) {
                        val re = real[k]
                        val im = imag[k]
                        mag[k] = sqrt(re * re + im * im) / half
                    }

                    // Энергия саб-баса и кика (45..190 Гц -> бины 2..6) для детектора бита.
                    var bassEnergy = 0f
                    for (k in 2..6) {
                        bassEnergy += mag[k] * mag[k]
                    }
                    bassEnergy = sqrt(bassEnergy / 5f)

                    val bassFlux = max(0f, bassEnergy - prevBassEnergy * 1.15f)
                    prevBassEnergy = prevBassEnergy * 0.75f + bassEnergy * 0.25f

                    // Адаптивная нормализация (быстрая атака, плавный спад) для громких и тихих треков.
                    var frameMax = bassEnergy * 1.25f
                    val rawBands = FloatArray(BANDS)
                    for (b in 0 until BANDS) {
                        val b0 = bandStartBin[b]
                        val b1 = bandEndBin[b]
                        var peak = 0f
                        var sum = 0f
                        for (k in b0..b1) {
                            val v = mag[k]
                            if (v > peak) peak = v
                            sum += v
                        }
                        val avg = sum / (b1 - b0 + 1)
                        val combined = (peak * 0.68f + avg * 0.32f) * bandGain[b]
                        rawBands[b] = combined
                        if (combined > frameMax) frameMax = combined
                    }

                    runningPeak = if (frameMax > runningPeak) {
                        runningPeak * 0.65f + frameMax * 0.35f
                    } else {
                        max(0.015f, runningPeak * 0.995f)
                    }

                    if (beatCooldownFrames > 0) beatCooldownFrames--
                    val rawBeat = (bassFlux / (runningPeak * 0.62f)).coerceIn(0f, 1.25f)
                    val gatedBeat = if (beatCooldownFrames == 0 && rawBeat > 0.22f) {
                        beatCooldownFrames = 7 // ~140 мс анти-дребезг: ловим бочку 4/4, а не каждую 16-ю ноту быстрого баса
                        rawBeat.coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    beatEnvelope = max(gatedBeat, beatEnvelope * 0.76f)

                    val outRow = FloatArray(BANDS)
                    for (b in 0 until BANDS) {
                        val linear = (rawBands[b] / runningPeak).coerceIn(0f, 1.2f)
                        // Мягкая кривая без задирания тихих/плотных гармоник в потолок.
                        val compressed = (ln(1.0 + 1.45 * linear) / ln(2.45)).toFloat()
                        val bassBoost = if (b < 12) {
                            val weight = 1f - (b / 12f)
                            beatEnvelope * 0.14f * weight * weight
                        } else {
                            0f
                        }
                        val targetVal = (0.04f + compressed * 0.80f + bassBoost).coerceIn(0.04f, 0.96f)
                        // Временное сглаживание прямо между 20-мс кадрами БПФ убирает высокочастотную «дрожь» спектра.
                        val alpha = if (targetVal > smoothedBands[b]) 0.44f else 0.22f
                        smoothedBands[b] += (targetVal - smoothedBands[b]) * alpha
                        outRow[b] = smoothedBands[b]
                    }

                    frameList.add(outRow)
                    beatList.add(beatEnvelope)

                    // Публикуем прогрессивные срезы каждые 25 кадров (~0.5 сек трека),
                    // чтобы визуалайзер сразу начинал прыгать под бит ещё до окончания декодирования всего файла.
                    if (frameList.size % 25 == 0) {
                        target.frames = frameList.toTypedArray()
                        target.beats = beatList.toFloatArray()
                    }
                }
            }

            if (idx < read) {
                pendingByte = byteBuf[idx].toInt() and 0xFF
            }
        }

        if (totalSamples > 0L) {
            target.rmsLoudness = sqrt(sumSq / totalSamples.toDouble()).toFloat()
        }
        if (frameList.isNotEmpty()) {
            target.frames = frameList.toTypedArray()
            target.beats = beatList.toFloatArray()
        }
    }

    /** Быстрое 512-точечное БПФ (Radix-2 Cooley-Tukey) без аллокаций. */
    private fun fft512(real: FloatArray, imag: FloatArray) {
        var j = 0
        for (i in 0 until FFT_SIZE) {
            if (i < j) {
                val tr = real[i]
                real[i] = real[j]
                real[j] = tr
                val ti = imag[i]
                imag[i] = imag[j]
                imag[j] = ti
            }
            var m = FFT_SIZE shr 1
            while (m >= 1 && j >= m) {
                j -= m
                m = m shr 1
            }
            j += m
        }

        var step = 1
        while (step < FFT_SIZE) {
            val jump = step shl 1
            val tableStep = FFT_SIZE / jump
            for (group in 0 until step) {
                val angleIdx = group * tableStep
                val wr = cosTable[angleIdx]
                val wi = -sinTable[angleIdx]
                var pair = group
                while (pair < FFT_SIZE) {
                    val match = pair + step
                    val tr = wr * real[match] - wi * imag[match]
                    val ti = wr * imag[match] + wi * real[match]
                    real[match] = real[pair] - tr
                    imag[match] = imag[pair] - ti
                    real[pair] += tr
                    imag[pair] += ti
                    pair += jump
                }
            }
            step = jump
        }
    }
}
