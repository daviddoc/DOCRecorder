package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class RecordingListItem(
    val id: Long,
    val title: String,
    val createdAt: Long,
    val durationMs: Long,
    val filePath: String,
    val fileSizeBytes: Long,
    val audioFormat: String,
    val audioSource: String,
    val inputDeviceName: String,
    val sampleRate: Int,
    val channels: Int,
    val isCompressedAfterTranscribe: Boolean,
    val transcriptionStatus: String,
    val transcriptionModelUsed: String?,
    val transcriptPreview: String?,
    val summaryCount: Int
)

@Dao
interface RecordingDao {
    @Query(
        """
        SELECT r.*,
            (SELECT GROUP_CONCAT(ts.text, ' ') FROM (
                SELECT text FROM transcript_segments WHERE recordingId = r.id ORDER BY orderIndex ASC LIMIT 3
            ) ts) AS transcriptPreview,
            (SELECT COUNT(*) FROM summaries WHERE recordingId = r.id) AS summaryCount
        FROM recordings r
        WHERE (:query = '' OR
            r.title LIKE '%' || :query || '%' OR
            EXISTS (SELECT 1 FROM transcript_segments ts WHERE ts.recordingId = r.id AND ts.text LIKE '%' || :query || '%') OR
            EXISTS (SELECT 1 FROM summaries s WHERE s.recordingId = r.id AND (s.contentMarkdown LIKE '%' || :query || '%' OR s.promptNameSnapshot LIKE '%' || :query || '%')))
        ORDER BY r.createdAt DESC
        """
    )
    fun observeRecordings(query: String = ""): Flow<List<RecordingListItem>>

    @Query("SELECT * FROM recordings WHERE id = :id")
    fun observeById(id: Long): Flow<RecordingEntity?>

    @Query("SELECT * FROM recordings WHERE id = :id")
    suspend fun getById(id: Long): RecordingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(recording: RecordingEntity): Long

    @Update
    suspend fun update(recording: RecordingEntity)

    @Query("UPDATE recordings SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: Long, title: String)

    @Query("UPDATE recordings SET transcriptionStatus = :status, transcriptionModelUsed = :modelUsed WHERE id = :id")
    suspend fun updateTranscriptionStatus(id: Long, status: String, modelUsed: String?)

    @Query("DELETE FROM recordings WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface TranscriptDao {
    @Query("SELECT * FROM transcript_segments WHERE recordingId = :recordingId ORDER BY orderIndex ASC")
    fun observeSegments(recordingId: Long): Flow<List<TranscriptSegmentEntity>>

    @Query("SELECT * FROM transcript_segments WHERE recordingId = :recordingId ORDER BY orderIndex ASC")
    suspend fun getSegments(recordingId: Long): List<TranscriptSegmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(segments: List<TranscriptSegmentEntity>)

    @Update
    suspend fun updateSegment(segment: TranscriptSegmentEntity)

    @Query("DELETE FROM transcript_segments WHERE recordingId = :recordingId")
    suspend fun deleteForRecording(recordingId: Long)
}

@Dao
interface SummaryDao {
    @Query("SELECT * FROM summaries WHERE recordingId = :recordingId ORDER BY createdAt DESC")
    fun observeSummaries(recordingId: Long): Flow<List<SummaryEntity>>

    @Query("SELECT * FROM summaries WHERE recordingId = :recordingId ORDER BY createdAt DESC")
    suspend fun getSummaries(recordingId: Long): List<SummaryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(summary: SummaryEntity): Long

    @Query("DELETE FROM summaries WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface PromptTemplateDao {
    @Query("SELECT * FROM prompt_templates ORDER BY isBuiltIn DESC, updatedAt DESC")
    fun observeAll(): Flow<List<PromptTemplateEntity>>

    @Query("SELECT * FROM prompt_templates WHERE id = :id")
    suspend fun getById(id: Long): PromptTemplateEntity?

    @Query("SELECT COUNT(*) FROM prompt_templates")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(template: PromptTemplateEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(templates: List<PromptTemplateEntity>)

    @Update
    suspend fun update(template: PromptTemplateEntity)

    @Delete
    suspend fun delete(template: PromptTemplateEntity)
}

@Dao
interface LocalModelDao {
    @Query("SELECT * FROM local_models ORDER BY installedAt DESC")
    fun observeAll(): Flow<List<LocalModelEntity>>

    @Query("SELECT * FROM local_models WHERE type IN ('ASR_SHERPA_PARAKEET', 'ASR_SHERPA_WHISPER', 'ASR_SHERPA_SENSEVOICE') ORDER BY isActive DESC, installedAt DESC")
    fun observeAsrModels(): Flow<List<LocalModelEntity>>

    @Query("SELECT * FROM local_models WHERE type = 'LLM_GGUF' ORDER BY isActive DESC, installedAt DESC")
    fun observeLlmModels(): Flow<List<LocalModelEntity>>

    @Query("SELECT * FROM local_models WHERE isActive = 1 AND type IN ('ASR_SHERPA_PARAKEET', 'ASR_SHERPA_WHISPER', 'ASR_SHERPA_SENSEVOICE') LIMIT 1")
    suspend fun getActiveAsrModel(): LocalModelEntity?

    @Query("SELECT * FROM local_models WHERE isActive = 1 AND type = 'LLM_GGUF' LIMIT 1")
    suspend fun getActiveLlmModel(): LocalModelEntity?

    @Query("UPDATE local_models SET isActive = 0 WHERE type IN ('ASR_SHERPA_PARAKEET', 'ASR_SHERPA_WHISPER', 'ASR_SHERPA_SENSEVOICE')")
    suspend fun clearActiveAsr()

    @Query("UPDATE local_models SET isActive = 0 WHERE type = 'LLM_GGUF'")
    suspend fun clearActiveLlm()

    @Query("UPDATE local_models SET isActive = 1 WHERE id = :id")
    suspend fun setActiveById(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(model: LocalModelEntity): Long

    @Query("DELETE FROM local_models WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM local_models WHERE id = :id")
    suspend fun getById(id: Long): LocalModelEntity?
}
