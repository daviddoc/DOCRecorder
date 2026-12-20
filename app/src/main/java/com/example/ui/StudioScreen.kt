package com.example.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.HeadsetMic
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.RecorderState
import com.example.audio.RecordingPhase
import com.example.data.prefs.UserPreferences
import com.example.designsystem.DocFonts
import com.example.designsystem.InkBadge
import com.example.designsystem.InkCard
import com.example.designsystem.InkDashedDivider
import com.example.designsystem.InkDialog
import com.example.designsystem.InkIconButton
import com.example.designsystem.InkModalBottomSheet
import com.example.designsystem.InkOutlinedButton
import com.example.designsystem.InkPageHeader
import com.example.designsystem.InkPrimaryButton
import com.example.designsystem.InkSwitchRow
import com.example.designsystem.InkTheme
import com.example.domain.AudioFormatProfile
import com.example.domain.AudioInputDeviceOption
import com.example.domain.DspConfig
import com.example.domain.RecordingModePreset
import java.util.Locale

@Composable
fun StudioScreen(
    recorderState: RecorderState,
    preferences: UserPreferences,
    availableInputs: List<AudioInputDeviceOption>,
    selectedDeviceId: Int,
    onRequestRecordStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onSelectDevice: (Int) -> Unit,
    onApplyRecordingMode: (RecordingModePreset) -> Unit,
    onSelectFormat: (AudioFormatProfile) -> Unit,
    onUpdateDsp: (DspConfig) -> Unit,
    onMarkModeGuideSeen: () -> Unit,
    onOpenRecording: (Long) -> Unit,
    onDismissSavedBanner: () -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = InkTheme.colors
    val spacing = InkTheme.spacing
    val isRecording = recorderState.phase == RecordingPhase.RECORDING
    val isPaused = recorderState.phase == RecordingPhase.PAUSED
    val isActive = isRecording || isPaused

    val activeDevice = remember(availableInputs, selectedDeviceId) {
        availableInputs.firstOrNull { it.id == selectedDeviceId } ?: AudioInputDeviceOption.AutoDefault
    }

    var showModeSheet by remember { mutableStateOf(false) }
    var showMicSheet by remember { mutableStateOf(false) }
    var showFormatSheet by remember { mutableStateOf(false) }
    var showSoundSheet by remember { mutableStateOf(false) }
    var showModeGuide by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        InkPageHeader(
            title = "DOCRecorder",
            trailing = {
                InkBadge(
                    text = when (recorderState.phase) {
                        RecordingPhase.RECORDING -> "REC"
                        RecordingPhase.PAUSED -> "PAUSA"
                        RecordingPhase.FINALIZING -> "GUARDANDO"
                        RecordingPhase.IDLE -> if (preferences.strictOfflineMode) "OFFLINE" else "LOCAL"
                    },
                    inverted = isRecording
                )
                InkIconButton(
                    icon = Icons.Rounded.Tune,
                    contentDescription = "Ajustes de sonido",
                    onClick = { showSoundSheet = true },
                    modifier = Modifier.testTag("studio_sound_header_button")
                )
            }
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Studio Card: Row 1 = Explained Recording Mode, Row 2 = Physical Microphone
        InkCard(
            modifier = Modifier
                .padding(horizontal = spacing.screenHorizontal)
                .testTag("studio_mode_mic_card"),
            emphasized = isActive,
            contentPadding = 12.dp
        ) {
            // Row 1: Recording Mode Preset
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable(enabled = !isActive) { showModeSheet = true }
                    .testTag("studio_mode_selector_row"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = modeIcon(preferences.activeRecordingMode),
                    contentDescription = null,
                    tint = colors.ink,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = preferences.activeRecordingMode.title,
                            style = InkTheme.typography.title.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        InkBadge(text = preferences.formatProfile.shortBadge, inverted = true)
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = preferences.activeRecordingMode.shortSummary,
                        style = InkTheme.typography.caption,
                        color = colors.inkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!isActive) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Cambiar modo de grabación",
                        tint = colors.inkSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            InkDashedDivider(alpha = 0.45f)
            Spacer(modifier = Modifier.height(8.dp))

            // Row 2: Active Input Microphone
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable(enabled = !isActive) { showMicSheet = true }
                    .testTag("studio_mic_selector_row"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val micIcon = when {
                    activeDevice.isBluetooth -> Icons.Rounded.BluetoothAudio
                    activeDevice.friendlyName.contains("USB", true) -> Icons.Rounded.Usb
                    activeDevice.isExternal -> Icons.Rounded.HeadsetMic
                    else -> Icons.Rounded.Mic
                }
                Icon(
                    imageVector = micIcon,
                    contentDescription = null,
                    tint = colors.ink,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isActive) recorderState.activeDeviceName else activeDevice.friendlyName,
                        style = InkTheme.typography.title.copy(fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val micSub = when {
                        isActive -> "${recorderState.activeSampleRateHz / 1000} kHz · ${if (recorderState.activeChannels == 2) "Estéreo" else "Mono"}"
                        preferences.expertMode -> "${activeDevice.detailLabel} · ${preferences.audioSourceProfile.displayName}"
                        else -> activeDevice.detailLabel
                    }
                    Text(
                        text = micSub,
                        style = InkTheme.typography.caption,
                        color = colors.inkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!isActive) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Cambiar micrófono",
                        tint = colors.inkSecondary
                    )
                }
            }
        }

        // Optional, dismissible first-run 2-step guide helper
        if (!preferences.hasSeenModeGuide && !isActive) {
            Spacer(modifier = Modifier.height(10.dp))
            InkCard(
                modifier = Modifier
                    .padding(horizontal = spacing.screenHorizontal)
                    .testTag("studio_mode_guide_banner"),
                contentPadding = 12.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = colors.ink,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "¿No sabes qué modo elegir?",
                            style = InkTheme.typography.title.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "Responde 2 preguntas rápidas y configuramos audio y micrófono por ti.",
                            style = InkTheme.typography.caption
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InkPrimaryButton(
                        text = "Abrir guía rápida",
                        onClick = { showModeGuide = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("studio_open_guide_button")
                    )
                    InkOutlinedButton(
                        text = "Ocultar",
                        onClick = onMarkModeGuideSeen
                    )
                }
            }
        }

        // Contextual Routing Notice (only when BT or OEM Stereo fallback applies)
        if (!recorderState.routingNotice.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            InkCard(
                modifier = Modifier.padding(horizontal = spacing.screenHorizontal),
                contentPadding = 10.dp
            ) {
                Text(
                    text = recorderState.routingNotice,
                    style = InkTheme.typography.caption,
                    color = colors.inkSecondary
                )
            }
        }

        // Error card if any
        if (!recorderState.errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            InkCard(
                modifier = Modifier.padding(horizontal = spacing.screenHorizontal),
                emphasized = true,
                contentPadding = 12.dp
            ) {
                Text(
                    text = recorderState.errorMessage,
                    style = InkTheme.typography.subtitle,
                    color = colors.error
                )
                Spacer(modifier = Modifier.height(8.dp))
                InkOutlinedButton(text = "Entendido", onClick = onClearError)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Editorial Iosevka Chronometer
        val timerText = formatFullTimer(recorderState.elapsedMs)
        Text(
            text = timerText,
            style = InkTheme.typography.display.copy(
                fontFamily = DocFonts.Mono,
                fontSize = 48.sp,
                letterSpacing = 1.5.sp
            ),
            color = colors.ink,
            modifier = Modifier.testTag("studio_timer_text")
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Telemetry row: dBFS + Active Sound badges
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val dbStr = if (isRecording) String.format(Locale.US, "%.0f dBFS", recorderState.rmsDb) else "LISTO"
            Text(
                text = dbStr,
                style = InkTheme.typography.caption.copy(
                    fontFamily = DocFonts.Mono,
                    fontWeight = FontWeight.Bold
                ),
                color = colors.inkSecondary
            )
            if (preferences.dspConfig.gainDb > 0.5f) {
                InkBadge(text = "+${preferences.dspConfig.gainDb.toInt()} dB", inverted = false)
            }
            if (preferences.dspConfig.highPassEnabled) {
                InkBadge(
                    text = if (preferences.expertMode) "HPF ${preferences.dspConfig.highPassCutoffHz.toInt()} Hz" else "ANTIVIENTO",
                    inverted = false
                )
            }
            if (recorderState.softClipped) {
                InkBadge(
                    text = if (preferences.expertMode) "LIMITER" else "PROTECCIÓN",
                    inverted = true
                )
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        // Monochrome Live Waveform & VU Meter Canvas
        InkWaveformVisualizer(
            bars = recorderState.waveformBars,
            peakLevel = recorderState.peakNormalized,
            isRecording = isRecording,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.screenHorizontal)
                .height(132.dp)
        )

        Spacer(modifier = Modifier.height(28.dp))

        // Studio Transport Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.screenHorizontal),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left button: Live Sound / DSP controls
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                InkIconButton(
                    icon = Icons.Rounded.GraphicEq,
                    contentDescription = "Ajustes de sonido en vivo",
                    bordered = true,
                    inverted = preferences.dspConfig.highPassEnabled || preferences.dspConfig.gainDb > 0.5f,
                    onClick = { showSoundSheet = true },
                    modifier = Modifier.testTag("studio_sound_button")
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (preferences.expertMode) "DSP" else "Sonido",
                    style = InkTheme.typography.caption
                )
            }

            // Center Primary Record / Stop Button (High-Contrast Ink Circle)
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(if (isActive) colors.paper else colors.ink, CircleShape)
                    .border(2.5.dp, colors.ink, CircleShape)
                    .clickable(enabled = recorderState.phase != RecordingPhase.FINALIZING) {
                        if (isActive) onStop() else onRequestRecordStart()
                    }
                    .testTag("record_primary_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isActive) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = if (isActive) "Detener grabación" else "Iniciar grabación",
                    tint = if (isActive) colors.ink else colors.paper,
                    modifier = Modifier.size(36.dp)
                )
            }

            // Right button: Pause / Resume
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                InkIconButton(
                    icon = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = if (isPaused) "Reanudar grabación" else "Pausar grabación",
                    bordered = true,
                    inverted = isPaused,
                    enabled = isActive,
                    onClick = { if (isPaused) onResume() else onPause() },
                    modifier = Modifier.testTag("record_pause_resume_button")
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (isPaused) "Seguir" else "Pausa",
                    style = InkTheme.typography.caption,
                    color = if (isActive) colors.inkSecondary else colors.inkDisabled
                )
            }
        }

        // Quick action banner immediately after saving a recording
        val savedId = recorderState.lastSavedRecordingId
        if (savedId != null && !isActive) {
            Spacer(modifier = Modifier.height(22.dp))
            InkCard(
                modifier = Modifier
                    .padding(horizontal = spacing.screenHorizontal)
                    .testTag("studio_saved_banner"),
                emphasized = true,
                contentPadding = 14.dp
            ) {
                Text(
                    text = "Grabación guardada localmente",
                    style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Ábrela para escuchar, transcribir con Parakeet/Whisper o resumir con tu modelo GGUF.",
                    style = InkTheme.typography.subtitle
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    InkPrimaryButton(
                        text = "Abrir grabación",
                        onClick = {
                            onDismissSavedBanner()
                            onOpenRecording(savedId)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    InkOutlinedButton(
                        text = "Cerrar",
                        onClick = onDismissSavedBanner
                    )
                }
            }
        }
    }

    // Bottom Sheet 1: Explained Recording Modes (Presets)
    if (showModeSheet) {
        InkModalBottomSheet(
            title = "Modo de grabación",
            onDismissRequest = { showModeSheet = false }
        ) {
            RecordingModePreset.entries.forEach { preset ->
                val selected = preset == preferences.activeRecordingMode
                InkCard(
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .testTag("recording_mode_option_${preset.name}"),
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
                        Icon(
                            imageVector = modeIcon(preset),
                            contentDescription = null,
                            tint = if (selected) colors.paper else colors.ink,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = preset.title,
                            style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold),
                            color = if (selected) colors.paper else colors.ink,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        InkBadge(text = preset.badge, inverted = !selected)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = preset.detailedExplanation,
                        style = InkTheme.typography.subtitle,
                        color = if (selected) colors.paper.copy(alpha = 0.92f) else colors.inkSecondary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${preset.defaultFormat.displayName} · ${preset.defaultFormat.estimatedSize30Min}",
                        style = InkTheme.typography.caption.copy(fontFamily = DocFonts.Mono),
                        color = if (selected) colors.paper.copy(alpha = 0.8f) else colors.inkMuted
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            InkOutlinedButton(
                text = "¿Qué modo elijo? (Guía en 2 pasos)",
                icon = Icons.Rounded.AutoAwesome,
                onClick = {
                    showModeSheet = false
                    showModeGuide = true
                },
                modifier = Modifier.fillMaxWidth()
            )
            if (preferences.expertMode) {
                Spacer(modifier = Modifier.height(8.dp))
                InkOutlinedButton(
                    text = "Cambiar formato manualmente (${preferences.formatProfile.shortBadge})",
                    onClick = {
                        showModeSheet = false
                        showFormatSheet = true
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    // Bottom Sheet 2: Microphone Selection with Physical Position & Guidance
    if (showMicSheet) {
        InkModalBottomSheet(
            title = "Seleccionar micrófono",
            onDismissRequest = { showMicSheet = false }
        ) {
            availableInputs.forEach { device ->
                val selected = device.id == selectedDeviceId
                InkCard(
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .testTag("mic_option_${device.id}"),
                    inverted = selected,
                    emphasized = selected,
                    contentPadding = 12.dp,
                    onClick = {
                        onSelectDevice(device.id)
                        showMicSheet = false
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = device.friendlyName,
                                style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold),
                                color = if (selected) colors.paper else colors.ink
                            )
                            Text(
                                text = device.detailLabel,
                                style = InkTheme.typography.caption.copy(fontFamily = DocFonts.Mono),
                                color = if (selected) colors.paper.copy(alpha = 0.85f) else colors.inkMuted
                            )
                        }
                        if (selected) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Seleccionado",
                                tint = colors.paper
                            )
                        }
                    }
                    if (device.guidanceNote.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = device.guidanceNote,
                            style = InkTheme.typography.subtitle,
                            color = if (selected) colors.paper.copy(alpha = 0.92f) else colors.inkSecondary
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    // Bottom Sheet 3: Raw 4-Format Quality Picker (accessible in Expert Mode from Studio)
    if (showFormatSheet) {
        InkModalBottomSheet(
            title = "Formato y calidad",
            onDismissRequest = { showFormatSheet = false }
        ) {
            AudioFormatProfile.entries.forEach { profile ->
                val selected = profile == preferences.formatProfile
                InkCard(
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .testTag("format_option_${profile.name}"),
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

    // Bottom Sheet 4: Human-Friendly Sound / Live DSP Controls
    if (showSoundSheet) {
        InkModalBottomSheet(
            title = if (preferences.expertMode) "Sonido y DSP en vivo" else "Ajustes de sonido",
            onDismissRequest = { showSoundSheet = false }
        ) {
            val dsp = preferences.dspConfig
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (preferences.expertMode) "Ganancia manual (Soft-Clipper)" else "Refuerzo de volumen",
                    style = InkTheme.typography.title.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "+${dsp.gainDb.toInt()} dB",
                    style = InkTheme.typography.body.copy(
                        fontFamily = DocFonts.Mono,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.testTag("sound_gain_value_text")
                )
            }
            Slider(
                value = dsp.gainDb,
                onValueChange = { onUpdateDsp(dsp.copy(gainDb = it)) },
                valueRange = 0f..24f,
                colors = SliderDefaults.colors(
                    thumbColor = colors.ink,
                    activeTrackColor = colors.ink,
                    inactiveTrackColor = colors.hairline
                )
            )
            Text(
                text = if (preferences.expertMode) {
                    "Aumenta el nivel en micrófonos externos o modo UNPROCESSED con limitador tanh() suave anti-clipping."
                } else {
                    "Sube voces bajas o lejanas sin distorsionar gracias a la protección automática anti-saturación."
                },
                style = InkTheme.typography.caption
            )
            Spacer(modifier = Modifier.height(14.dp))
            InkSwitchRow(
                title = if (preferences.expertMode) "Filtro paso alto (HPF)" else "Reducir viento y ruido grave",
                subtitle = "Elimina golpes de aire, tráfico, aire acondicionado y zumbidos bajos",
                checked = dsp.highPassEnabled,
                horizontalPadding = 0.dp,
                onCheckedChange = { onUpdateDsp(dsp.copy(highPassEnabled = it)) }
            )
            if (dsp.highPassEnabled && preferences.expertMode) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Frecuencia de corte HPF",
                        style = InkTheme.typography.subtitle,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "${dsp.highPassCutoffHz.toInt()} Hz",
                        style = InkTheme.typography.body.copy(fontFamily = DocFonts.Mono),
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Slider(
                    value = dsp.highPassCutoffHz,
                    onValueChange = { onUpdateDsp(dsp.copy(highPassCutoffHz = it)) },
                    valueRange = 70f..120f,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.ink,
                        activeTrackColor = colors.ink,
                        inactiveTrackColor = colors.hairline
                    )
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            InkOutlinedButton(
                text = "Restablecer valores del modo",
                onClick = { onUpdateDsp(preferences.activeRecordingMode.defaultDsp) },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    // 2-Step Optional Mini-Guide Wizard ("¿Qué modo elijo?")
    if (showModeGuide) {
        ModeGuideWizardDialog(
            onDismiss = {
                onMarkModeGuideSeen()
                showModeGuide = false
            },
            onApplyMode = { chosenMode ->
                onApplyRecordingMode(chosenMode)
                onMarkModeGuideSeen()
                showModeGuide = false
            }
        )
    }
}

@Composable
private fun ModeGuideWizardDialog(
    onDismiss: () -> Unit,
    onApplyMode: (RecordingModePreset) -> Unit
) {
    val colors = InkTheme.colors
    var step by remember { mutableIntStateOf(1) }
    var chosenScenario by remember { mutableStateOf(RecordingModePreset.VOICE_NOTE_AI) }
    var usesExternalMic by remember { mutableStateOf(false) }

    val recommendedMode = remember(chosenScenario, usesExternalMic) {
        if (usesExternalMic) RecordingModePreset.EXTERNAL_MIC else chosenScenario
    }

    InkDialog(
        title = when (step) {
            1 -> "Guía rápida (1/2)"
            2 -> "Guía rápida (2/2)"
            else -> "Modo recomendado"
        },
        onDismissRequest = onDismiss,
        dismissText = "Cerrar",
        confirmText = if (step == 3) "Aplicar modo" else null,
        onConfirm = if (step == 3) {
            { onApplyMode(recommendedMode) }
        } else null
    ) {
        when (step) {
            1 -> {
                Text(
                    text = "¿Qué vas a grabar principalmente?",
                    style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold)
                )
                Spacer(modifier = Modifier.height(10.dp))
                val scenarios = listOf(
                    RecordingModePreset.VOICE_NOTE_AI to "Notas personales o dictado para transcribir rápido con IA",
                    RecordingModePreset.MEETING_CLASS to "Reunión, clase o conferencia con voces a distancia",
                    RecordingModePreset.INTERVIEW to "Entrevista cara a cara entre dos personas",
                    RecordingModePreset.LONG_SESSION to "Jornada larga de varias horas ocupando poco espacio"
                )
                scenarios.forEach { (preset, label) ->
                    InkCard(
                        modifier = Modifier.padding(vertical = 4.dp),
                        contentPadding = 10.dp,
                        onClick = {
                            chosenScenario = preset
                            step = 2
                        }
                    ) {
                        Text(
                            text = preset.title,
                            style = InkTheme.typography.title.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = label,
                            style = InkTheme.typography.caption,
                            color = colors.inkSecondary
                        )
                    }
                }
            }

            2 -> {
                Text(
                    text = "¿Vas a conectar un micrófono externo (solapa, USB-C o cable)?",
                    style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold)
                )
                Spacer(modifier = Modifier.height(10.dp))
                InkCard(
                    modifier = Modifier.padding(vertical = 4.dp),
                    contentPadding = 12.dp,
                    onClick = {
                        usesExternalMic = false
                        step = 3
                    }
                ) {
                    Text(
                        text = "No, usaré el teléfono directamente",
                        style = InkTheme.typography.title.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = "Aprovecha los micrófonos internos del Realme automáticamente.",
                        style = InkTheme.typography.caption,
                        color = colors.inkSecondary
                    )
                }
                InkCard(
                    modifier = Modifier.padding(vertical = 4.dp),
                    contentPadding = 12.dp,
                    onClick = {
                        usesExternalMic = true
                        step = 3
                    }
                ) {
                    Text(
                        text = "Sí, usaré micrófono externo / solapa",
                        style = InkTheme.typography.title.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = "Desactiva filtros agresivos del sistema y sube la ganancia con protección.",
                        style = InkTheme.typography.caption,
                        color = colors.inkSecondary
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                InkOutlinedButton(
                    text = "Volver al paso 1",
                    onClick = { step = 1 },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            else -> {
                InkCard(emphasized = true, contentPadding = 12.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = modeIcon(recommendedMode),
                            contentDescription = null,
                            tint = colors.ink,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = recommendedMode.title,
                            style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.weight(1f)
                        )
                        InkBadge(text = recommendedMode.defaultFormat.shortBadge, inverted = true)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = recommendedMode.detailedExplanation,
                        style = InkTheme.typography.body
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Peso estimado: ${recommendedMode.defaultFormat.estimatedSize30Min}. Puedes cambiarlo cuando quieras.",
                        style = InkTheme.typography.caption.copy(fontFamily = DocFonts.Mono)
                    )
                }
            }
        }
    }
}

private fun modeIcon(mode: RecordingModePreset): ImageVector = when (mode) {
    RecordingModePreset.VOICE_NOTE_AI -> Icons.Rounded.RecordVoiceOver
    RecordingModePreset.MEETING_CLASS -> Icons.Rounded.Groups
    RecordingModePreset.INTERVIEW -> Icons.Rounded.Mic
    RecordingModePreset.EXTERNAL_MIC -> Icons.Rounded.HeadsetMic
    RecordingModePreset.LONG_SESSION -> Icons.Rounded.Schedule
}

@Composable
private fun InkWaveformVisualizer(
    bars: List<Float>,
    peakLevel: Float,
    isRecording: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = InkTheme.colors
    val shape = InkTheme.shapes.container()

    Box(
        modifier = modifier
            .clip(shape)
            .background(colors.paper, shape)
            .border(InkTheme.spacing.strokeStrong, colors.borderStrong, shape)
            .padding(horizontal = 12.dp, vertical = 14.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val midY = h / 2f

            // Subtle baseline centerline
            drawLine(
                color = colors.hairline,
                start = Offset(0f, midY),
                end = Offset(w, midY),
                strokeWidth = 1.dp.toPx()
            )

            val count = bars.size.coerceAtLeast(1)
            val slotW = w / count
            val barW = (slotW * 0.58f).coerceAtLeast(2.dp.toPx())
            val maxBarH = h * 0.88f

            bars.forEachIndexed { idx, amp ->
                val clamped = amp.coerceIn(0.04f, 1f)
                val barH = (clamped * maxBarH).coerceAtLeast(3.dp.toPx())
                val x = idx * slotW + (slotW - barW) / 2f
                val y = midY - barH / 2f
                val alpha = if (isRecording) (0.35f + 0.65f * (idx.toFloat() / count)) else 0.28f
                drawRoundRect(
                    color = colors.ink.copy(alpha = alpha),
                    topLeft = Offset(x, y),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            }

            // Peak VU tick at top edge
            if (isRecording && peakLevel > 0.05f) {
                val vuWidth = (peakLevel.coerceIn(0f, 1f) * w)
                drawRect(
                    color = colors.ink,
                    topLeft = Offset(0f, 0f),
                    size = Size(vuWidth, 3.dp.toPx())
                )
            }
        }
    }
}

private fun formatFullTimer(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d:%02d", h, m, s)
}
