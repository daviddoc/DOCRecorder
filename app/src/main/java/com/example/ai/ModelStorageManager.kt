package com.example.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.LocalModelEntity
import com.example.data.repository.DocRecorderRepository
import com.example.domain.ModelType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class ModelDownloadFile(
    val fileName: String,
    val url: String
)

data class CuratedModelPreset(
    val id: String,
    val displayName: String,
    val type: ModelType,
    val estimatedSizeLabel: String,
    val description: String,
    val files: List<ModelDownloadFile>
)

/**
 * Manages importing large ASR/GGUF models via SAF (copying into private app storage for fast mmap())
 * and direct multi-file streaming downloads from HuggingFace so sherpa-onnx folders (encoder/decoder/joiner/tokens)
 * are ready immediately without tar.bz2 extraction overhead.
 */
class ModelStorageManager(
    private val context: Context,
    private val repository: DocRecorderRepository
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val curatedCatalog: List<CuratedModelPreset> = listOf(
        CuratedModelPreset(
            id = "parakeet-tdt-0.6b-v3-int8",
            displayName = "Parakeet TDT 0.6B v3 (int8)",
            type = ModelType.ASR_SHERPA_PARAKEET,
            estimatedSizeLabel = "~640 MB",
            description = "NVIDIA Parakeet TDT (25 idiomas incl. español): altísima precisión y velocidad (sherpa-onnx).",
            files = listOf(
                ModelDownloadFile("encoder.int8.onnx", "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/main/encoder.int8.onnx"),
                ModelDownloadFile("decoder.int8.onnx", "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/main/decoder.int8.onnx"),
                ModelDownloadFile("joiner.int8.onnx", "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/main/joiner.int8.onnx"),
                ModelDownloadFile("tokens.txt", "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8/resolve/main/tokens.txt")
            )
        ),
        CuratedModelPreset(
            id = "whisper-small-int8",
            displayName = "Whisper Small ONNX (int8)",
            type = ModelType.ASR_SHERPA_WHISPER,
            estimatedSizeLabel = "~250 MB",
            description = "Gran equilibrio entre tamaño y precisión en español (sherpa-onnx).",
            files = listOf(
                ModelDownloadFile("small-encoder.int8.onnx", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small/resolve/main/small-encoder.int8.onnx"),
                ModelDownloadFile("small-decoder.int8.onnx", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small/resolve/main/small-decoder.int8.onnx"),
                ModelDownloadFile("small-tokens.txt", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small/resolve/main/small-tokens.txt")
            )
        ),
        CuratedModelPreset(
            id = "sense-voice-small-int8",
            displayName = "SenseVoice Small (int8)",
            type = ModelType.ASR_SHERPA_SENSEVOICE,
            estimatedSizeLabel = "~160 MB",
            description = "Transcripción ultrarrápida y ligera con puntuación automática.",
            files = listOf(
                ModelDownloadFile("model.int8.onnx", "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/model.int8.onnx"),
                ModelDownloadFile("tokens.txt", "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/tokens.txt")
            )
        ),
        CuratedModelPreset(
            id = "gemma-3-1b-it-q4km",
            displayName = "Gemma 3 1B Instruct (GGUF Q4_K_M)",
            type = ModelType.LLM_GGUF,
            estimatedSizeLabel = "~800 MB",
            description = "Ultraligero y muy rápido en Snapdragon para resúmenes estructurados.",
            files = listOf(
                ModelDownloadFile("gemma-3-1b-it-Q4_K_M.gguf", "https://huggingface.co/bartowski/google_gemma-3-1b-it-GGUF/resolve/main/google_gemma-3-1b-it-Q4_K_M.gguf")
            )
        ),
        CuratedModelPreset(
            id = "qwen-2.5-3b-it-q4km",
            displayName = "Qwen 2.5 3B Instruct (GGUF Q4_K_M)",
            type = ModelType.LLM_GGUF,
            estimatedSizeLabel = "~2.0 GB",
            description = "Excelente redacción en español y seguimiento estricto de plantillas.",
            files = listOf(
                ModelDownloadFile("qwen2.5-3b-instruct-q4_k_m.gguf", "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf")
            )
        )
    )

    private fun modelsBaseDir(): File =
        File(context.getExternalFilesDir(null), "models").apply { mkdirs() }

    suspend fun importModelFromUri(
        uri: Uri,
        type: ModelType,
        onProgress: (Int) -> Unit
    ): Result<LocalModelEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val displayFileName = resolveFileName(uri) ?: "modelo_${System.currentTimeMillis()}"
            val subDir = if (type.isAsr) "asr" else "llm"
            val destDir = File(modelsBaseDir(), subDir).apply { mkdirs() }
            val destFile = File(destDir, displayFileName)

            val totalSize = resolveFileSize(uri)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(128 * 1024)
                    var copied = 0L
                    var read = input.read(buffer)
                    while (read != -1) {
                        coroutineContext.ensureActive()
                        output.write(buffer, 0, read)
                        copied += read
                        if (totalSize > 0L) {
                            onProgress(((copied * 100L) / totalSize).toInt().coerceIn(0, 100))
                        }
                        read = input.read(buffer)
                    }
                }
            } ?: error("No se pudo abrir el archivo seleccionado")

            val ggufInfo = if (type == ModelType.LLM_GGUF) {
                val parsed = GgufHeaderParser.inspect(destFile)
                if (!parsed.isValid) {
                    destFile.delete()
                    error("Archivo rechazado: ${parsed.summaryLabel}")
                }
                parsed.summaryLabel
            } else {
                "Importado en almacenamiento privado (mmap listo)"
            }

            val entity = LocalModelEntity(
                displayName = displayFileName.removeSuffix(".gguf").removeSuffix(".onnx"),
                type = type.name,
                localPath = destFile.absolutePath,
                sizeBytes = destFile.length(),
                ggufInfo = ggufInfo,
                isActive = true
            )
            val id = repository.registerModel(entity, makeActive = true)
            onProgress(100)
            entity.copy(id = id)
        }
    }

    suspend fun downloadCuratedPreset(
        preset: CuratedModelPreset,
        strictOfflineMode: Boolean,
        onProgress: (stageLabel: String, percent: Int) -> Unit
    ): Result<LocalModelEntity> = withContext(Dispatchers.IO) {
        runCatching {
            if (strictOfflineMode) {
                error("Modo estrictamente offline activado. Desactívalo en Ajustes para descargar modelos o impórtalos localmente.")
            }

            val subDir = if (preset.type.isAsr) "asr/${preset.id}" else "llm"
            val destDir = File(modelsBaseDir(), subDir).apply { mkdirs() }
            var totalBytes = 0L
            val fileCount = preset.files.size.coerceAtLeast(1)
            var finalSingleFile: File? = null

            preset.files.forEachIndexed { idx, fileSpec ->
                coroutineContext.ensureActive()
                val destFile = File(destDir, fileSpec.fileName)
                val partFile = File(destDir, "${fileSpec.fileName}.part")

                val request = Request.Builder().url(fileSpec.url).build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("Error HTTP ${response.code} al descargar ${fileSpec.fileName}")
                    }
                    val body = response.body ?: error("Respuesta vacía para ${fileSpec.fileName}")
                    val fileTotal = body.contentLength()
                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buf = ByteArray(128 * 1024)
                            var downloaded = 0L
                            var read = input.read(buf)
                            while (read != -1) {
                                coroutineContext.ensureActive()
                                output.write(buf, 0, read)
                                downloaded += read
                                val fileFrac = if (fileTotal > 0L) downloaded.toFloat() / fileTotal else 0.5f
                                val overallPct = (((idx + fileFrac) / fileCount) * 100f).toInt().coerceIn(0, 99)
                                val label = if (fileCount > 1) {
                                    "Descargando ${preset.displayName} (${idx + 1}/$fileCount)…"
                                } else {
                                    "Descargando ${preset.displayName}…"
                                }
                                onProgress(label, overallPct)
                                read = input.read(buf)
                            }
                        }
                    }
                }

                if (destFile.exists()) destFile.delete()
                check(partFile.renameTo(destFile)) { "No se pudo guardar ${fileSpec.fileName}" }
                totalBytes += destFile.length()
                finalSingleFile = destFile
            }

            val registeredPath = if (preset.type.isAsr) {
                destDir.absolutePath
            } else {
                finalSingleFile!!.absolutePath
            }

            val infoLabel = if (preset.type == ModelType.LLM_GGUF) {
                GgufHeaderParser.inspect(File(registeredPath)).summaryLabel
            } else {
                "${preset.files.size} archivos ONNX listos en almacenamiento privado"
            }

            val entity = LocalModelEntity(
                displayName = preset.displayName,
                type = preset.type.name,
                localPath = registeredPath,
                sizeBytes = totalBytes,
                sourceUrl = preset.files.first().url,
                ggufInfo = infoLabel,
                isActive = true
            )
            val id = repository.registerModel(entity, makeActive = true)
            onProgress("Descarga completada", 100)
            entity.copy(id = id)
        }
    }

    suspend fun downloadModelFromUrl(
        displayName: String,
        url: String,
        fileName: String,
        type: ModelType,
        strictOfflineMode: Boolean,
        onProgress: (Int) -> Unit
    ): Result<LocalModelEntity> = downloadCuratedPreset(
        preset = CuratedModelPreset(
            id = displayName.lowercase().replace(Regex("[^a-z0-9]+"), "-").ifBlank { "custom" },
            displayName = displayName,
            type = type,
            estimatedSizeLabel = "",
            description = "",
            files = listOf(ModelDownloadFile(fileName, url))
        ),
        strictOfflineMode = strictOfflineMode,
        onProgress = { _, pct -> onProgress(pct) }
    )

    private fun resolveFileName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }

    private fun resolveFileSize(uri: Uri): Long {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0) else -1L
            } ?: -1L
    }
}
