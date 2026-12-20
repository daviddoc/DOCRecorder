package com.example.ai

import android.content.Context
import com.example.audio.M4aTranscoder
import com.example.data.local.PromptTemplateEntity
import com.example.data.local.SummaryEntity
import com.example.data.local.TranscriptSegmentEntity
import com.example.data.prefs.UserPreferencesRepository
import com.example.data.repository.DocRecorderRepository
import com.example.domain.AudioFormatProfile
import com.example.domain.TranscriptionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

data class AiTaskProgress(
    val isRunning: Boolean = false,
    val recordingId: Long? = null,
    val title: String = "",
    val stage: String = "",
    val percent: Int = 0,
    val elapsedMs: Long = 0L,
    val etaMs: Long? = null,
    val tokensPerSec: Float = 0f,
    val errorMessage: String? = null,
    val completionNotice: String? = null
)

/**
 * Coordinates all local ASR, LLM, and post-transcription M4A compression jobs under a single Mutex.
 * Guarantees ASR and LLM models NEVER occupy RAM simultaneously (prevents ColorOS/Android OOM kills).
 */
class InferenceOrchestrator(
    private val context: Context,
    private val repository: DocRecorderRepository,
    private val prefsRepository: UserPreferencesRepository,
    val transcriptionEngine: TranscriptionEngine,
    val llmEngine: LocalLlmEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val inferenceMutex = Mutex()
    private var activeJob: Job? = null

    private val _progress = MutableStateFlow(AiTaskProgress())
    val progress: StateFlow<AiTaskProgress> = _progress.asStateFlow()

    fun clearNotices() {
        _progress.value = _progress.value.copy(errorMessage = null, completionNotice = null)
    }

    fun cancelActiveTask() {
        activeJob?.cancel()
        transcriptionEngine.release()
        llmEngine.release()
        _progress.value = AiTaskProgress(completionNotice = "Proceso cancelado por el usuario.")
    }

    fun enqueueTranscription(recordingId: Long) {
        if (_progress.value.isRunning) return
        AiProcessingService.start(context)

        activeJob = scope.launch {
            inferenceMutex.withLock {
                // Strictly release any LLM handle before loading ASR
                llmEngine.release()

                val startMs = System.currentTimeMillis()
                val recording = repository.getRecording(recordingId) ?: return@withLock
                val activeAsr = repository.getActiveAsrModel()
                if (activeAsr == null) {
                    _progress.value = AiTaskProgress(
                        recordingId = recordingId,
                        errorMessage = "No hay ningún modelo ASR activo. Importa o descarga Parakeet/Whisper en Ajustes → Modelos."
                    )
                    AiProcessingService.stop(context)
                    return@withLock
                }

                val prefs = prefsRepository.preferencesFlow.first()
                repository.updateTranscriptionStatus(recordingId, TranscriptionStatus.PROCESSING.name, activeAsr.displayName)
                emitProgress(recordingId, "Transcribiendo", "Inicializando ${activeAsr.displayName}…", 2, startMs, 0f)

                try {
                    val segments = transcriptionEngine.transcribe(
                        audioFile = File(recording.filePath),
                        model = activeAsr,
                        threads = prefs.llmThreads
                    ) { stage, percent ->
                        emitProgress(recordingId, "Transcribiendo", stage, percent, startMs, 0f)
                    }

                    val entities = segments.mapIndexed { index, seg ->
                        TranscriptSegmentEntity(
                            recordingId = recordingId,
                            startMs = seg.startMs,
                            endMs = seg.endMs,
                            text = seg.text,
                            orderIndex = index
                        )
                    }
                    repository.replaceTranscript(recordingId, entities)
                    repository.updateTranscriptionStatus(recordingId, TranscriptionStatus.COMPLETED.name, activeAsr.displayName)

                    // Optional post-transcription WAV -> M4A compression
                    var notice = "Transcripción finalizada (${entities.size} segmentos)."
                    if (prefs.compressAfterTranscribe && recording.filePath.endsWith(".wav", ignoreCase = true)) {
                        emitProgress(recordingId, "Optimizando audio", "Comprimiendo WAV a M4A (AAC)…", 92, startMs, 0f)
                        val compressed = compressRecordingToM4aInternal(recordingId)
                        if (compressed) {
                            notice = "Transcripción lista y audio comprimido a M4A."
                        }
                    }

                    _progress.value = AiTaskProgress(
                        isRunning = false,
                        recordingId = recordingId,
                        completionNotice = notice
                    )
                } catch (_: CancellationException) {
                    repository.updateTranscriptionStatus(recordingId, TranscriptionStatus.NONE.name, null)
                    _progress.value = AiTaskProgress(completionNotice = "Transcripción cancelada.")
                } catch (e: Exception) {
                    repository.updateTranscriptionStatus(recordingId, TranscriptionStatus.FAILED.name, activeAsr.displayName)
                    _progress.value = AiTaskProgress(
                        isRunning = false,
                        recordingId = recordingId,
                        errorMessage = e.message ?: "Error desconocido al transcribir"
                    )
                } finally {
                    transcriptionEngine.release()
                    AiProcessingService.stop(context)
                }
            }
        }
    }

    fun enqueueSummary(recordingId: Long, template: PromptTemplateEntity) {
        if (_progress.value.isRunning) return
        AiProcessingService.start(context)

        activeJob = scope.launch {
            inferenceMutex.withLock {
                // Strictly release any ASR handle before loading LLM GGUF
                transcriptionEngine.release()

                val startMs = System.currentTimeMillis()
                val activeLlm = repository.getActiveLlmModel()
                if (activeLlm == null) {
                    _progress.value = AiTaskProgress(
                        recordingId = recordingId,
                        errorMessage = "No hay ningún modelo LLM (.gguf) activo. Impórtalo o descárgalo en Ajustes → Modelos."
                    )
                    AiProcessingService.stop(context)
                    return@withLock
                }

                val segments = repository.getTranscript(recordingId)
                if (segments.isEmpty()) {
                    _progress.value = AiTaskProgress(
                        recordingId = recordingId,
                        errorMessage = "Transcribe la grabación primero antes de generar un resumen."
                    )
                    AiProcessingService.stop(context)
                    return@withLock
                }

                val transcriptText = segments.joinToString("\n") {
                    "[${DocRecorderRepository.formatTimestampMs(it.startMs)}] ${it.text}"
                }
                val prefs = prefsRepository.preferencesFlow.first()

                emitProgress(recordingId, "Resumiendo (${template.name})", "Cargando ${activeLlm.displayName}…", 5, startMs, 0f)

                try {
                    val result = llmEngine.generateSummary(
                        model = activeLlm,
                        systemInstruction = template.systemInstruction,
                        userPromptTemplate = template.userPromptBody,
                        transcriptText = transcriptText,
                        params = LlmGenerationParams(
                            threads = prefs.llmThreads,
                            contextSize = prefs.llmContextSize,
                            temperature = prefs.llmTemperature
                        )
                    ) { stage, percent, tps ->
                        emitProgress(recordingId, "Resumiendo (${template.name})", stage, percent, startMs, tps)
                    }

                    repository.saveSummary(
                        SummaryEntity(
                            recordingId = recordingId,
                            promptTemplateId = template.id,
                            promptNameSnapshot = template.name,
                            modelNameUsed = activeLlm.displayName,
                            contentMarkdown = result.contentMarkdown,
                            tokensPerSec = result.tokensPerSec
                        )
                    )

                    _progress.value = AiTaskProgress(
                        isRunning = false,
                        recordingId = recordingId,
                        completionNotice = "Resumen «${template.name}» generado correctamente."
                    )
                } catch (_: CancellationException) {
                    _progress.value = AiTaskProgress(completionNotice = "Generación de resumen cancelada.")
                } catch (e: Exception) {
                    _progress.value = AiTaskProgress(
                        isRunning = false,
                        recordingId = recordingId,
                        errorMessage = e.message ?: "Error al generar el resumen local"
                    )
                } finally {
                    llmEngine.release()
                    AiProcessingService.stop(context)
                }
            }
        }
    }

    fun enqueueManualCompression(recordingId: Long) {
        if (_progress.value.isRunning) return
        AiProcessingService.start(context)

        activeJob = scope.launch {
            inferenceMutex.withLock {
                val startMs = System.currentTimeMillis()
                emitProgress(recordingId, "Comprimiendo a M4A", "Codificando AAC-LC 128 kbps…", 10, startMs, 0f)
                val ok = compressRecordingToM4aInternal(recordingId) { p ->
                    emitProgress(recordingId, "Comprimiendo a M4A", "Codificando ${(p * 100).toInt()}%…", (10 + p * 88).toInt(), startMs, 0f)
                }
                _progress.value = AiTaskProgress(
                    isRunning = false,
                    recordingId = recordingId,
                    completionNotice = if (ok) "Audio comprimido a M4A y WAV temporal eliminado." else null,
                    errorMessage = if (!ok) "No se pudo comprimir el archivo a M4A." else null
                )
                AiProcessingService.stop(context)
            }
        }
    }

    private suspend fun compressRecordingToM4aInternal(
        recordingId: Long,
        onProgress: (Float) -> Unit = {}
    ): Boolean {
        val recording = repository.getRecording(recordingId) ?: return false
        val srcFile = File(recording.filePath)
        if (!srcFile.exists() || !srcFile.extension.equals("wav", ignoreCase = true)) return false

        val targetM4a = File(srcFile.parentFile, "${srcFile.nameWithoutExtension}.m4a")
        val result = M4aTranscoder.transcodeWavToM4a(srcFile, targetM4a, onProgress = onProgress)
        if (result.isSuccess && targetM4a.exists() && targetM4a.length() > 128L) {
            repository.updateRecording(
                recording.copy(
                    filePath = targetM4a.absolutePath,
                    fileSizeBytes = targetM4a.length(),
                    audioFormat = AudioFormatProfile.M4A_128K.name,
                    isCompressedAfterTranscribe = true
                )
            )
            runCatching { srcFile.delete() }
            return true
        }
        return false
    }

    private fun emitProgress(
        recordingId: Long,
        title: String,
        stage: String,
        percent: Int,
        startMs: Long,
        tps: Float
    ) {
        val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
        val eta = if (percent in 5..98) {
            ((elapsed.toDouble() / percent) * (100 - percent)).toLong()
        } else {
            null
        }
        _progress.value = AiTaskProgress(
            isRunning = true,
            recordingId = recordingId,
            title = title,
            stage = stage,
            percent = percent.coerceIn(0, 100),
            elapsedMs = elapsed,
            etaMs = eta,
            tokensPerSec = tps
        )
    }
}
