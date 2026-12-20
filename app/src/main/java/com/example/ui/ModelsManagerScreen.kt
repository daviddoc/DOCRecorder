package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ai.CuratedModelPreset
import com.example.data.local.LocalModelEntity
import com.example.data.prefs.UserPreferences
import com.example.data.repository.DocRecorderRepository
import com.example.designsystem.DocFonts
import com.example.designsystem.InkBadge
import com.example.designsystem.InkCard
import com.example.designsystem.InkDialog
import com.example.designsystem.InkIconButton
import com.example.designsystem.InkOutlinedButton
import com.example.designsystem.InkPageHeader
import com.example.designsystem.InkPrimaryButton
import com.example.designsystem.InkSectionHeader
import com.example.designsystem.InkTextField
import com.example.designsystem.InkTheme
import com.example.domain.ModelType
import java.util.Locale

@Composable
fun ModelsManagerScreen(
    preferences: UserPreferences,
    asrModels: List<LocalModelEntity>,
    llmModels: List<LocalModelEntity>,
    curatedCatalog: List<CuratedModelPreset>,
    transferState: ModelTransferState,
    isSherpaNativeBundled: Boolean,
    isLlamaNativeBundled: Boolean,
    onImportUri: (android.net.Uri, ModelType) -> Unit,
    onDownloadCurated: (CuratedModelPreset) -> Unit,
    onDownloadCustomUrl: (String, String, String, ModelType) -> Unit,
    onCancelTransfer: () -> Unit,
    onClearTransferMessage: () -> Unit,
    onActivateModel: (LocalModelEntity) -> Unit,
    onDeleteModel: (Long) -> Unit,
    onUpdateLlmParams: (Int, Int, Float) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val colors = InkTheme.colors
    val spacing = InkTheme.spacing
    var pendingImportType by remember { mutableStateOf(ModelType.LLM_GGUF) }
    var showCustomUrlDialog by remember { mutableStateOf(false) }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportUri(uri, pendingImportType)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        InkPageHeader(
            title = "Modelos de IA Local",
            onBackClick = onBack
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Native engine diagnostic badge card
            item {
                InkCard(
                    modifier = Modifier.padding(horizontal = spacing.screenHorizontal),
                    contentPadding = 12.dp
                ) {
                    Text(
                        text = "MOTORES DE IA INTEGRADOS",
                        style = InkTheme.typography.sectionHeader
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InkBadge(
                            text = if (isSherpaNativeBundled) "VOZ (SHERPA) LISTO" else "VOZ: COMPILACIÓN RELEASE",
                            inverted = isSherpaNativeBundled
                        )
                        InkBadge(
                            text = if (isLlamaNativeBundled) "RESUMEN (LLAMA) LISTO" else "RESUMEN: COMPILACIÓN RELEASE",
                            inverted = isLlamaNativeBundled
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (isSherpaNativeBundled && isLlamaNativeBundled) {
                            "Ambos motores locales están listos. Solo descarga o importa un modelo abajo para empezar."
                        } else {
                            "Los motores locales se empaquetan automáticamente en la APK de GitHub Actions. Aislamiento de RAM activo."
                        },
                        style = InkTheme.typography.caption
                    )
                }
            }

            // Active Transfer Progress / Notice
            if (transferState.isActive || !transferState.message.isNullOrBlank()) {
                item {
                    InkCard(
                        modifier = Modifier.padding(horizontal = spacing.screenHorizontal),
                        emphasized = true,
                        contentPadding = 12.dp
                    ) {
                        if (transferState.isActive) {
                            Text(text = transferState.label, style = InkTheme.typography.title)
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { transferState.percent / 100f },
                                modifier = Modifier.fillMaxWidth(),
                                color = colors.ink,
                                trackColor = colors.hairline
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            InkOutlinedButton(text = "Cancelar", onClick = onCancelTransfer)
                        } else if (!transferState.message.isNullOrBlank()) {
                            Text(
                                text = transferState.message,
                                style = InkTheme.typography.subtitle,
                                color = if (transferState.isError) colors.error else colors.ink
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            InkOutlinedButton(text = "Cerrar aviso", onClick = onClearTransferMessage)
                        }
                    }
                }
            }

            // Import via SAF Section
            item {
                InkSectionHeader(title = "Importar desde almacenamiento")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.screenHorizontal),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InkOutlinedButton(
                        text = "Importar ASR",
                        icon = Icons.Rounded.FolderOpen,
                        onClick = {
                            pendingImportType = ModelType.ASR_SHERPA_PARAKEET
                            safLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("models_import_asr_button")
                    )
                    InkPrimaryButton(
                        text = "Importar .gguf",
                        icon = Icons.Rounded.FolderOpen,
                        onClick = {
                            pendingImportType = ModelType.LLM_GGUF
                            safLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("models_import_gguf_button")
                    )
                }
            }

            // Installed ASR Models
            item { InkSectionHeader(title = "Modelos de transcripción (ASR)") }
            if (asrModels.isEmpty()) {
                item {
                    Text(
                        text = "Ningún modelo ASR instalado todavía. Descarga Parakeet TDT o Whisper abajo.",
                        style = InkTheme.typography.subtitle,
                        modifier = Modifier.padding(horizontal = spacing.screenHorizontal)
                    )
                }
            } else {
                items(asrModels, key = { it.id }) { model ->
                    InstalledModelCard(
                        model = model,
                        onActivate = { onActivateModel(model) },
                        onDelete = { onDeleteModel(model.id) },
                        modifier = Modifier.padding(horizontal = spacing.screenHorizontal)
                    )
                }
            }

            // Installed LLM Models
            item { InkSectionHeader(title = "Modelos de resumen (.gguf)") }
            if (llmModels.isEmpty()) {
                item {
                    Text(
                        text = "Ningún modelo GGUF instalado todavía. Descarga Gemma/Qwen o importa uno tuyo.",
                        style = InkTheme.typography.subtitle,
                        modifier = Modifier.padding(horizontal = spacing.screenHorizontal)
                    )
                }
            } else {
                items(llmModels, key = { it.id }) { model ->
                    InstalledModelCard(
                        model = model,
                        onActivate = { onActivateModel(model) },
                        onDelete = { onDeleteModel(model.id) },
                        modifier = Modifier.padding(horizontal = spacing.screenHorizontal)
                    )
                }
            }

            // LLM Inference Parameters (Full sliders in Expert Mode, clean summary otherwise)
            item {
                InkSectionHeader(title = "Rendimiento LLM")
                InkCard(
                    modifier = Modifier.padding(horizontal = spacing.screenHorizontal),
                    contentPadding = 14.dp
                ) {
                    if (!preferences.expertMode) {
                        Text(
                            text = "Ajuste automático optimizado para Snapdragon",
                            style = InkTheme.typography.title.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${preferences.llmThreads} hilos · ${preferences.llmContextSize} ctx · temp ${String.format(Locale.US, "%.2f", preferences.llmTemperature)}",
                            style = InkTheme.typography.caption.copy(fontFamily = DocFonts.Mono)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Activa «Modo experto» en Ajustes si deseas ajustar hilos, contexto o temperatura manualmente.",
                            style = InkTheme.typography.caption
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Hilos de CPU",
                                style = InkTheme.typography.title,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "${preferences.llmThreads}",
                                style = InkTheme.typography.body.copy(fontFamily = DocFonts.Mono),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Slider(
                            value = preferences.llmThreads.toFloat(),
                            onValueChange = { onUpdateLlmParams(it.toInt(), preferences.llmContextSize, preferences.llmTemperature) },
                            valueRange = 1f..8f,
                            steps = 6,
                            colors = SliderDefaults.colors(thumbColor = colors.ink, activeTrackColor = colors.ink, inactiveTrackColor = colors.hairline)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Contexto (n_ctx)",
                                style = InkTheme.typography.title,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "${preferences.llmContextSize} tok",
                                style = InkTheme.typography.body.copy(fontFamily = DocFonts.Mono),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Slider(
                            value = preferences.llmContextSize.toFloat(),
                            onValueChange = {
                                val snapped = ((it / 1024).toInt() * 1024).coerceIn(2048, 16384)
                                onUpdateLlmParams(preferences.llmThreads, snapped, preferences.llmTemperature)
                            },
                            valueRange = 2048f..16384f,
                            steps = 6,
                            colors = SliderDefaults.colors(thumbColor = colors.ink, activeTrackColor = colors.ink, inactiveTrackColor = colors.hairline)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Temperatura",
                                style = InkTheme.typography.title,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = String.format(Locale.US, "%.2f", preferences.llmTemperature),
                                style = InkTheme.typography.body.copy(fontFamily = DocFonts.Mono),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Slider(
                            value = preferences.llmTemperature,
                            onValueChange = { onUpdateLlmParams(preferences.llmThreads, preferences.llmContextSize, it) },
                            valueRange = 0f..1.2f,
                            colors = SliderDefaults.colors(thumbColor = colors.ink, activeTrackColor = colors.ink, inactiveTrackColor = colors.hairline)
                        )
                    }
                }
            }

            // Curated HuggingFace Catalog (1-tap direct download)
            item {
                InkSectionHeader(title = "Descargar modelos listos (HuggingFace)")
                if (preferences.strictOfflineMode) {
                    Text(
                        text = "Modo estrictamente offline activo: desactívalo en Ajustes para descargar modelos directamente.",
                        style = InkTheme.typography.caption,
                        modifier = Modifier.padding(horizontal = spacing.screenHorizontal, vertical = 4.dp)
                    )
                }
            }
            items(curatedCatalog, key = { it.id }) { preset ->
                InkCard(
                    modifier = Modifier.padding(horizontal = spacing.screenHorizontal),
                    contentPadding = 12.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                InkBadge(text = preset.type.engineBadge, inverted = true)
                                Text(
                                    text = preset.estimatedSizeLabel,
                                    style = InkTheme.typography.caption.copy(fontFamily = DocFonts.Mono)
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = preset.displayName,
                                style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(text = preset.description, style = InkTheme.typography.caption)
                        }
                        InkIconButton(
                            icon = Icons.Rounded.CloudDownload,
                            contentDescription = "Descargar ${preset.displayName}",
                            enabled = !preferences.strictOfflineMode && !transferState.isActive,
                            onClick = { onDownloadCurated(preset) }
                        )
                    }
                }
            }

            item {
                InkOutlinedButton(
                    text = "Descargar desde URL de HuggingFace",
                    icon = Icons.Rounded.CloudDownload,
                    enabled = !preferences.strictOfflineMode && !transferState.isActive,
                    onClick = { showCustomUrlDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = spacing.screenHorizontal, vertical = 6.dp)
                )
            }
        }
    }

    if (showCustomUrlDialog) {
        var nameDraft by remember { mutableStateOf("") }
        var urlDraft by remember { mutableStateOf("https://huggingface.co/") }
        var isAsr by remember { mutableStateOf(false) }

        InkDialog(
            title = "Descargar URL personalizada",
            onDismissRequest = { showCustomUrlDialog = false },
            dismissText = "Cancelar",
            confirmText = "Descargar",
            onConfirm = {
                val fn = urlDraft.substringAfterLast('/').ifBlank { "modelo.gguf" }
                onDownloadCustomUrl(
                    nameDraft.ifBlank { fn },
                    urlDraft.trim(),
                    fn,
                    if (isAsr) ModelType.ASR_SHERPA_PARAKEET else ModelType.LLM_GGUF
                )
                showCustomUrlDialog = false
            }
        ) {
            InkTextField(
                value = nameDraft,
                onValueChange = { nameDraft = it },
                label = "Nombre visible",
                placeholder = "ej. Gemma 3 4B Q4"
            )
            Spacer(modifier = Modifier.height(10.dp))
            InkTextField(
                value = urlDraft,
                onValueChange = { urlDraft = it },
                label = "URL directa (.gguf / .onnx)",
                singleLine = false,
                minLines = 2
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InkOutlinedButton(
                    text = if (!isAsr) "• LLM (.gguf)" else "LLM (.gguf)",
                    onClick = { isAsr = false },
                    modifier = Modifier.weight(1f)
                )
                InkOutlinedButton(
                    text = if (isAsr) "• ASR (ONNX)" else "ASR (ONNX)",
                    onClick = { isAsr = true },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun InstalledModelCard(
    model: LocalModelEntity,
    onActivate: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val type = ModelType.fromNameOrDefault(model.type)
    InkCard(
        modifier = modifier,
        emphasized = model.isActive,
        contentPadding = 12.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    InkBadge(text = type.engineBadge, inverted = model.isActive)
                    Text(
                        text = DocRecorderRepository.formatFileSize(model.sizeBytes),
                        style = InkTheme.typography.caption.copy(fontFamily = DocFonts.Mono)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = model.displayName,
                    style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold)
                )
                if (!model.ggufInfo.isNullOrBlank()) {
                    Text(text = model.ggufInfo, style = InkTheme.typography.caption)
                }
            }
            Row {
                InkIconButton(
                    icon = if (model.isActive) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (model.isActive) "Modelo activo" else "Activar modelo",
                    bordered = false,
                    onClick = onActivate
                )
                InkIconButton(
                    icon = Icons.Rounded.DeleteOutline,
                    contentDescription = "Eliminar modelo",
                    bordered = false,
                    onClick = onDelete
                )
            }
        }
    }
}
