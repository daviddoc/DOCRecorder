package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.AiTaskProgress
import com.example.audio.PlaybackState
import com.example.data.local.PromptTemplateEntity
import com.example.data.local.RecordingEntity
import com.example.data.local.SummaryEntity
import com.example.data.local.TranscriptSegmentEntity
import com.example.data.repository.DocRecorderRepository
import com.example.designsystem.DocFonts
import com.example.designsystem.InkBadge
import com.example.designsystem.InkBottomActionBar
import com.example.designsystem.InkCard
import com.example.designsystem.InkDashedDivider
import com.example.designsystem.InkDialog
import com.example.designsystem.InkEmptyState
import com.example.designsystem.InkFilterChip
import com.example.designsystem.InkIconButton
import com.example.designsystem.InkListRow
import com.example.designsystem.InkModalBottomSheet
import com.example.designsystem.InkOutlinedButton
import com.example.designsystem.InkPageHeader
import com.example.designsystem.InkPrimaryButton
import com.example.designsystem.InkSectionHeader
import com.example.designsystem.InkTextField
import com.example.designsystem.InkTheme
import com.example.domain.AudioFormatProfile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class DetailTab(val label: String) {
    AUDIO("Audio"),
    TRANSCRIPT("Transcripción"),
    SUMMARIES("Resúmenes")
}

