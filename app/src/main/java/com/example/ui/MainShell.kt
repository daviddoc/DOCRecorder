package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.MicNone
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.AiTaskProgress
import com.example.data.repository.DocRecorderRepository
import com.example.designsystem.DocFonts
import com.example.designsystem.InkCard
import com.example.designsystem.InkDialog
import com.example.designsystem.InkHairlineDivider
import com.example.designsystem.InkIconButton
import com.example.designsystem.InkOutlinedButton
import com.example.designsystem.InkTheme
import com.example.updater.UpdateStatus
import java.util.Locale

private enum class RootDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    STUDIO("Estudio", Icons.Rounded.Mic, Icons.Outlined.MicNone),
    LIBRARY("Biblioteca", Icons.Rounded.FolderCopy, Icons.Outlined.FolderCopy),
    SETTINGS("Ajustes", Icons.Rounded.Tune, Icons.Outlined.Tune)
}

private sealed interface SubScreen {
    data object None : SubScreen
    data class RecordingDetail(val recordingId: Long) : SubScreen
    data object ModelsManager : SubScreen
    data object PromptsManager : SubScreen
}

@Composable
fun DocRecorderMainShell(
    viewModel: DocRecorderViewModel
) {
    val context = LocalContext.current
    val colors = InkTheme.colors

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val recorderState by viewModel.recorderState.collectAsStateWithLifecycle()
    val availableInputs by viewModel.availableInputs.collectAsStateWithLifecycle()
    val selectedDeviceId by viewModel.selectedDeviceId.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val libraryFilter by viewModel.libraryFilter.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val aiProgress by viewModel.aiProgress.collectAsStateWithLifecycle()
    val promptTemplates by viewModel.promptTemplates.collectAsStateWithLifecycle()
    val asrModels by viewModel.asrModels.collectAsStateWithLifecycle()
    val llmModels by viewModel.llmModels.collectAsStateWithLifecycle()
    val modelTransfer by viewModel.modelTransfer.collectAsStateWithLifecycle()
    val mediaImportState by viewModel.mediaImportState.collectAsStateWithLifecycle()
    val updateStatus by viewModel.updateStatus.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(RootDestination.STUDIO) }
    var subScreen by remember { mutableStateOf<SubScreen>(SubScreen.None) }
    var permissionDeniedDialog by remember { mutableStateOf(false) }

    LaunchedEffect(mediaImportState.importedRecordingId) {
        val id = mediaImportState.importedRecordingId
        if (id != null) {
            currentTab = RootDestination.LIBRARY
            subScreen = SubScreen.RecordingDetail(id)
            viewModel.consumeImportedRecording()
        }
    }

    val recordPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true
        if (micGranted) {
            viewModel.refreshInputDevices()
            viewModel.startRecording()
        } else {
            permissionDeniedDialog = true
        }
    }

    fun requestRecordWithPermissions() {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            viewModel.startRecording()
        } else {
            val perms = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    add(Manifest.permission.BLUETOOTH_CONNECT)
                }
            }.toTypedArray()
            recordPermissionLauncher.launch(perms)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.paper)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        val isExpanded = maxWidth >= 720.dp

        Row(modifier = Modifier.fillMaxSize()) {
            // Adaptive Navigation Rail for tablets/foldables
            if (isExpanded && subScreen is SubScreen.None) {
                Column(
                    modifier = Modifier
                        .width(96.dp)
                        .fillMaxHeight()
                        .padding(vertical = 16.dp, horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    RootDestination.entries.forEach { dest ->
                        val selected = currentTab == dest
                        InkNavButton(
                            destination = dest,
                            selected = selected,
                            onClick = { currentTab = dest },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                VerticalDivider(thickness = 1.dp, color = colors.hairline)
            }

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Non-blocking Media Import Progress / Error Banner
                if (mediaImportState.isImporting || !mediaImportState.errorMessage.isNullOrBlank()) {
                    MediaImportBanner(
                        state = mediaImportState,
                        onDismissError = { viewModel.clearMediaImportError() },
                        modifier = Modifier
                            .widthIn(max = 640.dp)
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }

                // Non-blocking Real-Time AI Progress / Notice Banner
                if (aiProgress.isRunning || !aiProgress.errorMessage.isNullOrBlank() || !aiProgress.completionNotice.isNullOrBlank()) {
                    AiProgressBanner(
                        progress = aiProgress,
                        onCancel = { viewModel.cancelAiTask() },
                        onDismiss = { viewModel.clearAiNotices() },
                        modifier = Modifier
                            .widthIn(max = 640.dp)
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }

                // Active Content Area
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val contentMod = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp)

                    when (val sub = subScreen) {
                        is SubScreen.RecordingDetail -> {
                            RecordingDetailScreen(
                                recordingId = sub.recordingId,
                                viewModel = viewModel,
                                playbackState = playbackState,
                                aiProgress = aiProgress,
                                promptTemplates = promptTemplates,
                                onBack = {
                                    viewModel.stopPlayback()
                                    subScreen = SubScreen.None
                                },
                                modifier = contentMod
                            )
                        }
                        is SubScreen.ModelsManager -> {
                            ModelsManagerScreen(
                                preferences = preferences,
                                asrModels = asrModels,
                                llmModels = llmModels,
                                curatedCatalog = viewModel.curatedModels,
                                transferState = modelTransfer,
                                isSherpaNativeBundled = viewModel.isSherpaNativeBundled,
                                isLlamaNativeBundled = viewModel.isLlamaNativeBundled,
                                onImportUri = { uri, type -> viewModel.importModelUri(uri, type) },
                                onDownloadCurated = { viewModel.downloadCuratedModel(it) },
                                onDownloadCustomUrl = { n, u, f, t -> viewModel.downloadModelFromUrl(n, u, f, t) },
                                onCancelTransfer = { viewModel.cancelModelTransfer() },
                                onClearTransferMessage = { viewModel.clearModelTransferMessage() },
                                onActivateModel = { viewModel.activateModel(it) },
                                onDeleteModel = { viewModel.deleteModel(it) },
                                onUpdateLlmParams = { th, ctx, temp -> viewModel.setLlmParams(th, ctx, temp) },
                                onBack = { subScreen = SubScreen.None },
                                modifier = contentMod
                            )
                        }
                        is SubScreen.PromptsManager -> {
                            PromptsManagerScreen(
                                templates = promptTemplates,
                                onSaveTemplate = { viewModel.savePromptTemplate(it) },
                                onDuplicateTemplate = { viewModel.duplicatePromptTemplate(it) },
                                onDeleteTemplate = { viewModel.deletePromptTemplate(it) },
                                onBack = { subScreen = SubScreen.None },
                                modifier = contentMod
                            )
                        }
                        SubScreen.None -> {
                            when (currentTab) {
                                RootDestination.STUDIO -> {
                                    StudioScreen(
                                        recorderState = recorderState,
                                        preferences = preferences,
                                        availableInputs = availableInputs,
                                        selectedDeviceId = selectedDeviceId,
                                        onRequestRecordStart = { requestRecordWithPermissions() },
                                        onPause = { viewModel.pauseRecording() },
                                        onResume = { viewModel.resumeRecording() },
                                        onStop = { viewModel.stopRecording() },
                                        onSelectDevice = { viewModel.selectInputDevice(it) },
                                        onApplyRecordingMode = { viewModel.applyRecordingMode(it) },
                                        onSelectFormat = { viewModel.setFormatProfile(it) },
                                        onUpdateDsp = { viewModel.updateDspConfig(it) },
                                        onMarkModeGuideSeen = { viewModel.markModeGuideSeen() },
                                        onOpenRecording = { id ->
                                            currentTab = RootDestination.LIBRARY
                                            subScreen = SubScreen.RecordingDetail(id)
                                        },
                                        onDismissSavedBanner = { viewModel.clearLastSavedRecording() },
                                        onClearError = { viewModel.clearRecorderError() },
                                        modifier = contentMod
                                    )
                                }
                                RootDestination.LIBRARY -> {
                                    LibraryScreen(
                                        recordings = recordings,
                                        searchQuery = searchQuery,
                                        activeFilter = libraryFilter,
                                        onSearchQueryChange = { viewModel.updateSearchQuery(it) },
                                        onSelectFilter = { viewModel.setLibraryFilter(it) },
                                        onOpenRecording = { id -> subScreen = SubScreen.RecordingDetail(id) },
                                        onImportMediaUri = { viewModel.importMediaUri(it) },
                                        onGoToStudio = { currentTab = RootDestination.STUDIO },
                                        modifier = contentMod
                                    )
                                }
                                RootDestination.SETTINGS -> {
                                    SettingsScreen(
                                        preferences = preferences,
                                        asrModelCount = asrModels.size,
                                        llmModelCount = llmModels.size,
                                        promptCount = promptTemplates.size,
                                        updateStatus = updateStatus,
                                        onApplyRecordingMode = { viewModel.applyRecordingMode(it) },
                                        onSelectFormat = { viewModel.setFormatProfile(it) },
                                        onSelectAudioSource = { viewModel.setAudioSourceProfile(it) },
                                        onToggleCompressAfterTranscribe = { viewModel.setCompressAfterTranscribe(it) },
                                        onToggleExpertMode = { viewModel.setExpertMode(it) },
                                        onToggleNotifications = { viewModel.setShowProgressNotifications(it) },
                                        onToggleStrictOffline = { viewModel.setStrictOfflineMode(it) },
                                        onSelectTheme = { viewModel.setThemeMode(it) },
                                        onSelectShape = { viewModel.setShapeStyle(it) },
                                        onSelectFont = { viewModel.setFontChoice(it) },
                                        onSaveGitHubRepo = { o, r -> viewModel.setGitHubRepo(o, r) },
                                        onCheckUpdates = { viewModel.checkForUpdatesManual() },
                                        onOpenModelsManager = { subScreen = SubScreen.ModelsManager },
                                        onOpenPromptsManager = { subScreen = SubScreen.PromptsManager },
                                        modifier = contentMod
                                    )
                                }
                            }
                        }
                    }
                }

                // Compact Monochrome Bottom Navigation Bar
                if (!isExpanded && subScreen is SubScreen.None) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.paper)
                            .navigationBarsPadding()
                    ) {
                        InkHairlineDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RootDestination.entries.forEach { dest ->
                                InkNavButton(
                                    destination = dest,
                                    selected = currentTab == dest,
                                    onClick = { currentTab = dest },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Permission Denied Dialog
    if (permissionDeniedDialog) {
        InkDialog(
            title = "Permiso de micrófono necesario",
            onDismissRequest = { permissionDeniedDialog = false },
            confirmText = "Entendido",
            onConfirm = { permissionDeniedDialog = false }
        ) {
            Text(
                text = "DOCRecorder necesita acceso al micrófono para grabar audio de alta fidelidad de forma local.",
                style = InkTheme.typography.body
            )
        }
    }

    // GitHub Rolling Release Update Dialog
    when (val upd = updateStatus) {
        is UpdateStatus.UpdateAvailable -> {
            InkDialog(
                title = "Nueva versión v${upd.remote.versionName}",
                onDismissRequest = { viewModel.dismissUpdateDialog() },
                dismissText = "Más tarde",
                confirmText = "Descargar e instalar",
                onConfirm = { viewModel.downloadUpdate(upd.remote) }
            ) {
                Text(
                    text = "Build ${upd.remote.versionCode} disponible en GitHub Releases (latest).",
                    style = InkTheme.typography.subtitle
                )
                if (upd.remote.changelog.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = upd.remote.changelog,
                        style = InkTheme.typography.body
                    )
                }
            }
        }
        is UpdateStatus.Downloading -> {
            InkDialog(
                title = "Descargando v${upd.remote.versionName}",
                onDismissRequest = {}
            ) {
                Text(
                    text = "Progreso: ${upd.percent}%",
                    style = InkTheme.typography.body.copy(fontFamily = DocFonts.Mono)
                )
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { upd.percent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.ink,
                    trackColor = colors.hairline
                )
            }
        }
        else -> Unit
    }
}

@Composable
private fun InkNavButton(
    destination: RootDestination,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = InkTheme.colors
    val shape = InkTheme.shapes.control(roundedRadius = 10.dp, pillRadius = 50.dp)
    val bg = if (selected) colors.ink else colors.paper
    val fg = if (selected) colors.paper else colors.ink

    Column(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 52.dp)
            .clip(shape)
            .background(bg, shape)
            .then(
                if (selected) Modifier.border(1.5.dp, colors.ink, shape)
                else Modifier
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .testTag("nav_tab_${destination.name}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
            contentDescription = destination.label,
            tint = fg,
            modifier = Modifier.size(21.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = destination.label,
            style = InkTheme.typography.caption.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = fg,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AiProgressBanner(
    progress: AiTaskProgress,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = InkTheme.colors
    InkCard(
        modifier = modifier.testTag("ai_progress_banner"),
        emphasized = true,
        contentPadding = 12.dp
    ) {
        if (progress.isRunning) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = progress.title,
                        style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold)
                    )
                    val elapsed = DocRecorderRepository.formatDurationMs(progress.elapsedMs)
                    val eta = progress.etaMs?.let { " · ETA ${DocRecorderRepository.formatDurationMs(it)}" }.orEmpty()
                    val tps = if (progress.tokensPerSec > 0.1f) {
                        String.format(Locale.US, " · %.1f tok/s", progress.tokensPerSec)
                    } else ""
                    Text(
                        text = "${progress.stage} (${progress.percent}%)$tps · $elapsed$eta",
                        style = InkTheme.typography.caption.copy(fontFamily = DocFonts.Mono)
                    )
                }
                InkOutlinedButton(
                    text = "Cancelar",
                    onClick = onCancel,
                    modifier = Modifier.testTag("ai_progress_cancel_button")
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress.percent / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = colors.ink,
                trackColor = colors.hairline
            )
        } else {
            val isErr = !progress.errorMessage.isNullOrBlank()
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = progress.errorMessage ?: progress.completionNotice.orEmpty(),
                    style = InkTheme.typography.subtitle,
                    color = if (isErr) colors.error else colors.ink,
                    modifier = Modifier.weight(1f)
                )
                InkIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Cerrar aviso",
                    bordered = false,
                    onClick = onDismiss
                )
            }
        }
    }
}

@Composable
private fun MediaImportBanner(
    state: MediaImportState,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = InkTheme.colors
    InkCard(
        modifier = modifier.testTag("media_import_banner"),
        emphasized = true,
        contentPadding = 12.dp
    ) {
        if (state.isImporting) {
            Text(
                text = state.statusLabel.ifBlank { "Importando archivo multimedia…" },
                style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = colors.ink,
                trackColor = colors.hairline
            )
        } else if (!state.errorMessage.isNullOrBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = state.errorMessage,
                    style = InkTheme.typography.subtitle,
                    color = colors.error,
                    modifier = Modifier.weight(1f)
                )
                InkIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Cerrar error de importación",
                    bordered = false,
                    onClick = onDismissError
                )
            }
        }
    }
}
