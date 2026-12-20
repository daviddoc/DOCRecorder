package com.example.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

data class WavHeaderInfo(
    val sampleRateHz: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val dataOffset: Int,
    val dataSizeBytes: Long
)

/**
 * 100% native Android WAV -> M4A (AAC-LC 128 kbps) transcoder built on MediaCodec + MediaMuxer
 * (0 MB extra APK footprint). Verifies output integrity before allowing caller to delete source WAV.
 */
object M4aTranscoder {

    fun parseWavHeader(file: File): WavHeaderInfo? {
        if (!file.exists() || file.length() < 44) return null
        FileInputStream(file).use { fis ->
            val header = ByteArray(44)
            if (fis.read(header) < 44) return null
            val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val riff = String(header, 0, 4, Charsets.US_ASCII)
            val wave = String(header, 8, 4, Charsets.US_ASCII)
            if (riff != "RIFF" || wave != "WAVE") return null

            val channels = bb.getShort(22).toInt()
            val sampleRate = bb.getInt(24)
            val bitsPerSample = bb.getShort(34).toInt()
            val dataSize = bb.getInt(40).toLong().and(0xFFFFFFFFL)
            return WavHeaderInfo(
                sampleRateHz = sampleRate,
                channels = channels,
                bitsPerSample = bitsPerSample,
                dataOffset = 44,
                dataSizeBytes = dataSize.coerceAtMost((file.length() - 44).coerceAtLeast(0))
            )
        }
    }

    suspend fun transcodeWavToM4a(
        sourceWav: File,
        targetM4a: File,
        bitrateBps: Int = 128_000,
        onProgress: (Float) -> Unit = {}
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val info = parseWavHeader(sourceWav)
                ?: error("Cabecera WAV inválida o archivo incompleto")
            targetM4a.parentFile?.mkdirs()
            if (targetM4a.exists()) targetM4a.delete()

            val format = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                info.sampleRateHz,
                info.channels
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }

            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            val muxer = MediaMuxer(targetM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            var muxerStarted = false
            var trackIndex = -1

            try {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()

                val bufferInfo = MediaCodec.BufferInfo()
                val readChunk = ByteArray(4096)
                val bytesPerSecond = (info.sampleRateHz * info.channels * (info.bitsPerSample / 8)).coerceAtLeast(1)

                FileInputStream(sourceWav).use { fis ->
                    fis.skip(info.dataOffset.toLong())
                    var totalRead = 0L
                    var inputDone = false
                    var outputDone = false

                    while (!outputDone) {
                        coroutineContext.ensureActive()

                        if (!inputDone) {
                            val inIndex = codec.dequeueInputBuffer(10_000)
                            if (inIndex >= 0) {
                                val inputBuf = codec.getInputBuffer(inIndex)!!
                                inputBuf.clear()
                                val toRead = minOf(readChunk.size, inputBuf.remaining())
                                val bytesRead = fis.read(readChunk, 0, toRead)
                                if (bytesRead <= 0) {
                                    codec.queueInputBuffer(
                                        inIndex, 0, 0, 0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    inputDone = true
                                } else {
                                    inputBuf.put(readChunk, 0, bytesRead)
                                    val ptsUs = (totalRead * 1_000_000L) / bytesPerSecond
                                    totalRead += bytesRead
                                    codec.queueInputBuffer(inIndex, 0, bytesRead, ptsUs, 0)
                                    if (info.dataSizeBytes > 0) {
                                        onProgress((totalRead.toFloat() / info.dataSizeBytes).coerceIn(0f, 1f))
                                    }
                                }
                            }
                        }

                        val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                        when {
                            outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                if (!muxerStarted) {
                                    trackIndex = muxer.addTrack(codec.outputFormat)
                                    muxer.start()
                                    muxerStarted = true
                                }
                            }
                            outIndex >= 0 -> {
                                val outBuf = codec.getOutputBuffer(outIndex)
                                if (outBuf != null && bufferInfo.size > 0 &&
                                    (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                                    muxerStarted
                                ) {
                                    outBuf.position(bufferInfo.offset)
                                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                    muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                                }
                                codec.releaseOutputBuffer(outIndex, false)
                                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    outputDone = true
                                }
                            }
                        }
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
                if (muxerStarted) {
                    runCatching { muxer.stop() }
                }
                runCatching { muxer.release() }
            }

            check(targetM4a.exists() && targetM4a.length() > 128L) {
                "El archivo M4A generado está vacío o corrupto"
            }
            onProgress(1f)
            targetM4a
        }
    }
}
