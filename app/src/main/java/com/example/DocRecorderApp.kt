package com.example

import android.app.Application
import com.example.ai.InferenceOrchestrator
import com.example.ai.LlamaCppLlmEngine
import com.example.ai.ModelStorageManager
import com.example.ai.SherpaOnnxTranscriptionEngine
import com.example.audio.AudioDeviceRouter
import com.example.audio.AudioPlaybackController
import com.example.audio.AudioRecorderEngine
import com.example.audio.MediaImporter
import com.example.data.local.DocRecorderDatabase
import com.example.data.prefs.UserPreferencesRepository
import com.example.data.repository.DocRecorderRepository
import com.example.updater.GitHubUpdaterClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(app: Application) {
    val database: DocRecorderDatabase = DocRecorderDatabase.getInstance(app)
    val repository: DocRecorderRepository = DocRecorderRepository(database)
    val preferencesRepository: UserPreferencesRepository = UserPreferencesRepository(app)
    val deviceRouter: AudioDeviceRouter = AudioDeviceRouter(app)
    val recorderEngine: AudioRecorderEngine = AudioRecorderEngine(app, deviceRouter, repository)
    val mediaImporter: MediaImporter = MediaImporter(app, repository)
    val playbackController: AudioPlaybackController = AudioPlaybackController()
    val transcriptionEngine: SherpaOnnxTranscriptionEngine = SherpaOnnxTranscriptionEngine()
    val llmEngine: LlamaCppLlmEngine = LlamaCppLlmEngine()
    val modelStorageManager: ModelStorageManager = ModelStorageManager(app, repository)
    val inferenceOrchestrator: InferenceOrchestrator = InferenceOrchestrator(
        context = app,
        repository = repository,
        prefsRepository = preferencesRepository,
        transcriptionEngine = transcriptionEngine,
        llmEngine = llmEngine
    )
    val updaterClient: GitHubUpdaterClient = GitHubUpdaterClient(app)
}

class DocRecorderApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.deviceRouter.startMonitoring()
        appScope.launch {
            container.repository.ensureDefaultPromptsSeeded()
        }
    }
}
