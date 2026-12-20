package com.example.data.repository

import com.example.data.local.DocRecorderDatabase
import com.example.data.local.LocalModelEntity
import com.example.data.local.PromptTemplateEntity
import com.example.data.local.RecordingEntity
import com.example.data.local.RecordingListItem
import com.example.data.local.SummaryEntity
import com.example.data.local.TranscriptSegmentEntity
import com.example.domain.ModelType
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DocRecorderRepository(private val db: DocRecorderDatabase) {
    private val recordingDao = db.recordingDao()
    private val transcriptDao = db.transcriptDao()
    private val summaryDao = db.summaryDao()
    private val promptDao = db.promptTemplateDao()
    private val modelDao = db.localModelDao()

    suspend fun ensureDefaultPromptsSeeded() {
        if (promptDao.count() == 0) {
            promptDao.insertAll(DocRecorderDatabase.defaultPromptTemplates)
        }
        modelDao.repairMisclassifiedGgufModels()
    }

    fun observeRecordings(query: String): Flow<List<RecordingListItem>> =
        recordingDao.observeRecordings(query)

    fun observeRecording(id: Long): Flow<RecordingEntity?> = recordingDao.observeById(id)

    suspend fun getRecording(id: Long): RecordingEntity? = recordingDao.getById(id)

    suspend fun insertRecording(recording: RecordingEntity): Long = recordingDao.insert(recording)

    suspend fun updateRecording(recording: RecordingEntity) = recordingDao.update(recording)

    suspend fun renameRecording(id: Long, newTitle: String) =
        recordingDao.updateTitle(id, newTitle.trim())

    suspend fun updateTranscriptionStatus(id: Long, status: String, modelUsed: String?) =
        recordingDao.updateTranscriptionStatus(id, status, modelUsed)

    suspend fun deleteRecording(id: Long) {
        val existing = recordingDao.getById(id)
        if (existing != null) {
            runCatching { File(existing.filePath).delete() }
        }
        recordingDao.deleteById(id)
    }

    fun observeTranscript(recordingId: Long): Flow<List<TranscriptSegmentEntity>> =
        transcriptDao.observeSegments(recordingId)

    suspend fun getTranscript(recordingId: Long): List<TranscriptSegmentEntity> =
        transcriptDao.getSegments(recordingId)

    suspend fun replaceTranscript(recordingId: Long, segments: List<TranscriptSegmentEntity>) {
        transcriptDao.deleteForRecording(recordingId)
        transcriptDao.insertAll(segments)
    }

    suspend fun updateTranscriptSegment(segment: TranscriptSegmentEntity) =
        transcriptDao.updateSegment(segment)

    fun observeSummaries(recordingId: Long): Flow<List<SummaryEntity>> =
        summaryDao.observeSummaries(recordingId)

    suspend fun getSummaries(recordingId: Long): List<SummaryEntity> =
        summaryDao.getSummaries(recordingId)

    suspend fun saveSummary(summary: SummaryEntity): Long = summaryDao.insert(summary)

    suspend fun deleteSummary(id: Long) = summaryDao.deleteById(id)

    fun observePromptTemplates(): Flow<List<PromptTemplateEntity>> = promptDao.observeAll()

    suspend fun savePromptTemplate(template: PromptTemplateEntity): Long =
        promptDao.insert(template.copy(updatedAt = System.currentTimeMillis()))

    suspend fun updatePromptTemplate(template: PromptTemplateEntity) =
        promptDao.update(template.copy(updatedAt = System.currentTimeMillis()))

    suspend fun duplicatePromptTemplate(template: PromptTemplateEntity): Long =
        promptDao.insert(
            template.copy(
                id = 0L,
                name = "${template.name} (copia)",
                isBuiltIn = false,
                updatedAt = System.currentTimeMillis()
            )
        )

    suspend fun deletePromptTemplate(template: PromptTemplateEntity) = promptDao.delete(template)

    fun observeAllModels(): Flow<List<LocalModelEntity>> = modelDao.observeAll()

    fun observeAsrModels(): Flow<List<LocalModelEntity>> = modelDao.observeAsrModels()

    fun observeLlmModels(): Flow<List<LocalModelEntity>> = modelDao.observeLlmModels()

    suspend fun getActiveAsrModel(): LocalModelEntity? = modelDao.getActiveAsrModel()

    suspend fun getActiveLlmModel(): LocalModelEntity? = modelDao.getActiveLlmModel()

    suspend fun registerModel(model: LocalModelEntity, makeActive: Boolean = true): Long {
        val type = ModelType.fromNameOrDefault(model.type)
        if (makeActive) {
            if (type.isAsr) modelDao.clearActiveAsr() else modelDao.clearActiveLlm()
        }
        return modelDao.insert(model.copy(isActive = makeActive))
    }

    suspend fun activateModel(model: LocalModelEntity) {
        val type = ModelType.fromNameOrDefault(model.type)
        if (type.isAsr) modelDao.clearActiveAsr() else modelDao.clearActiveLlm()
        modelDao.setActiveById(model.id)
    }

    suspend fun deleteModel(id: Long) {
        val model = modelDao.getById(id)
        if (model != null) {
            runCatching {
                val target = File(model.localPath)
                if (target.isDirectory) target.deleteRecursively() else target.delete()
            }
        }
        modelDao.deleteById(id)
    }

    fun buildMarkdownExport(
        recording: RecordingEntity,
        segments: List<TranscriptSegmentEntity>,
        summaries: List<SummaryEntity>
    ): String {
        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            .format(Date(recording.createdAt))
        val durationStr = formatDurationMs(recording.durationMs)
        val sizeStr = formatFileSize(recording.fileSizeBytes)

        return buildString {
            appendLine("# ${recording.title}")
            appendLine()
            appendLine("## Metadatos")
            appendLine("- **Aplicación:** DOCRecorder")
            appendLine("- **Fecha:** $dateStr")
            appendLine("- **Duración:** $durationStr")
            appendLine("- **Formato de audio:** ${recording.audioFormat} (${recording.sampleRate} Hz · ${recording.channels} ch · $sizeStr)")
            appendLine("- **Fuente AudioSource:** `${recording.audioSource}`")
            appendLine("- **Micrófono:** ${recording.inputDeviceName}")
            if (!recording.transcriptionModelUsed.isNullOrBlank()) {
                appendLine("- **Modelo ASR:** ${recording.transcriptionModelUsed}")
            }
            appendLine()

            if (summaries.isNotEmpty()) {
                appendLine("## Resúmenes")
                appendLine()
                summaries.forEach { summary ->
                    val sDate = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                        .format(Date(summary.createdAt))
                    appendLine("### ${summary.promptNameSnapshot}")
                    appendLine("_Modelo: ${summary.modelNameUsed} · ${sDate}_")
                    appendLine()
                    appendLine(summary.contentMarkdown.trim())
                    appendLine()
                }
            }

            appendLine("## Transcripción")
            appendLine()
            if (segments.isEmpty()) {
                appendLine("_Sin transcripción registrada._")
            } else {
                segments.forEach { seg ->
                    appendLine("**[${formatTimestampMs(seg.startMs)}]** ${seg.text.trim()}")
                    appendLine()
                }
            }
        }
    }

    companion object {
        fun formatDurationMs(durationMs: Long): String {
            val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0) {
                String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }

        fun formatTimestampMs(ms: Long): String {
            val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
            val minutes = totalSeconds / 60L
            val seconds = totalSeconds % 60L
            return String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }

        fun formatFileSize(bytes: Long): String {
            if (bytes <= 0L) return "0 B"
            val kb = bytes / 1024.0
            val mb = kb / 1024.0
            val gb = mb / 1024.0
            return when {
                gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
                mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
                kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
                else -> "$bytes B"
            }
        }
    }
}
