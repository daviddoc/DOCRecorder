package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.designsystem.DocFontChoice
import com.example.designsystem.InkShapeStyle
import com.example.domain.AudioFormatProfile
import com.example.domain.AudioSourceProfile
import com.example.domain.DspConfig
import com.example.domain.RecordingModePreset
import com.example.domain.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.docRecorderDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "docrecorder_prefs"
)

data class UserPreferences(
    val activeRecordingMode: RecordingModePreset = RecordingModePreset.VOICE_NOTE_AI,
    val expertMode: Boolean = false,
    val hasSeenModeGuide: Boolean = false,
    val formatProfile: AudioFormatProfile = AudioFormatProfile.WAV_16K_MONO,
    val audioSourceProfile: AudioSourceProfile = AudioSourceProfile.VOICE_RECOGNITION,
    val compressAfterTranscribe: Boolean = false,
    val dspConfig: DspConfig = RecordingModePreset.VOICE_NOTE_AI.defaultDsp,
    val showProgressNotifications: Boolean = true,
    val strictOfflineMode: Boolean = false,
    val llmThreads: Int = 4,
    val llmContextSize: Int = 4096,
    val llmTemperature: Float = 0.3f,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val shapeStyle: InkShapeStyle = InkShapeStyle.ROUNDED,
    val fontChoice: DocFontChoice = DocFontChoice.PUBLIC_SANS,
    val githubOwner: String = BuildConfig.GITHUB_REPO_OWNER,
    val githubRepo: String = BuildConfig.GITHUB_REPO_NAME,
    val lastUpdateCheckMs: Long = 0L
)

class UserPreferencesRepository(private val context: Context) {
    private object Keys {
        val RECORDING_MODE = stringPreferencesKey("recording_mode")
        val EXPERT_MODE = booleanPreferencesKey("expert_mode")
        val HAS_SEEN_MODE_GUIDE = booleanPreferencesKey("has_seen_mode_guide")
        val FORMAT_PROFILE = stringPreferencesKey("format_profile")
        val AUDIO_SOURCE = stringPreferencesKey("audio_source")
        val COMPRESS_AFTER_TRANSCRIBE = booleanPreferencesKey("compress_after_transcribe")
        val DSP_GAIN_DB = floatPreferencesKey("dsp_gain_db")
        val DSP_HPF_ENABLED = booleanPreferencesKey("dsp_hpf_enabled")
        val DSP_HPF_CUTOFF_HZ = floatPreferencesKey("dsp_hpf_cutoff_hz")
        val SHOW_PROGRESS_NOTIFS = booleanPreferencesKey("show_progress_notifs")
        val STRICT_OFFLINE_MODE = booleanPreferencesKey("strict_offline_mode")
        val LLM_THREADS = intPreferencesKey("llm_threads")
        val LLM_CTX_SIZE = intPreferencesKey("llm_ctx_size")
        val LLM_TEMPERATURE = floatPreferencesKey("llm_temperature")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val SHAPE_STYLE = stringPreferencesKey("shape_style")
        val FONT_CHOICE = stringPreferencesKey("font_choice")
        val GITHUB_OWNER = stringPreferencesKey("github_owner")
        val GITHUB_REPO = stringPreferencesKey("github_repo")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
    }

