package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "recordings")
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val durationMs: Long,
    val filePath: String,
    val fileSizeBytes: Long,
    val audioFormat: String,
    val audioSource: String,
    val inputDeviceName: String,
    val sampleRate: Int,
    val channels: Int,
    val isCompressedAfterTranscribe: Boolean = false,
    val transcriptionStatus: String = "NONE",
    val transcriptionModelUsed: String? = null
)

@Entity(
    tableName = "transcript_segments",
    foreignKeys = [
        ForeignKey(
            entity = RecordingEntity::class,
            parentColumns = ["id"],
            childColumns = ["recordingId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("recordingId")]
)
data class TranscriptSegmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val recordingId: Long,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val orderIndex: Int
)

@Entity(
    tableName = "summaries",
    foreignKeys = [
        ForeignKey(
            entity = RecordingEntity::class,
            parentColumns = ["id"],
            childColumns = ["recordingId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("recordingId")]
)
data class SummaryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val recordingId: Long,
    val promptTemplateId: Long?,
    val promptNameSnapshot: String,
    val modelNameUsed: String,
    val contentMarkdown: String,
    val createdAt: Long = System.currentTimeMillis(),
    val tokensPerSec: Float = 0f
)

@Entity(tableName = "prompt_templates")
data class PromptTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String,
    val systemInstruction: String,
    val userPromptBody: String,
    val isBuiltIn: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "local_models")
data class LocalModelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val displayName: String,
    val type: String,
    val localPath: String,
    val sizeBytes: Long,
    val sourceUrl: String? = null,
    val ggufInfo: String? = null,
    val isActive: Boolean = false,
    val installedAt: Long = System.currentTimeMillis()
)
