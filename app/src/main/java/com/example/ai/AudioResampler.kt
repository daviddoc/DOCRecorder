package com.example.ai

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.example.audio.M4aTranscoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.sqrt

data class SpeechWindow(
    val startMs: Long,
    val endMs: Long,
    val samples16k: FloatArray
)

/**
 * Decodes WAV or M4A audio files and resamples to 16 kHz Mono Float32 PCM only when needed.
 * Also splits long audio into bounded energy-aware speech windows for accurate timestamps.
 */
object AudioResampler {
    const val TARGET_SAMPLE_RATE = 16_000

    suspend fun loadAs16kMonoFloat(
        file: File,
        onProgress: (Float) -> Unit = {}
    ): FloatArray = withContext(Dispatchers.IO) {
        val wavInfo = M4aTranscoder.parseWavHeader(file)
        if (wavInfo != null) {
            readWavAs16kMono(file, wavInfo.sampleRateHz, wavInfo.channels, wavInfo.dataOffset, onProgress)
        } else {
            decodeCompressedAs16kMono(file, onProgress)
        }
    }

    private suspend fun readWavAs16kMono(
        file: File,
        sampleRate: Int,
        channels: Int,
        dataOffset: Int,
        onProgress: (Float) -> Unit
    ): FloatArray {
        val rawBytes = FileInputStream(file).use { fis ->
            fis.skip(dataOffset.toLong())
            fis.readBytes()
        }
        coroutineContext.ensureActive()

        val totalShorts = rawBytes.size / 2
        val totalFrames = totalShorts / channels.coerceAtLeast(1)
        val mono = FloatArray(totalFrames)
        val bb = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)

        for (frame in 0 until totalFrames) {
            var acc = 0f
            for (ch in 0 until channels) {
                val sample = bb.short.toFloat() / 32768f
                acc += sample
            }
            mono[frame] = acc / channels.coerceAtLeast(1)
            if (frame % 32768 == 0) {
                coroutineContext.ensureActive()
                onProgress((frame.toFloat() / totalFrames.coerceAtLeast(1)) * 0.7f)
            }
        }

        if (sampleRate == TARGET_SAMPLE_RATE) {
            onProgress(1f)
            return mono
        }

        return resampleLinear(mono, sampleRate, TARGET_SAMPLE_RATE).also { onProgress(1f) }
    }

    private suspend fun decodeCompressedAs16kMono(
        file: File,
        onProgress: (Float) -> Unit
    ): FloatArray {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.absolutePath)
        var trackIndex = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) {
                trackIndex = i
                format = f
                break
            }
        }
        val audioFormat = format ?: error("No se encontró pista de audio en ${file.name}")
        extractor.selectTrack(trackIndex)

        val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
        val srcRate = audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val srcChannels = audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val durationUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
            audioFormat.getLong(MediaFormat.KEY_DURATION)
        } else {
            0L
        }

        val codec = MediaCodec.createDecoderByType(mime)
        val pcmOut = ByteArrayOutputStream()
        try {
            codec.configure(audioFormat, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                coroutineContext.ensureActive()
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val pts = extractor.sampleTime
                            codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                            if (durationUs > 0L) {
                                onProgress((pts.toFloat() / durationUs).coerceIn(0f, 0.8f))
                            }
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        val chunk = ByteArray(info.size)
                        outBuf.position(info.offset)
                        outBuf.get(chunk)
                        pcmOut.write(chunk)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { extractor.release() }
        }

        val rawBytes = pcmOut.toByteArray()
        val totalFrames = (rawBytes.size / 2) / srcChannels.coerceAtLeast(1)
        val mono = FloatArray(totalFrames)
        val bb = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (frame in 0 until totalFrames) {
            var acc = 0f
            for (ch in 0 until srcChannels) {
                acc += bb.short.toFloat() / 32768f
            }
            mono[frame] = acc / srcChannels.coerceAtLeast(1)
        }
        return if (srcRate == TARGET_SAMPLE_RATE) {
            onProgress(1f)
            mono
        } else {
            resampleLinear(mono, srcRate, TARGET_SAMPLE_RATE).also { onProgress(1f) }
        }
    }

    fun resampleLinear(input: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (input.isEmpty() || srcRate == dstRate) return input
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val outLen = (input.size / ratio).toInt().coerceAtLeast(1)
        val output = FloatArray(outLen)
        val maxIdx = input.lastIndex
        for (i in 0 until outLen) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceAtMost(maxIdx)
            val idx1 = (idx0 + 1).coerceAtMost(maxIdx)
            val frac = (srcPos - idx0).toFloat()
            output[i] = input[idx0] * (1f - frac) + input[idx1] * frac
        }
        return output
    }

    /**
     * Splits 16 kHz Mono PCM into speech-friendly 15..25 second windows aligned on low-energy
     * pauses to produce natural timestamps and bounded memory usage.
     */
    fun segmentIntoWindows(
        samples: FloatArray,
        maxWindowSec: Int = 22,
        minWindowSec: Int = 8
    ): List<SpeechWindow> {
        if (samples.isEmpty()) return emptyList()
        val maxSamples = maxWindowSec * TARGET_SAMPLE_RATE
        val minSamples = minWindowSec * TARGET_SAMPLE_RATE
        val result = mutableListOf<SpeechWindow>()
        var cursor = 0

        while (cursor < samples.size) {
            val remaining = samples.size - cursor
            if (remaining <= maxSamples) {
                val slice = samples.copyOfRange(cursor, samples.size)
                result += SpeechWindow(
                    startMs = (cursor * 1000L) / TARGET_SAMPLE_RATE,
                    endMs = (samples.size * 1000L) / TARGET_SAMPLE_RATE,
                    samples16k = slice
                )
                break
            }

            // Search for lowest RMS energy split point between minSamples and maxSamples
            val searchStart = cursor + minSamples
            val searchEnd = (cursor + maxSamples).coerceAtMost(samples.size)
            val step = TARGET_SAMPLE_RATE / 4 // 250 ms energy window
            var bestPos = searchEnd
            var lowestEnergy = Float.MAX_VALUE

            var pos = searchStart
            while (pos + step <= searchEnd) {
                var sumSq = 0f
                for (i in pos until pos + step) {
                    val v = samples[i]
                    sumSq += v * v
                }
                val rms = sqrt(sumSq / step)
                if (rms < lowestEnergy) {
                    lowestEnergy = rms
                    bestPos = pos + step / 2
                }
                pos += step
            }

            // Normalize quiet speech slightly for Parakeet sensitivity
            val slice = normalizeIfQuiet(samples.copyOfRange(cursor, bestPos))
            result += SpeechWindow(
                startMs = (cursor * 1000L) / TARGET_SAMPLE_RATE,
                endMs = (bestPos * 1000L) / TARGET_SAMPLE_RATE,
                samples16k = slice
            )
            cursor = bestPos
        }

        return result
    }

    private fun normalizeIfQuiet(samples: FloatArray): FloatArray {
        var peak = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
        }
        if (peak in 0.005f..0.35f) {
            val gain = (0.75f / peak).coerceAtMost(8f)
            for (i in samples.indices) {
                samples[i] = (samples[i] * gain).coerceIn(-1f, 1f)
            }
        }
        return samples
    }
}
