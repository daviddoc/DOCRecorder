package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.DocRecorderApp
import com.example.ai.AiTaskProgress
import com.example.ai.CuratedModelPreset
import com.example.audio.AudioExporter
import com.example.audio.PlaybackState
import com.example.audio.RecorderState
import com.example.audio.RecordingForegroundService
import java.io.File
import com.example.data.local.LocalModelEntity
import com.example.data.local.PromptTemplateEntity
import com.example.data.local.RecordingEntity
import com.example.data.local.RecordingListItem
import com.example.data.local.SummaryEntity
import com.example.data.local.TranscriptSegmentEntity
import com.example.data.prefs.UserPreferences
import com.example.designsystem.DocFontChoice
import com.example.designsystem.InkShapeStyle
import com.example.domain.AudioFormatProfile
import com.example.domain.AudioInputDeviceOption
import com.example.domain.AudioSourceProfile
import com.example.domain.DspConfig
import com.example.domain.ModelType
import com.example.domain.ThemeMode
import com.example.updater.UpdateStatus
import com.example.updater.UpdateValidator
import com.example.updater.ValidatedUpdate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibraryFilter(val label: String) {
    ALL("Todas"),
    UNTRANSCRIBED("Sin transcribir"),
    WITH_SUMMARY("Con resumen")
}

data class ModelTransferState(
    val isActive: Boolean = false,
    val label: String = "",
    val percent: Int = 0,
    val message: String? = null,
    val isError: Boolean = false
)

