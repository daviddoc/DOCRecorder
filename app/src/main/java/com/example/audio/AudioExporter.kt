package com.example.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.coroutineContext

/**
 * Exports any local recording to a standard uncompressed 16-bit PCM RIFF/WAV file at the user's
 * chosen destination URI.
 * - If the source file is already WAV, copies it byte-for-byte with zero quality loss.
 * - If the source file is compressed (M4A/AAC, MP3, OGG, OPUS, FLAC, etc.), decodes it via
 *   MediaExtractor + MediaCodec preserving native sample rate and channel count without loading
 *   the full recording into RAM.
 */
object AudioExporter {

    suspend fun exportToWav(
        context: Context,
        sourceFile: File,
        destUri: Uri
    ): Result<Unit> = withContext(Dispatchers.IO) {
        var tempWav: File? = null
        runCatching {
            if (!sourceFile.exists() || sourceFile.length() <= 0L) {
                error("El archivo de audio original no existe.")
            }

            val wavToCopy: File = if (M4aTranscoder.parseWavHeader(sourceFile) != null) {
                sourceFile
            } else {
                val cacheDir = File(context.cacheDir, "wav_export").apply { mkdirs() }
                val outTmp = File(cacheDir, "export_${System.currentTimeMillis()}.wav")
                tempWav = outTmp
                decodeCompressedToWav(sourceFile, outTmp)
                outTmp
            }

            context.contentResolver.openOutputStream(destUri)?.use { output ->
                FileInputStream(wavToCopy).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var read = input.read(buffer)
                    while (read != -1) {
                        coroutineContext.ensureActive()
                        output.write(buffer, 0, read)
                        read = input.read(buffer)
                    }
                    output.flush()
                }
            } ?: error("No se pudo abrir el destino para guardar el archivo WAV.")
        }.also {
            runCatching { tempWav?.delete() }
        }
    }

    private suspend fun decodeCompressedToWav(sourceFile: File, outWav: File) {
        val extractor = MediaExtractor()
        extractor.setDataSource(sourceFile.absolutePath)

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
        val audioFormat = format ?: run {
            runCatching { extractor.release() }
            error("No se encontró ninguna pista de audio en el archivo.")
        }
        extractor.selectTrack(trackIndex)

        val mime = audioFormat.getString(MediaFormat.KEY_MIME)!!
        var sampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        } else 44_100
        var channels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        } else 1

        val codec = MediaCodec.createDecoderByType(mime)
        var writer: WavFileWriter? = null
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
                            codec.queueInputBuffer(
                                inIdx,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            val activeWriter = writer ?: WavFileWriter(outWav, sampleRate, channels).also {
                                writer = it
                            }
                            val chunk = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.get(chunk)
                            activeWriter.writeRawPcmBytes(chunk, 0, chunk.size)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            val finalWriter = writer ?: error("El archivo no produjo muestras de audio al decodificar.")
            finalWriter.finalizeFile()
        } catch (t: Throwable) {
            runCatching { writer?.finalizeFile() }
            runCatching { outWav.delete() }
            throw t
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { extractor.release() }
        }
    }
}