@Composable
fun RecordingDetailScreen(
    recordingId: Long,
    viewModel: DocRecorderViewModel,
    playbackState: PlaybackState,
    aiProgress: AiTaskProgress,
    promptTemplates: List<PromptTemplateEntity>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val colors = InkTheme.colors
    val spacing = InkTheme.spacing

    val recording by viewModel.observeRecording(recordingId).collectAsStateWithLifecycle(initialValue = null)
    val segments by viewModel.observeTranscript(recordingId).collectAsStateWithLifecycle(initialValue = emptyList())
    val summaries by viewModel.observeSummaries(recordingId).collectAsStateWithLifecycle(initialValue = emptyList())
    val isExportingWav by viewModel.isExportingWav.collectAsStateWithLifecycle()

    var activeTab by remember { mutableStateOf(DetailTab.TRANSCRIPT) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showExportSheet by remember { mutableStateOf(false) }
    var editingSegment by remember { mutableStateOf<TranscriptSegmentEntity?>(null) }
    var selectedPromptId by remember(promptTemplates) {
        mutableStateOf(promptTemplates.firstOrNull()?.id)
    }

    val exportMdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val rec = recording ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            val md = viewModel.buildMarkdown(rec, segments, summaries)
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(md.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                Toast.makeText(context, "Exportado correctamente en Markdown", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "Error al exportar: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val exportWavLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/wav")
    ) { uri ->
        val rec = recording ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            viewModel.exportRecordingToWav(rec.filePath, uri) { result ->
                result.onSuccess {
                    Toast.makeText(context, "Audio exportado en formato WAV", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, "Error al exportar WAV: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val rec = recording
    if (rec == null) {
        Column(modifier = modifier.fillMaxSize()) {
            InkPageHeader(title = "Grabación", onBackClick = onBack)
            InkEmptyState(
                title = "Grabación no encontrada",
                subtitle = "Puede haber sido eliminada.",
                actionLabel = "Volver",
                onActionClick = onBack
            )
        }
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        InkPageHeader(
            title = rec.title,
            onBackClick = onBack,
            trailing = {
                InkIconButton(
                    icon = Icons.Rounded.Edit,
                    contentDescription = "Renombrar grabación",
                    bordered = false,
                    onClick = { showRenameDialog = true },
                    modifier = Modifier.testTag("detail_rename_button")
                )
                InkIconButton(
                    icon = Icons.Rounded.DeleteOutline,
                    contentDescription = "Eliminar grabación",
                    bordered = false,
                    onClick = { showDeleteDialog = true },
                    modifier = Modifier.testTag("detail_delete_button")
                )
            }
        )

        // 3 clean Ink tabs
        LazyRow(
            contentPadding = PaddingValues(horizontal = spacing.screenHorizontal, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(DetailTab.entries) { tab ->
                val label = when (tab) {
                    DetailTab.AUDIO -> tab.label
                    DetailTab.TRANSCRIPT -> if (segments.isEmpty()) tab.label else "${tab.label} (${segments.size})"
                    DetailTab.SUMMARIES -> if (summaries.isEmpty()) tab.label else "${tab.label} (${summaries.size})"
                }
                InkFilterChip(
                    label = label,
                    selected = activeTab == tab,
                    onClick = { activeTab = tab },
                    modifier = Modifier.testTag("detail_tab_${tab.name}")
                )
            }
        }

        // Body
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                horizontal = spacing.screenHorizontal,
                vertical = 10.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (activeTab) {
                DetailTab.AUDIO -> {
                    item {
                        AudioPlayerCard(
                            recording = rec,
                            playbackState = playbackState,
                            onTogglePlay = { viewModel.togglePlayback(rec.id, rec.filePath) },
                            onSeek = { viewModel.seekPlayback(it) }
                        )
                    }
                    item {
                        AudioMetadataCard(
                            recording = rec,
                            isExportingWav = isExportingWav,
                            canCompress = rec.filePath.endsWith(".wav", ignoreCase = true) && !aiProgress.isRunning,
                            onExportWav = {
                                val safeName = rec.title.replace(Regex("[^a-zA-Z0-9._-]"), "_") + ".wav"
                                exportWavLauncher.launch(safeName)
                            },
                            onCompressToM4a = { viewModel.compressRecordingToM4a(rec.id) }
                        )
                    }
                }

                DetailTab.TRANSCRIPT -> {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            InkPrimaryButton(
                                text = if (segments.isEmpty()) "Transcribir localmente" else "Re-transcribir",
                                icon = Icons.Rounded.Subtitles,
                                enabled = !aiProgress.isRunning,
                                onClick = { viewModel.transcribeRecording(rec.id) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("detail_transcribe_button")
                            )
                            if (segments.isNotEmpty()) {
                                InkIconButton(
                                    icon = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copiar transcripción",
                                    onClick = {
                                        val txt = segments.joinToString("\n") {
                                            "[${DocRecorderRepository.formatTimestampMs(it.startMs)}] ${it.text}"
                                        }
                                        copyToClipboard(context, "Transcripción", txt)
                                    },
                                    modifier = Modifier.testTag("detail_copy_transcript_button")
                                )
                            }
                        }
                    }

                    if (segments.isEmpty()) {
                        item {
                            InkEmptyState(
                                icon = Icons.Rounded.GraphicEq,
                                title = "Sin transcripción todavía",
                                subtitle = "Ejecuta sherpa-onnx (Parakeet TDT, Whisper o SenseVoice) de forma 100 % local para generar marcas de tiempo editables."
                            )
                        }
                    } else {
                        items(segments, key = { it.id }) { segment ->
                            InkCard(
                                contentPadding = 12.dp,
                                modifier = Modifier.testTag("transcript_segment_${segment.id}")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    InkBadge(
                                        text = DocRecorderRepository.formatTimestampMs(segment.startMs),
                                        inverted = false,
                                        modifier = Modifier.clickable {
                                            viewModel.playFromTimestamp(rec.id, rec.filePath, segment.startMs)
                                        }
                                    )
                                    InkIconButton(
                                        icon = Icons.Rounded.Edit,
                                        contentDescription = "Editar segmento",
                                        bordered = false,
                                        onClick = { editingSegment = segment }
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = segment.text,
                                    style = InkTheme.typography.body,
                                    color = colors.ink
                                )
                            }
                        }
                    }
                }

                DetailTab.SUMMARIES -> {
                    item {
                        InkCard(emphasized = true, contentPadding = 14.dp) {
                            Text(
                                text = "GENERAR RESUMEN LOCAL (GGUF)",
                                style = InkTheme.typography.sectionHeader
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(promptTemplates, key = { it.id }) { tpl ->
                                    InkFilterChip(
                                        label = tpl.name,
                                        selected = selectedPromptId == tpl.id,
                                        onClick = { selectedPromptId = tpl.id }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            val chosen = promptTemplates.firstOrNull { it.id == selectedPromptId }
                            if (chosen != null) {
                                Text(
                                    text = chosen.description,
                                    style = InkTheme.typography.caption
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                            }
                            InkPrimaryButton(
                                text = "Generar resumen",
                                icon = Icons.Rounded.AutoAwesome,
                                enabled = !aiProgress.isRunning && chosen != null && segments.isNotEmpty(),
                                onClick = {
                                    chosen?.let { viewModel.summarizeRecording(rec.id, it) }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("detail_generate_summary_button")
                            )
                            if (segments.isEmpty()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Transcribe la grabación primero para aplicar plantillas sobre el texto.",
                                    style = InkTheme.typography.caption,
                                    color = colors.inkMuted
                                )
                            }
                        }
                    }

                    if (summaries.isEmpty()) {
                        item {
                            InkEmptyState(
                                icon = Icons.Rounded.AutoAwesome,
                                title = "Sin resúmenes guardados",
                                subtitle = "Puedes aplicar distintas plantillas de prompts y guardar múltiples resúmenes por grabación."
                            )
                        }
                    } else {
                        items(summaries, key = { it.id }) { summary ->
                            SummaryCard(
                                summary = summary,
                                onCopy = {
                                    copyToClipboard(context, summary.promptNameSnapshot, summary.contentMarkdown)
                                },
                                onDelete = { viewModel.deleteSummary(summary.id) }
                            )
                        }
                    }
                }
            }
        }

        // Bottom Export & Copy All Bar
        InkBottomActionBar {
            InkOutlinedButton(
                text = "Copiar todo",
                icon = Icons.Rounded.ContentCopy,
                onClick = {
                    val md = viewModel.buildMarkdown(rec, segments, summaries)
                    copyToClipboard(context, rec.title, md)
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("detail_copy_all_button")
            )
            InkPrimaryButton(
                text = if (isExportingWav) "Exportando WAV…" else "Exportar",
                icon = Icons.Rounded.Download,
                enabled = !isExportingWav,
                onClick = { showExportSheet = true },
                modifier = Modifier
                    .weight(1f)
                    .testTag("detail_export_button")
            )
        }
    }

    // Export Options Sheet (.wav or .md)
    if (showExportSheet) {
        val safeBase = rec.title.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "DOCRecorder" }
        InkModalBottomSheet(
            title = "Exportar grabación",
            onDismissRequest = { showExportSheet = false }
        ) {
            InkListRow(
                title = "Exportar audio (.wav)",
                subtitle = if (rec.filePath.endsWith(".wav", ignoreCase = true)) {
                    "Copia directa sin pérdida (${rec.sampleRate} Hz · ${if (rec.channels == 2) "Estéreo" else "Mono"})"
                } else {
                    "Convierte el audio a WAV PCM 16-bit estándar en local"
                },
                leadingIcon = Icons.Rounded.AudioFile,
                horizontalPadding = 4.dp,
                onClick = {
                    showExportSheet = false
                    exportWavLauncher.launch("$safeBase.wav")
                },
                modifier = Modifier.testTag("detail_export_wav_option")
            )
            InkListRow(
                title = "Exportar documento (.md)",
                subtitle = "Ficha técnica, transcripción con tiempos y resúmenes en Markdown",
                leadingIcon = Icons.Rounded.Description,
                horizontalPadding = 4.dp,
                onClick = {
                    showExportSheet = false
                    exportMdLauncher.launch("$safeBase.md")
                },
                modifier = Modifier.testTag("detail_export_md_option")
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    // Rename Dialog
    if (showRenameDialog) {
        var titleDraft by remember(rec.title) { mutableStateOf(rec.title) }
        InkDialog(
            title = "Renombrar grabación",
            onDismissRequest = { showRenameDialog = false },
            dismissText = "Cancelar",
            confirmText = "Guardar",
            onConfirm = {
                viewModel.renameRecording(rec.id, titleDraft)
                showRenameDialog = false
            }
        ) {
            InkTextField(
                value = titleDraft,
                onValueChange = { titleDraft = it },
                label = "Título"
            )
        }
    }

    // Delete Confirmation Dialog
    if (showDeleteDialog) {
        InkDialog(
            title = "Eliminar grabación",
            onDismissRequest = { showDeleteDialog = false },
            dismissText = "Cancelar",
            confirmText = "Eliminar",
            onConfirm = {
                showDeleteDialog = false
                viewModel.deleteRecording(rec.id)
                onBack()
            }
        ) {
            Text(
                text = "Se eliminarán el archivo de audio local, la transcripción y todos los resúmenes asociados.",
                style = InkTheme.typography.body
            )
        }
    }

    // Edit Transcript Segment Dialog
    editingSegment?.let { seg ->
        var textDraft by remember(seg.id) { mutableStateOf(seg.text) }
        InkDialog(
            title = "Editar segmento [${DocRecorderRepository.formatTimestampMs(seg.startMs)}]",
            onDismissRequest = { editingSegment = null },
            dismissText = "Cancelar",
            confirmText = "Guardar",
            onConfirm = {
                viewModel.updateTranscriptSegment(seg.copy(text = textDraft.trim()))
                editingSegment = null
            }
        ) {
            InkTextField(
                value = textDraft,
                onValueChange = { textDraft = it },
                label = "Texto transcrito",
                singleLine = false,
                minLines = 3,
                maxLines = 8
            )
        }
    }
}

@Composable
private fun AudioPlayerCard(
    recording: RecordingEntity,
    playbackState: PlaybackState,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit
) {
    val colors = InkTheme.colors
    val isThisActive = playbackState.activeRecordingId == recording.id
    val isPlaying = isThisActive && playbackState.isPlaying
    val durationMs = if (isThisActive && playbackState.durationMs > 0L) playbackState.durationMs else recording.durationMs
    val positionMs = if (isThisActive) playbackState.positionMs else 0L

    InkCard(emphasized = true, contentPadding = 16.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            InkIconButton(
                icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "Pausar reproducción" else "Reproducir audio",
                inverted = true,
                onClick = onTogglePlay,
                modifier = Modifier.testTag("detail_play_pause_button")
            )
            Column(modifier = Modifier.weight(1f)) {
                Slider(
                    value = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                    onValueChange = { frac -> onSeek((frac * durationMs).toLong()) },
                    enabled = isThisActive,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.ink,
                        activeTrackColor = colors.ink,
                        inactiveTrackColor = colors.hairline
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = DocRecorderRepository.formatDurationMs(positionMs),
                        style = InkTheme.typography.caption.copy(fontFamily = DocFonts.Mono)
                    )
                    Text(
                        text = DocRecorderRepository.formatDurationMs(durationMs),
                        style = InkTheme.typography.caption.copy(fontFamily = DocFonts.Mono)
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioMetadataCard(
    recording: RecordingEntity,
    isExportingWav: Boolean,
    canCompress: Boolean,
    onExportWav: () -> Unit,
    onCompressToM4a: () -> Unit
) {
    val format = AudioFormatProfile.fromNameOrDefault(recording.audioFormat)
    val dateStr = SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault())
        .format(Date(recording.createdAt))

    InkCard(contentPadding = 14.dp) {
        InkSectionHeader(title = "Ficha técnica", horizontalPadding = 0.dp)
        MetaRow("Fecha", dateStr)
        MetaRow("Formato", format.displayName)
        MetaRow("Muestreo", "${recording.sampleRate} Hz · ${if (recording.channels == 2) "Estéreo" else "Mono"}")
        MetaRow("AudioSource", recording.audioSource)
        MetaRow("Micrófono", recording.inputDeviceName)
        MetaRow("Peso en disco", DocRecorderRepository.formatFileSize(recording.fileSizeBytes))
        if (!recording.transcriptionModelUsed.isNullOrBlank()) {
            MetaRow("Modelo ASR", recording.transcriptionModelUsed)
        }
        Spacer(modifier = Modifier.height(12.dp))
        InkPrimaryButton(
            text = if (isExportingWav) "Exportando WAV…" else "Exportar audio (.wav)",
            icon = Icons.Rounded.AudioFile,
            enabled = !isExportingWav,
            onClick = onExportWav,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("detail_audio_export_wav_button")
        )
        if (canCompress) {
            Spacer(modifier = Modifier.height(8.dp))
            InkOutlinedButton(
                text = "Comprimir WAV → M4A (AAC)",
                icon = Icons.Rounded.Compress,
                onClick = onCompressToM4a,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = InkTheme.typography.subtitle)
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = InkTheme.typography.body.copy(fontFamily = DocFonts.Mono),
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun SummaryCard(
    summary: SummaryEntity,
    onCopy: () -> Unit,
    onDelete: () -> Unit
) {
    val dateStr = SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault()).format(Date(summary.createdAt))
    InkCard(contentPadding = 14.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = summary.promptNameSnapshot,
                    style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold)
                )
                val tps = if (summary.tokensPerSec > 0.1f) {
                    String.format(Locale.US, " · %.1f tok/s", summary.tokensPerSec)
                } else ""
                Text(
                    text = "${summary.modelNameUsed} · $dateStr$tps",
                    style = InkTheme.typography.caption.copy(fontFamily = DocFonts.Mono)
                )
            }
            Row {
                InkIconButton(
                    icon = Icons.Rounded.ContentCopy,
                    contentDescription = "Copiar resumen",
                    bordered = false,
                    onClick = onCopy
                )
                InkIconButton(
                    icon = Icons.Rounded.DeleteOutline,
                    contentDescription = "Eliminar resumen",
                    bordered = false,
                    onClick = onDelete
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        InkDashedDivider(alpha = 0.5f)
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = summary.contentMarkdown, style = InkTheme.typography.body)
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copiado al portapapeles", Toast.LENGTH_SHORT).show()
}