data class MediaImportState(
    val isImporting: Boolean = false,
    val statusLabel: String = "",
    val importedRecordingId: Long? = null,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class DocRecorderViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as DocRecorderApp).container
    private val repository = container.repository
    private val prefsRepo = container.preferencesRepository
    private val deviceRouter = container.deviceRouter
    private val recorderEngine = container.recorderEngine
    private val playbackController = container.playbackController
    private val modelStorageManager = container.modelStorageManager
    private val orchestrator = container.inferenceOrchestrator
    private val updaterClient = container.updaterClient
    private val mediaImporter = container.mediaImporter

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserPreferences())

    val recorderState: StateFlow<RecorderState> = recorderEngine.state
    val availableInputs: StateFlow<List<AudioInputDeviceOption>> = deviceRouter.availableInputs
    val selectedDeviceId: StateFlow<Int> = deviceRouter.selectedDeviceId
    val playbackState: StateFlow<PlaybackState> = playbackController.state
    val aiProgress: StateFlow<AiTaskProgress> = orchestrator.progress
    val updateStatus: StateFlow<UpdateStatus> = updaterClient.status

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _libraryFilter = MutableStateFlow(LibraryFilter.ALL)
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    val recordings: StateFlow<List<RecordingListItem>> = _searchQuery
        .flatMapLatest { query -> repository.observeRecordings(query.trim()) }
        .combine(_libraryFilter) { list, filter ->
            when (filter) {
                LibraryFilter.ALL -> list
                LibraryFilter.UNTRANSCRIBED -> list.filter { it.transcriptionStatus != "COMPLETED" }
                LibraryFilter.WITH_SUMMARY -> list.filter { it.summaryCount > 0 }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val promptTemplates: StateFlow<List<PromptTemplateEntity>> = repository.observePromptTemplates()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val asrModels: StateFlow<List<LocalModelEntity>> = repository.observeAsrModels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val llmModels: StateFlow<List<LocalModelEntity>> = repository.observeLlmModels()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val curatedModels: List<CuratedModelPreset> = modelStorageManager.curatedCatalog

    val isSherpaNativeBundled: Boolean get() = orchestrator.transcriptionEngine.isNativeRuntimeAvailable()
    val isLlamaNativeBundled: Boolean get() = orchestrator.llmEngine.isNativeRuntimeAvailable()

    private val _modelTransfer = MutableStateFlow(ModelTransferState())
    val modelTransfer: StateFlow<ModelTransferState> = _modelTransfer.asStateFlow()

    private val _mediaImportState = MutableStateFlow(MediaImportState())
    val mediaImportState: StateFlow<MediaImportState> = _mediaImportState.asStateFlow()

    private val _isExportingWav = MutableStateFlow(false)
    val isExportingWav: StateFlow<Boolean> = _isExportingWav.asStateFlow()

    private var transferJob: Job? = null
    private var mediaImportJob: Job? = null

    val installedVersionDisplay: String get() = updaterClient.installedVersionDisplay
    val isLocalBuild: Boolean get() = updaterClient.isLocalBuild

    init {
        // Comprobación automática al abrir la app (máximo cada 5 minutos; nunca en compilaciones locales ni offline)
        checkForUpdatesOnOpen()
    }

    fun checkForUpdatesOnOpen() {
        viewModelScope.launch {
            val prefs = prefsRepo.preferencesFlow.first()
            updaterClient.checkForUpdates(
                strictOfflineMode = prefs.strictOfflineMode,
                silent = true,
                lastCheckedMs = prefs.lastUpdateCheckMs,
                onCheckedTimestamp = { ts -> prefsRepo.setLastUpdateCheckMs(ts) }
            )
        }
    }

    // --- Recording & Audio Controls ---
    fun startRecording() {
        RecordingForegroundService.start(getApplication())
    }

    fun pauseRecording() {
        RecordingForegroundService.pause(getApplication())
    }

    fun resumeRecording() {
        RecordingForegroundService.resume(getApplication())
    }

    fun stopRecording() {
        RecordingForegroundService.stop(getApplication())
    }

    fun clearRecorderError() = recorderEngine.clearError()

    fun clearLastSavedRecording() = recorderEngine.clearLastSaved()

    fun selectInputDevice(deviceId: Int) {
        deviceRouter.selectDevice(deviceId)
    }

    fun refreshInputDevices() {
        deviceRouter.refreshDevices()
    }

    fun updateDspConfig(config: DspConfig) {
        recorderEngine.updateLiveDsp(config)
        viewModelScope.launch { prefsRepo.setDspConfig(config) }
    }

    // --- External Audio / Video Import ---
    fun importMediaUri(uri: Uri) {
        mediaImportJob?.cancel()
        mediaImportJob = viewModelScope.launch {
            _mediaImportState.value = MediaImportState(
                isImporting = true,
                statusLabel = "Preparando archivo…"
            )
            val result = mediaImporter.importFromUri(uri) { label ->
                _mediaImportState.value = MediaImportState(
                    isImporting = true,
                    statusLabel = label
                )
            }
            _mediaImportState.value = result.fold(
                onSuccess = { newId ->
                    MediaImportState(
                        isImporting = false,
                        importedRecordingId = newId
                    )
                },
                onFailure = { err ->
                    MediaImportState(
                        isImporting = false,
                        errorMessage = err.message ?: "No se pudo importar el archivo multimedia."
                    )
                }
            )
        }
    }

    fun consumeImportedRecording() {
        _mediaImportState.value = _mediaImportState.value.copy(importedRecordingId = null)
    }

    fun clearMediaImportError() {
        _mediaImportState.value = _mediaImportState.value.copy(errorMessage = null)
    }

    // --- Library & Detail ---
    fun updateSearchQuery(q: String) {
        _searchQuery.value = q
    }

    fun setLibraryFilter(filter: LibraryFilter) {
        _libraryFilter.value = filter
    }

    fun observeRecording(id: Long): Flow<RecordingEntity?> = repository.observeRecording(id)
    fun observeTranscript(id: Long): Flow<List<TranscriptSegmentEntity>> = repository.observeTranscript(id)
    fun observeSummaries(id: Long): Flow<List<SummaryEntity>> = repository.observeSummaries(id)

    fun renameRecording(id: Long, title: String) {
        if (title.isBlank()) return
        viewModelScope.launch { repository.renameRecording(id, title) }
    }

    fun deleteRecording(id: Long) {
        if (playbackState.value.activeRecordingId == id) {
            playbackController.stop()
        }
        viewModelScope.launch { repository.deleteRecording(id) }
    }

    fun updateTranscriptSegment(segment: TranscriptSegmentEntity) {
        viewModelScope.launch { repository.updateTranscriptSegment(segment) }
    }

    fun deleteSummary(id: Long) {
        viewModelScope.launch { repository.deleteSummary(id) }
    }

    fun togglePlayback(recordingId: Long, filePath: String) {
        playbackController.togglePlay(recordingId, filePath)
    }

    fun playFromTimestamp(recordingId: Long, filePath: String, startMs: Long) {
        playbackController.playFrom(recordingId, filePath, startMs)
    }

    fun seekPlayback(ms: Long) {
        playbackController.seekTo(ms)
    }

    fun stopPlayback() {
        playbackController.stop()
    }

    fun buildMarkdown(
        recording: RecordingEntity,
        segments: List<TranscriptSegmentEntity>,
        summaries: List<SummaryEntity>
    ): String = repository.buildMarkdownExport(recording, segments, summaries)

    fun exportRecordingToWav(
        filePath: String,
        destUri: Uri,
        onComplete: (Result<Unit>) -> Unit
    ) {
        if (_isExportingWav.value) return
        viewModelScope.launch {
            _isExportingWav.value = true
            val result = AudioExporter.exportToWav(
                context = getApplication(),
                sourceFile = File(filePath),
                destUri = destUri
            )
            _isExportingWav.value = false
            onComplete(result)
        }
    }

    // --- AI Inference ---
    fun transcribeRecording(recordingId: Long) {
        orchestrator.enqueueTranscription(recordingId)
    }

    fun summarizeRecording(recordingId: Long, template: PromptTemplateEntity) {
        orchestrator.enqueueSummary(recordingId, template)
    }

    fun compressRecordingToM4a(recordingId: Long) {
        orchestrator.enqueueManualCompression(recordingId)
    }

    fun cancelAiTask() {
        orchestrator.cancelActiveTask()
    }

    fun clearAiNotices() {
        orchestrator.clearNotices()
    }

    // --- Prompts CRUD ---
    fun savePromptTemplate(template: PromptTemplateEntity) {
        viewModelScope.launch {
            if (template.id == 0L) repository.savePromptTemplate(template)
            else repository.updatePromptTemplate(template)
        }
    }

    fun duplicatePromptTemplate(template: PromptTemplateEntity) {
        viewModelScope.launch { repository.duplicatePromptTemplate(template) }
    }

    fun deletePromptTemplate(template: PromptTemplateEntity) {
        viewModelScope.launch { repository.deletePromptTemplate(template) }
    }

    // --- Local Models Import / Download ---
    fun importModelUri(uri: Uri, type: ModelType) {
        transferJob?.cancel()
        transferJob = viewModelScope.launch {
            _modelTransfer.value = ModelTransferState(
                isActive = true,
                label = "Copiando modelo a almacenamiento privado…"
            )
            val result = modelStorageManager.importModelFromUri(uri, type) { pct ->
                _modelTransfer.value = ModelTransferState(
                    isActive = true,
                    label = "Copiando modelo (${pct}%)…",
                    percent = pct
                )
            }
            _modelTransfer.value = result.fold(
                onSuccess = {
                    ModelTransferState(
                        isActive = false,
                        percent = 100,
                        message = "Modelo «${it.displayName}» importado para mmap rápido. Ya puedes borrar el archivo original si deseas liberar espacio."
                    )
                },
                onFailure = {
                    ModelTransferState(
                        isActive = false,
                        message = it.message ?: "Error importando modelo",
                        isError = true
                    )
                }
            )
        }
    }

    fun downloadCuratedModel(preset: CuratedModelPreset) {
        transferJob?.cancel()
        transferJob = viewModelScope.launch {
            val strictOffline = preferences.value.strictOfflineMode
            _modelTransfer.value = ModelTransferState(
                isActive = true,
                label = "Descargando ${preset.displayName}…"
            )
            val result = modelStorageManager.downloadCuratedPreset(
                preset = preset,
                strictOfflineMode = strictOffline
            ) { stageLabel, pct ->
                _modelTransfer.value = ModelTransferState(
                    isActive = true,
                    label = "$stageLabel ($pct%)",
                    percent = pct
                )
            }
            _modelTransfer.value = result.fold(
                onSuccess = {
                    ModelTransferState(
                        isActive = false,
                        percent = 100,
                        message = "Modelo «${it.displayName}» listo y activado."
                    )
                },
                onFailure = {
                    ModelTransferState(
                        isActive = false,
                        message = it.message ?: "Error descargando modelo",
                        isError = true
                    )
                }
            )
        }
    }

    fun downloadModelFromUrl(displayName: String, url: String, fileName: String, type: ModelType) {
        transferJob?.cancel()
        transferJob = viewModelScope.launch {
            val strictOffline = preferences.value.strictOfflineMode
            _modelTransfer.value = ModelTransferState(
                isActive = true,
                label = "Descargando $displayName…"
            )
            val result = modelStorageManager.downloadModelFromUrl(
                displayName = displayName,
                url = url,
                fileName = fileName,
                type = type,
                strictOfflineMode = strictOffline
            ) { pct ->
                _modelTransfer.value = ModelTransferState(
                    isActive = true,
                    label = "Descargando $displayName ($pct%)…",
                    percent = pct
                )
            }
            _modelTransfer.value = result.fold(
                onSuccess = {
                    ModelTransferState(
                        isActive = false,
                        percent = 100,
                        message = "Modelo «${it.displayName}» listo y activado."
                    )
                },
                onFailure = {
                    ModelTransferState(
                        isActive = false,
                        message = it.message ?: "Error descargando modelo",
                        isError = true
                    )
                }
            )
        }
    }

    fun cancelModelTransfer() {
        transferJob?.cancel()
        _modelTransfer.value = ModelTransferState(message = "Transferencia cancelada.")
    }

    fun clearModelTransferMessage() {
        _modelTransfer.value = _modelTransfer.value.copy(message = null, isError = false)
    }

    fun activateModel(model: LocalModelEntity) {
        viewModelScope.launch { repository.activateModel(model) }
    }

    fun deleteModel(id: Long) {
        viewModelScope.launch { repository.deleteModel(id) }
    }

    // --- Preferences ---
    fun applyRecordingMode(mode: com.example.domain.RecordingModePreset) {
        recorderEngine.updateLiveDsp(mode.defaultDsp)
        viewModelScope.launch { prefsRepo.applyRecordingMode(mode) }
    }

    fun setExpertMode(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setExpertMode(enabled) }
    }

    fun markModeGuideSeen() {
        viewModelScope.launch { prefsRepo.markModeGuideSeen() }
    }

    fun setFormatProfile(profile: AudioFormatProfile) {
        viewModelScope.launch { prefsRepo.setFormatProfile(profile) }
    }

    fun setAudioSourceProfile(profile: AudioSourceProfile) {
        viewModelScope.launch { prefsRepo.setAudioSourceProfile(profile) }
    }

    fun setCompressAfterTranscribe(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setCompressAfterTranscribe(enabled) }
    }

    fun setShowProgressNotifications(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setShowProgressNotifications(enabled) }
    }

    fun setStrictOfflineMode(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setStrictOfflineMode(enabled) }
    }

    fun setLlmParams(threads: Int, ctx: Int, temp: Float) {
        viewModelScope.launch { prefsRepo.setLlmParams(threads, ctx, temp) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun setShapeStyle(style: InkShapeStyle) {
        viewModelScope.launch { prefsRepo.setShapeStyle(style) }
    }

    fun setFontChoice(choice: DocFontChoice) {
        viewModelScope.launch { prefsRepo.setFontChoice(choice) }
    }

    fun setGitHubRepo(owner: String, repo: String) {
        viewModelScope.launch { prefsRepo.setGitHubRepo(owner, repo) }
    }

    // --- Actualizaciones ---
    fun checkForUpdatesManual() {
        viewModelScope.launch {
            val prefs = preferences.value
            updaterClient.checkForUpdates(
                strictOfflineMode = prefs.strictOfflineMode,
                silent = false,
                lastCheckedMs = 0L,
                onCheckedTimestamp = { ts -> prefsRepo.setLastUpdateCheckMs(ts) }
            )
        }
    }

    fun downloadUpdate(update: ValidatedUpdate) {
        viewModelScope.launch { updaterClient.downloadAndInstall(update) }
    }

    fun installDownloadedApk(apkFile: File) {
        updaterClient.launchApkInstaller(apkFile)
    }

    fun dismissUpdateBanner() {
        updaterClient.dismissBanner()
    }

    fun openReleasesPage(url: String = UpdateValidator.RELEASES_PAGE_URL) {
        updaterClient.openReleasesInBrowser(url)
    }

    override fun onCleared() {
        playbackController.stop()
        super.onCleared()
    }
}