    val preferencesFlow: Flow<UserPreferences> = context.docRecorderDataStore.data.map { prefs ->
        val mode = RecordingModePreset.fromNameOrDefault(prefs[Keys.RECORDING_MODE])
        UserPreferences(
            activeRecordingMode = mode,
            expertMode = prefs[Keys.EXPERT_MODE] ?: false,
            hasSeenModeGuide = prefs[Keys.HAS_SEEN_MODE_GUIDE] ?: false,
            formatProfile = AudioFormatProfile.fromNameOrDefault(prefs[Keys.FORMAT_PROFILE]),
            audioSourceProfile = AudioSourceProfile.fromNameOrDefault(prefs[Keys.AUDIO_SOURCE]),
            compressAfterTranscribe = prefs[Keys.COMPRESS_AFTER_TRANSCRIBE] ?: false,
            dspConfig = DspConfig(
                gainDb = prefs[Keys.DSP_GAIN_DB] ?: mode.defaultDsp.gainDb,
                highPassEnabled = prefs[Keys.DSP_HPF_ENABLED] ?: mode.defaultDsp.highPassEnabled,
                highPassCutoffHz = prefs[Keys.DSP_HPF_CUTOFF_HZ] ?: mode.defaultDsp.highPassCutoffHz,
                softClipperEnabled = true
            ),
            showProgressNotifications = prefs[Keys.SHOW_PROGRESS_NOTIFS] ?: true,
            strictOfflineMode = prefs[Keys.STRICT_OFFLINE_MODE] ?: false,
            llmThreads = prefs[Keys.LLM_THREADS] ?: 4,
            llmContextSize = prefs[Keys.LLM_CTX_SIZE] ?: 4096,
            llmTemperature = prefs[Keys.LLM_TEMPERATURE] ?: 0.3f,
            themeMode = ThemeMode.fromNameOrDefault(prefs[Keys.THEME_MODE]),
            shapeStyle = InkShapeStyle.entries.firstOrNull { it.name == prefs[Keys.SHAPE_STYLE] }
                ?: InkShapeStyle.ROUNDED,
            fontChoice = DocFontChoice.entries.firstOrNull { it.name == prefs[Keys.FONT_CHOICE] }
                ?: DocFontChoice.PUBLIC_SANS,
            githubOwner = prefs[Keys.GITHUB_OWNER]?.takeIf { it.isNotBlank() } ?: BuildConfig.GITHUB_REPO_OWNER,
            githubRepo = prefs[Keys.GITHUB_REPO]?.takeIf { it.isNotBlank() } ?: BuildConfig.GITHUB_REPO_NAME,
            lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK_MS] ?: 0L
        )
    }

    suspend fun applyRecordingMode(mode: RecordingModePreset) = edit {
        it[Keys.RECORDING_MODE] = mode.name
        it[Keys.FORMAT_PROFILE] = mode.defaultFormat.name
        it[Keys.AUDIO_SOURCE] = mode.defaultSource.name
        it[Keys.DSP_GAIN_DB] = mode.defaultDsp.gainDb
        it[Keys.DSP_HPF_ENABLED] = mode.defaultDsp.highPassEnabled
        it[Keys.DSP_HPF_CUTOFF_HZ] = mode.defaultDsp.highPassCutoffHz
        it[Keys.HAS_SEEN_MODE_GUIDE] = true
    }

    suspend fun setExpertMode(enabled: Boolean) = edit {
        it[Keys.EXPERT_MODE] = enabled
    }

    suspend fun markModeGuideSeen() = edit {
        it[Keys.HAS_SEEN_MODE_GUIDE] = true
    }

    suspend fun setFormatProfile(profile: AudioFormatProfile) = edit {
        it[Keys.FORMAT_PROFILE] = profile.name
    }

    suspend fun setAudioSourceProfile(profile: AudioSourceProfile) = edit {
        it[Keys.AUDIO_SOURCE] = profile.name
    }

    suspend fun setCompressAfterTranscribe(enabled: Boolean) = edit {
        it[Keys.COMPRESS_AFTER_TRANSCRIBE] = enabled
    }

    suspend fun setDspConfig(config: DspConfig) = edit {
        it[Keys.DSP_GAIN_DB] = config.gainDb.coerceIn(0f, 24f)
        it[Keys.DSP_HPF_ENABLED] = config.highPassEnabled
        it[Keys.DSP_HPF_CUTOFF_HZ] = config.highPassCutoffHz.coerceIn(70f, 120f)
    }

    suspend fun setShowProgressNotifications(enabled: Boolean) = edit {
        it[Keys.SHOW_PROGRESS_NOTIFS] = enabled
    }

    suspend fun setStrictOfflineMode(enabled: Boolean) = edit {
        it[Keys.STRICT_OFFLINE_MODE] = enabled
    }

    suspend fun setLlmParams(threads: Int, contextSize: Int, temperature: Float) = edit {
        it[Keys.LLM_THREADS] = threads.coerceIn(1, 8)
        it[Keys.LLM_CTX_SIZE] = contextSize.coerceIn(1024, 16384)
        it[Keys.LLM_TEMPERATURE] = temperature.coerceIn(0f, 1.5f)
    }

    suspend fun setThemeMode(mode: ThemeMode) = edit {
        it[Keys.THEME_MODE] = mode.name
    }

    suspend fun setShapeStyle(style: InkShapeStyle) = edit {
        it[Keys.SHAPE_STYLE] = style.name
    }

    suspend fun setFontChoice(choice: DocFontChoice) = edit {
        it[Keys.FONT_CHOICE] = choice.name
    }

    suspend fun setGitHubRepo(owner: String, repo: String) = edit {
        it[Keys.GITHUB_OWNER] = owner.trim()
        it[Keys.GITHUB_REPO] = repo.trim().ifBlank { "DOCRecorder" }
    }

    suspend fun setLastUpdateCheckMs(timestampMs: Long) = edit {
        it[Keys.LAST_UPDATE_CHECK_MS] = timestampMs
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.docRecorderDataStore.edit(block)
    }
}
