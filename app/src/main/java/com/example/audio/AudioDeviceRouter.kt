package com.example.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MicrophoneInfo
import android.os.Build
import com.example.domain.AudioInputDeviceOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Dynamically detects internal (distinguishing bottom/top/back roles via MicrophoneInfo & address),
 * wired 3.5mm/USB-C DAC, USB lavalier receivers, and Bluetooth microphones.
 */
class AudioDeviceRouter(context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _availableInputs = MutableStateFlow<List<AudioInputDeviceOption>>(
        listOf(AudioInputDeviceOption.AutoDefault)
    )
    val availableInputs: StateFlow<List<AudioInputDeviceOption>> = _availableInputs.asStateFlow()

    private val _selectedDeviceId = MutableStateFlow(AudioInputDeviceOption.AutoDefault.id)
    val selectedDeviceId: StateFlow<Int> = _selectedDeviceId.asStateFlow()

    private var registered = false

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }
    }

    fun startMonitoring() {
        if (!registered) {
            audioManager.registerAudioDeviceCallback(callback, null)
            registered = true
        }
        refreshDevices()
    }

    fun stopMonitoring() {
        if (registered) {
            runCatching { audioManager.unregisterAudioDeviceCallback(callback) }
            registered = false
        }
    }

    fun selectDevice(deviceId: Int) {
        _selectedDeviceId.value = deviceId
    }

    fun getSelectedOption(): AudioInputDeviceOption {
        val currentId = _selectedDeviceId.value
        return _availableInputs.value.firstOrNull { it.id == currentId }
            ?: AudioInputDeviceOption.AutoDefault
    }

    fun resolveAudioDeviceInfo(deviceId: Int): AudioDeviceInfo? {
        if (deviceId < 0) return null
        return audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.id == deviceId }
    }

    fun prepareRoutingForRecording(deviceId: Int): Boolean {
        val info = resolveAudioDeviceInfo(deviceId) ?: return false
        if (!isBluetoothType(info.type)) return false

        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val commTarget = audioManager.availableCommunicationDevices
                    .firstOrNull { it.id == info.id || isBluetoothType(it.type) }
                if (commTarget != null) {
                    audioManager.setCommunicationDevice(commTarget)
                } else {
                    false
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.startBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = true
                true
            }
        }.getOrDefault(false)
    }

    fun releaseRoutingAfterRecording() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                if (audioManager.isBluetoothScoOn) {
                    audioManager.isBluetoothScoOn = false
                    audioManager.stopBluetoothSco()
                }
            }
        }
    }

    fun refreshDevices() {
        val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val micSpecsById: Map<Int, MicrophoneInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                audioManager.microphones.associateBy { it.id }
            }.getOrDefault(emptyMap())
        } else {
            emptyMap()
        }

        var builtinIndex = 0
        val mapped = buildList {
            add(AudioInputDeviceOption.AutoDefault)
            inputs.forEach { info ->
                if (info.type == AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                    builtinIndex += 1
                    add(mapBuiltinMic(info, micSpecsById[info.id], builtinIndex))
                } else {
                    mapExternalDeviceInfo(info)?.let { add(it) }
                }
            }
        }.distinctBy { it.id }

        _availableInputs.value = mapped

        if (mapped.none { it.id == _selectedDeviceId.value }) {
            _selectedDeviceId.value = AudioInputDeviceOption.AutoDefault.id
        }
    }

    private fun mapBuiltinMic(
        info: AudioDeviceInfo,
        micInfo: MicrophoneInfo?,
        ordinal: Int
    ): AudioInputDeviceOption {
        val address = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.address.orEmpty().lowercase()
        } else {
            ""
        }
        val dirLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && micInfo != null) {
            when (micInfo.directionality) {
                MicrophoneInfo.DIRECTIONALITY_OMNI -> "Omnidireccional"
                MicrophoneInfo.DIRECTIONALITY_CARDIOID -> "Cardioide (direccional)"
                MicrophoneInfo.DIRECTIONALITY_BI_DIRECTIONAL -> "Bidireccional"
                MicrophoneInfo.DIRECTIONALITY_HYPER_CARDIOID -> "Hipercardioide"
                MicrophoneInfo.DIRECTIONALITY_SUPER_CARDIOID -> "Supercardioide"
                else -> null
            }
        } else {
            null
        }

        val (name, guidance) = when {
            address.contains("bottom") || address.contains("main") -> {
                "Micrófono inferior (Principal)" to
                    "Mejor para notas de voz, dictados cercanos y hablar directo al móvil."
            }
            address.contains("top") || address.contains("secondary") -> {
                "Micrófono superior (Ambiente)" to
                    "Mejor para captar a quien habla enfrente, aulas o reuniones en mesa."
            }
            address.contains("back") || address.contains("rear") -> {
                "Micrófono trasero (Cámara)" to
                    "Enfocado hacia lo que apunta la cámara trasera en grabaciones a distancia."
            }
            address.contains("front") -> {
                "Micrófono frontal" to
                    "Orientado hacia ti frente a la pantalla."
            }
            ordinal == 1 -> {
                "Micrófono interno 1 (Principal)" to
                    "Micrófono principal del teléfono; recomendado para voz cercana y transcripción."
            }
            ordinal == 2 -> {
                "Micrófono interno 2 (Secundario / Ambiente)" to
                    "Micrófono auxiliar superior/trasero; útil para ambiente o captar voces frente al móvil."
            }
            else -> {
                "Micrófono interno $ordinal" to
                    "Micrófono auxiliar integrado del dispositivo."
            }
        }

        val detail = listOfNotNull(
            dirLabel,
            address.takeIf { it.isNotBlank() }?.let { "Ubicación: $it" }
        ).joinToString(" · ").ifBlank { guidance }

        return AudioInputDeviceOption(
            id = info.id,
            friendlyName = name,
            detailLabel = detail,
            guidanceNote = guidance,
            isBluetooth = false,
            isExternal = false,
            deviceType = info.type
        )
    }

    private fun mapExternalDeviceInfo(info: AudioDeviceInfo): AudioInputDeviceOption? {
        val rawProduct = info.productName?.toString()?.trim().orEmpty()
        return when (info.type) {
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> AudioInputDeviceOption(
                id = info.id,
                friendlyName = "Auriculares con cable",
                detailLabel = rawProduct.ifBlank { "Jack 3.5 mm / Adaptador DAC" },
                guidanceNote = "Excelente claridad vocal sin ruido de manejo del móvil.",
                isBluetooth = false,
                isExternal = true,
                deviceType = info.type
            )
            AudioDeviceInfo.TYPE_USB_HEADSET -> AudioInputDeviceOption(
                id = info.id,
                friendlyName = "Auriculares USB-C / Solapa",
                detailLabel = rawProduct.ifBlank { "Audio digital USB-C" },
                guidanceNote = "Máxima fidelidad digital; ideal con modo Micrófono externo.",
                isBluetooth = false,
                isExternal = true,
                deviceType = info.type
            )
            AudioDeviceInfo.TYPE_USB_DEVICE -> AudioInputDeviceOption(
                id = info.id,
                friendlyName = "Receptor USB / Solapa",
                detailLabel = rawProduct.ifBlank { "Micrófono USB externo" },
                guidanceNote = "Ideal para micrófonos inalámbricos de solapa con receptor USB-C.",
                isBluetooth = false,
                isExternal = true,
                deviceType = info.type
            )
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> AudioInputDeviceOption(
                id = info.id,
                friendlyName = "Bluetooth (${rawProduct.ifBlank { "Manos libres" }})",
                detailLabel = "Perfil SCO · 16 kHz Mono",
                guidanceNote = "Cómodo sin cables; Bluetooth limita la calidad a 16 kHz Mono.",
                isBluetooth = true,
                isExternal = true,
                deviceType = info.type
            )
            AudioDeviceInfo.TYPE_BLE_HEADSET -> AudioInputDeviceOption(
                id = info.id,
                friendlyName = "Bluetooth LE (${rawProduct.ifBlank { "Auricular" }})",
                detailLabel = "LE Audio · Optimizado voz",
                guidanceNote = "Conexión inalámbrica de baja energía para voz.",
                isBluetooth = true,
                isExternal = true,
                deviceType = info.type
            )
            else -> null
        }
    }

    private fun isBluetoothType(type: Int): Boolean =
        type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET)
}
