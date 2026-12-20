package com.example.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MicExternalOn
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.prefs.UserPreferences
import com.example.designsystem.DocFontChoice
import com.example.designsystem.DocFonts
import com.example.designsystem.InkBadge
import com.example.designsystem.InkCard
import com.example.designsystem.InkDialog
import com.example.designsystem.InkListRow
import com.example.designsystem.InkModalBottomSheet
import com.example.designsystem.InkOutlinedButton
import com.example.designsystem.InkPageHeader
import com.example.designsystem.InkPrimaryButton
import com.example.designsystem.InkSectionHeader
import com.example.designsystem.InkSelectRow
import com.example.designsystem.InkShapeStyle
import com.example.designsystem.InkSwitchRow
import com.example.designsystem.InkTextField
import com.example.designsystem.InkTheme
import com.example.domain.AudioFormatProfile
import com.example.domain.AudioSourceProfile
import com.example.domain.RecordingModePreset
import com.example.domain.ThemeMode
import com.example.updater.UpdateStatus

@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    asrModelCount: Int,
    llmModelCount: Int,
    promptCount: Int,
    updateStatus: UpdateStatus,
    onApplyRecordingMode: (RecordingModePreset) -> Unit,
    onSelectFormat: (AudioFormatProfile) -> Unit,
    onSelectAudioSource: (AudioSourceProfile) -> Unit,
    onToggleCompressAfterTranscribe: (Boolean) -> Unit,
    onToggleExpertMode: (Boolean) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onToggleStrictOffline: (Boolean) -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectShape: (InkShapeStyle) -> Unit,
    onSelectFont: (DocFontChoice) -> Unit,
    onSaveGitHubRepo: (String, String) -> Unit,
    onCheckUpdates: () -> Unit,
    onOpenModelsManager: () -> Unit,
    onOpenPromptsManager: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = InkTheme.colors
    val spacing = InkTheme.spacing

    var showModeSheet by remember { mutableStateOf(false) }
    var showFormatSheet by remember { mutableStateOf(false) }
    var showSourceSheet by remember { mutableStateOf(false) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var showShapeSheet by remember { mutableStateOf(false) }
    var showFontSheet by remember { mutableStateOf(false) }
    var showRepoDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        InkPageHeader(title = "Ajustes")

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item {
                InkSectionHeader(title = "Grabación y calidad")
                InkSelectRow(
                    title = "Modo de grabación",
                    subtitle = preferences.activeRecordingMode.shortSummary,
                    leadingIcon = Icons.Rounded.RecordVoiceOver,
                    value = preferences.activeRecordingMode.title,
                    onClick = { showModeSheet = true },
                    modifier = Modifier.testTag("settings_mode_row")
                )
                InkSelectRow(
                    title = "Formato y calidad",
                    subtitle = "${preferences.formatProfile.recommendationBadge} · ${preferences.formatProfile.estimatedSize30Min}",
                    leadingIcon = Icons.Rounded.GraphicEq,
                    value = preferences.formatProfile.shortBadge,
                    onClick = { showFormatSheet = true },
                    modifier = Modifier.testTag("settings_format_row")
                )
                InkSwitchRow(
                    title = "Comprimir audio tras transcribir",
                    subtitle = "Graba en WAV maestro y convierte a M4A (AAC) al acabar la transcripción borrando el WAV temporal",
                    leadingIcon = Icons.Rounded.Compress,
                    checked = preferences.compressAfterTranscribe,
                    onCheckedChange = onToggleCompressAfterTranscribe,
                    modifier = Modifier.testTag("settings_compress_switch")
                )
                InkSwitchRow(
                    title = "Modo experto",
                    subtitle = "Muestra AudioSource manual, frecuencia exacta de filtro (Hz) y ajustes avanzados del LLM",
                    leadingIcon = Icons.Rounded.Tune,
                    checked = preferences.expertMode,
                    onCheckedChange = onToggleExpertMode,
                    modifier = Modifier.testTag("settings_expert_mode_switch")
                )
                if (preferences.expertMode) {
                    InkSelectRow(
                        title = "Perfil AudioSource",
                        subtitle = preferences.audioSourceProfile.description,
                        leadingIcon = Icons.Rounded.MicExternalOn,
                        value = preferences.audioSourceProfile.name,
                        onClick = { showSourceSheet = true },
                        modifier = Modifier.testTag("settings_audio_source_row")
                    )
                }
            }

            item {
                InkSectionHeader(title = "Modelos de IA local")
                InkSelectRow(
                    title = "Gestionar modelos ASR y LLM",
                    subtitle = "Descargar Parakeet / Whisper / Gemma o importar .gguf locales",
                    leadingIcon = Icons.Rounded.Memory,
                    value = "$asrModelCount ASR · $llmModelCount LLM",
                    onClick = onOpenModelsManager,
                    modifier = Modifier.testTag("settings_models_row")
                )
                InkSelectRow(
                    title = "Plantillas de prompts",
                    subtitle = "Crear, editar, duplicar o eliminar prompts de resumen",
                    leadingIcon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                    value = "$promptCount plantillas",
                    onClick = onOpenPromptsManager,
                    modifier = Modifier.testTag("settings_prompts_row")
                )
            }

            item {
                InkSectionHeader(title = "Notificaciones y privacidad")
                InkSwitchRow(
                    title = "Progreso en notificaciones",
                    subtitle = "Muestra porcentaje, tok/s y aviso al terminar transcripciones o resúmenes",
                    leadingIcon = Icons.Rounded.NotificationsActive,
                    checked = preferences.showProgressNotifications,
                    onCheckedChange = onToggleNotifications,
                    modifier = Modifier.testTag("settings_notifications_switch")
                )
                InkSwitchRow(
                    title = "Modo estrictamente offline",
                    subtitle = "Bloquea descargas de HuggingFace y comprobación de GitHub Releases",
                    leadingIcon = Icons.Rounded.Security,
                    checked = preferences.strictOfflineMode,
                    onCheckedChange = onToggleStrictOffline,
                    modifier = Modifier.testTag("settings_offline_switch")
                )
            }

            item {
                InkSectionHeader(title = "Apariencia Ink")
                InkSelectRow(
                    title = "Tema monocromático",
                    leadingIcon = Icons.Rounded.Palette,
                    value = preferences.themeMode.label,
                    onClick = { showThemeSheet = true }
                )
                InkSelectRow(
                    title = "Geometría de bordes",
                    leadingIcon = Icons.Rounded.AutoAwesome,
                    value = preferences.shapeStyle.name,
                    onClick = { showShapeSheet = true }
                )
                InkSelectRow(
                    title = "Tipografía principal",
                    value = preferences.fontChoice.label,
                    onClick = { showFontSheet = true }
                )
            }

            item {
                InkSectionHeader(title = "Versión y actualizaciones")
                InkCard(
                    modifier = Modifier.padding(horizontal = spacing.screenHorizontal, vertical = 8.dp),
                    contentPadding = 14.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "DOCRecorder",
                                style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                                style = InkTheme.typography.body.copy(fontFamily = DocFonts.Mono),
                                color = colors.inkSecondary,
                                modifier = Modifier.testTag("settings_version_text")
                            )
                        }
                        InkBadge(text = "LATEST", inverted = false)
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    val repoLabel = if (preferences.githubOwner.isBlank()) {
                        "Rolling Release: se configura sola al compilar en GitHub Actions"
                    } else {
                        "Rolling Release automática (tag latest) · ${preferences.githubOwner}/${preferences.githubRepo}"
                    }
                    Text(
                        text = repoLabel,
                        style = InkTheme.typography.caption.copy(fontFamily = DocFonts.Mono)
                    )

                    val statusLine = when (updateStatus) {
                        is UpdateStatus.Idle -> null
                        is UpdateStatus.Checking -> "Consultando version.json en GitHub…"
                        is UpdateStatus.UpToDate -> "Estás en la versión más reciente."
                        is UpdateStatus.UpdateAvailable -> "Nueva versión v${updateStatus.remote.versionName} disponible."
                        is UpdateStatus.Downloading -> "Descargando APK (${updateStatus.percent}%)…"
                        is UpdateStatus.ReadyToInstall -> "APK listo para instalar."
                        is UpdateStatus.Error -> updateStatus.message
                    }
                    if (statusLine != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = statusLine,
                            style = InkTheme.typography.subtitle,
                            color = if (updateStatus is UpdateStatus.Error) colors.error else colors.ink
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InkPrimaryButton(
                            text = "Buscar actualizaciones",
                            icon = Icons.Rounded.SystemUpdate,
                            enabled = !preferences.strictOfflineMode && updateStatus !is UpdateStatus.Checking,
                            onClick = onCheckUpdates,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("settings_check_updates_button")
                        )
                        if (preferences.expertMode || preferences.githubOwner.isBlank()) {
                            InkOutlinedButton(
                                text = "Repo",
                                onClick = { showRepoDialog = true },
                                modifier = Modifier.testTag("settings_repo_button")
                            )
                        }
                    }
                }
            }
        }
    }

    if (showModeSheet) {
        InkModalBottomSheet(
            title = "Modo de grabación",
            onDismissRequest = { showModeSheet = false }
        ) {
            RecordingModePreset.entries.forEach { preset ->
                val selected = preset == preferences.activeRecordingMode
                InkCard(
                    modifier = Modifier.padding(vertical = 4.dp),
                    inverted = selected,
                    emphasized = selected,
                    contentPadding = 12.dp,
                    onClick = {
                        onApplyRecordingMode(preset)
                        showModeSheet = false
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = preset.title,
                            style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold),
                            color = if (selected) colors.paper else colors.ink,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        InkBadge(text = preset.badge, inverted = !selected)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = preset.detailedExplanation,
                        style = InkTheme.typography.subtitle,
                        color = if (selected) colors.paper.copy(alpha = 0.9f) else colors.inkSecondary
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showFormatSheet) {
        InkModalBottomSheet(
            title = "Formato y calidad de audio",
            onDismissRequest = { showFormatSheet = false }
        ) {
            AudioFormatProfile.entries.forEach { profile ->
                val selected = profile == preferences.formatProfile
                InkCard(
                    modifier = Modifier.padding(vertical = 4.dp),
                    inverted = selected,
                    emphasized = selected,
                    contentPadding = 12.dp,
                    onClick = {
                        onSelectFormat(profile)
                        showFormatSheet = false
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = profile.displayName,
                            style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold),
                            color = if (selected) colors.paper else colors.ink,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = profile.estimatedSize30Min,
                            style = InkTheme.typography.caption.copy(fontFamily = DocFonts.Mono),
                            color = if (selected) colors.paper.copy(alpha = 0.85f) else colors.inkMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "[${profile.recommendationBadge}] ${profile.description}",
                        style = InkTheme.typography.subtitle,
                        color = if (selected) colors.paper.copy(alpha = 0.9f) else colors.inkSecondary
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showSourceSheet) {
        InkModalBottomSheet(
            title = "Perfil AudioSource",
            onDismissRequest = { showSourceSheet = false }
        ) {
            AudioSourceProfile.entries.forEach { source ->
                val selected = source == preferences.audioSourceProfile
                InkListRow(
                    title = source.displayName,
                    subtitle = source.description + if (source.oemOftenForcesMono) " (Suele operar en Mono)" else "",
                    horizontalPadding = 4.dp,
                    accentBar = selected,
                    onClick = {
                        onSelectAudioSource(source)
                        showSourceSheet = false
                    },
                    trailing = {
                        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.ink)
                    }
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    if (showThemeSheet) {
        InkModalBottomSheet(
            title = "Tema Ink",
            onDismissRequest = { showThemeSheet = false }
        ) {
            ThemeMode.entries.forEach { mode ->
                InkListRow(
                    title = mode.label,
                    horizontalPadding = 4.dp,
                    accentBar = mode == preferences.themeMode,
                    onClick = {
                        onSelectTheme(mode)
                        showThemeSheet = false
                    },
                    trailing = {
                        if (mode == preferences.themeMode) Icon(Icons.Rounded.Check, contentDescription = null)
                    }
                )
            }
        }
    }

    if (showShapeSheet) {
        InkModalBottomSheet(
            title = "Geometría de bordes",
            onDismissRequest = { showShapeSheet = false }
        ) {
            InkShapeStyle.entries.forEach { style ->
                InkListRow(
                    title = style.name,
                    horizontalPadding = 4.dp,
                    accentBar = style == preferences.shapeStyle,
                    onClick = {
                        onSelectShape(style)
                        showShapeSheet = false
                    },
                    trailing = {
                        if (style == preferences.shapeStyle) Icon(Icons.Rounded.Check, contentDescription = null)
                    }
                )
            }
        }
    }

    if (showFontSheet) {
        InkModalBottomSheet(
            title = "Tipografía",
            onDismissRequest = { showFontSheet = false }
        ) {
            DocFontChoice.entries.forEach { choice ->
                InkListRow(
                    title = choice.label,
                    horizontalPadding = 4.dp,
                    accentBar = choice == preferences.fontChoice,
                    onClick = {
                        onSelectFont(choice)
                        showFontSheet = false
                    },
                    trailing = {
                        if (choice == preferences.fontChoice) Icon(Icons.Rounded.Check, contentDescription = null)
                    }
                )
            }
        }
    }

    if (showRepoDialog) {
        var ownerDraft by remember(preferences.githubOwner) { mutableStateOf(preferences.githubOwner) }
        var repoDraft by remember(preferences.githubRepo) { mutableStateOf(preferences.githubRepo) }
        InkDialog(
            title = "Repositorio GitHub Releases",
            onDismissRequest = { showRepoDialog = false },
            dismissText = "Cancelar",
            confirmText = "Guardar",
            onConfirm = {
                onSaveGitHubRepo(ownerDraft, repoDraft)
                showRepoDialog = false
            }
        ) {
            InkTextField(
                value = ownerDraft,
                onValueChange = { ownerDraft = it },
                label = "Usuario / Organización",
                placeholder = "ej. tu-usuario"
            )
            Spacer(modifier = Modifier.height(10.dp))
            InkTextField(
                value = repoDraft,
                onValueChange = { repoDraft = it },
                label = "Repositorio",
                placeholder = "DOCRecorder"
            )
        }
    }
}
