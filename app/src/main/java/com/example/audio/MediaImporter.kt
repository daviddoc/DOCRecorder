package com.example.audio

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.ai.AudioResampler
import com.example.data.local.RecordingEntity
import com.example.data.repository.DocRecorderRepository
import com.example.domain.AudioFormatProfile
import com.example.domain.TranscriptionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/**
 * Imports external audio files (.mp3, .m4a, .wav, .ogg, .opus, .flac, .aac) and
 * extracts the audio track from video files (.mp4, .mkv, .mov, .webm, .3gp) locally
 * into private app storage so they can be played, transcribed, and summarized offline.
 */
class MediaImporter(
    private val context: Context,
    private val repository: DocRecorderRepository
) {
    private val videoExtensions = setOf("mp4", "mkv", "mov", "webm", "avi", "m4v", "3gp", "ts")
    private val directAudioExtensions = setOf("wav", "m4a", "mp3", "aac", "ogg", "opus", "flac")

    suspend fun importFromUri(
        uri: Uri,
        onStatus: (String) -> Unit
    ): Result<Long> = withContext(Dispatchers.IO) {
        var tempFile: File? = null
        runCatching {
            val mimeType = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.US)
            val originalName = resolveDisplayName(uri)
                ?: "Importado_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())}"
            val cleanTitle = originalName.substringBeforeLast('.').ifBlank { originalName }.trim()
            val rawExt = originalName.substringAfterLast('.', "").lowercase(Locale.US)

            onStatus("Copiando «$cleanTitle»…")
            val tmpDir = File(context.cacheDir, "media_import").apply { mkdirs() }
            val extSuffix = if (rawExt.isNotBlank()) ".$rawExt" else ".tmp"
            val cached = File(tmpDir, "in_${System.currentTimeMillis()}$extSuffix")
            tempFile = cached

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(cached).use { out ->
                    val buf = ByteArray(128 * 1024)
                    var read = input.read(buf)
                    while (read != -1) {
                        coroutineContext.ensureActive()
                        out.write(buf, 0, read)
                        read = input.read(buf)
                    }
                }
            } ?: error("No se pudo leer el archivo seleccionado.")

            if (cached.length() <= 0L) {
                error("El archivo seleccionado está vacío.")
            }

            val hasVideoTrack = mimeType.startsWith("video/") ||
                rawExt in videoExtensions ||
                detectHasVideoTrack(cached)

            val recordingsDir = File(context.getExternalFilesDir(null), "recordings").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

            val finalFile: File
            val formatProfile: AudioFormatProfile
            val sampleRate: Int
            val channels: Int
            val durationMs: Long

            if (hasVideoTrack || rawExt !in directAudioExtensions) {
                // Extract & normalize audio track to 16 kHz Mono WAV ready for instant playback & sherpa-onnx ASR
                onStatus("Extrayendo pista de audio de «$cleanTitle»…")
                val samples16k = AudioResampler.loadAs16kMonoFloat(cached) { p ->
                    val pct = (p * 100f).roundToInt().coerceIn(0, 99)
                    onStatus("Extrayendo audio ($pct%)…")
                }
                if (samples16k.isEmpty()) {
                    error("El archivo no contiene una pista de audio legible.")
                }
                finalFile = File(recordingsDir, "IMP_${stamp}.wav")
                writeFloatPcmToWav(samples16k, AudioResampler.TARGET_SAMPLE_RATE, finalFile)
                formatProfile = AudioFormatProfile.WAV_16K_MONO
                sampleRate = AudioResampler.TARGET_SAMPLE_RATE
                channels = 1
                durationMs = (samples16k.size * 1000L) / AudioResampler.TARGET_SAMPLE_RATE
            } else {
                // Keep direct audio file intact in private recordings folder
                val safeExt = rawExt.ifBlank { "m4a" }
                finalFile = File(recordingsDir, "IMP_${stamp}.$safeExt")
                cached.copyTo(finalFile, overwrite = true)

                val meta = probeAudioMetadata(finalFile)
                sampleRate = meta.sampleRate
                channels = meta.channels
                durationMs = meta.durationMs
                formatProfile = when {
                    safeExt == "wav" && sampleRate <= 16_000 -> AudioFormatProfile.WAV_16K_MONO
                    safeExt == "wav" && channels >= 2 -> AudioFormatProfile.WAV_48K_STEREO
                    safeExt == "wav" -> AudioFormatProfile.WAV_48K_MONO
                    else -> AudioFormatProfile.M4A_128K
                }
            }

            val entity = RecordingEntity(
                title = cleanTitle,
                createdAt = System.currentTimeMillis(),
                durationMs = durationMs.coerceAtLeast(1000L),
                filePath = finalFile.absolutePath,
                fileSizeBytes = finalFile.length(),
                audioFormat = formatProfile.name,
                audioSource = if (hasVideoTrack) "IMPORTED_VIDEO" else "IMPORTED_AUDIO",
                inputDeviceName = if (hasVideoTrack) "Vídeo importado" else "Audio importado",
                sampleRate = sampleRate,
                channels = channels,
                transcriptionStatus = TranscriptionStatus.NONE.name
            )
            repository.insertRecording(entity)
        }.also {
            runCatching { tempFile?.delete() }
        }
    }

    private fun detectHasVideoTrack(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            var foundVideo = false
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    foundVideo = true
                    break
                }
            }
            foundVideo
        } catch (_: Exception) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    private suspend fun writeFloatPcmToWav(
        samples: FloatArray,
        sampleRate: Int,
        outFile: File
    ) {
        val writer = WavFileWriter(outFile, sampleRate, channels = 1)
        val block = ShortArray(8192)
        try {
            var idx = 0
            while (idx < samples.size) {
                coroutineContext.ensureActive()
                val count = (samples.size - idx).coerceAtMost(block.size)
                for (i in 0 until count) {
                    val v = (samples[idx + i].coerceIn(-1f, 1f) * 32767f).roundToInt()
                    block[i] = v.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                writer.writePcm16(block, count)
                idx += count
            }
            writer.finalizeFile()
        } catch (t: Throwable) {
            runCatching { writer.finalizeFile() }
            runCatching { outFile.delete() }
            throw t
        }
    }

    private data class AudioMeta(val durationMs: Long, val sampleRate: Int, val channels: Int)

    private fun probeAudioMetadata(file: File): AudioMeta {
        val wav = M4aTranscoder.parseWavHeader(file)
        if (wav != null) {
            val dataBytes = (file.length() - wav.dataOffset).coerceAtLeast(0L)
            val bytesPerSec = (wav.sampleRateHz * wav.channels * 2).coerceAtLeast(1)
            val durMs = (dataBytes * 1000L) / bytesPerSec
            return AudioMeta(durMs, wav.sampleRateHz, wav.channels)
        }

        var durationMs = 0L
        var sampleRate = 44_100
        var channels = 1

        val retriever = MediaMetadataRetriever()
        runCatching {
            retriever.setDataSource(file.absolutePath)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        }
        runCatching { retriever.release() }

        val extractor = MediaExtractor()
        runCatching {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    if (durationMs <= 0L && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        durationMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1000L
                    }
                    break
                }
            }
        }
        runCatching { extractor.release() }

        return AudioMeta(durationMs, sampleRate, channels)
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }
}
