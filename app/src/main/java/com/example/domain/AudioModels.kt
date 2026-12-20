package com.example.domain

import android.media.MediaRecorder

enum class AudioFormatProfile(
    val displayName: String,
    val shortBadge: String,
    val estimatedSize30Min: String,
    val recommendationBadge: String,
    val description: String,
    val sampleRateHz: Int,
    val channelCount: Int,
    val extension: String,
    val isCompressed: Boolean
) {
    WAV_16K_MONO(
        displayName = "WAV 16 kHz Mono",
        shortBadge = "WAV 16K",
        estimatedSize30Min = "~55 MB / 30 min",
        recommendationBadge = "Recomendado para voz e IA",
        description = "Sin compresión, optimizado directamente para Parakeet / Whisper sin remuestreo.",
        sampleRateHz = 16_000,
        channelCount = 1,
        extension = "wav",
        isCompressed = false
    ),
    WAV_48K_MONO(
        displayName = "WAV 48 kHz Mono",
        shortBadge = "WAV 48K M",
        estimatedSize30Min = "~165 MB / 30 min",
        recommendationBadge = "Alta fidelidad vocal",
        description = "Máxima nitidez en un canal; ideal para micrófonos de solapa o auriculares de cable.",
        sampleRateHz = 48_000,
        channelCount = 1,
        extension = "wav",
        isCompressed = false
    ),
    WAV_48K_STEREO(
        displayName = "WAV 48 kHz Estéreo",
        shortBadge = "WAV 48K ST",
        estimatedSize30Min = "~330 MB / 30 min",
        recommendationBadge = "Máxima calidad / Ambiente",
        description = "Aprovecha ambos micrófonos (superior e inferior) simultáneamente en dispositivos compatibles.",
        sampleRateHz = 48_000,
        channelCount = 2,
        extension = "wav",
        isCompressed = false
    ),
    M4A_128K(
        displayName = "M4A / AAC 128 kbps",
        shortBadge = "M4A 128K",
        estimatedSize30Min = "~28 MB / 30 min",
        recommendationBadge = "Ahorro de espacio",
        description = "Grabación ligera en AAC-LC nativo ideal para sesiones muy largas.",
        sampleRateHz = 44_100,
        channelCount = 1,
        extension = "m4a",
        isCompressed = true
    );

    companion object {
        fun fromNameOrDefault(name: String?): AudioFormatProfile =
            entries.firstOrNull { it.name == name } ?: WAV_16K_MONO
    }
}

enum class AudioSourceProfile(
    val displayName: String,
    val description: String,
    val androidAudioSource: Int,
    val oemOftenForcesMono: Boolean
) {
    VOICE_RECOGNITION(
        displayName = "VOICE_RECOGNITION",
        description = "Alta ganancia y claridad vocal optimizada para reconocimiento de voz.",
        androidAudioSource = MediaRecorder.AudioSource.VOICE_RECOGNITION,
        oemOftenForcesMono = true
    ),
    VOICE_COMMUNICATION(
        displayName = "VOICE_COMMUNICATION",
        description = "Aprovecha AGC, cancelación de eco y beamforming en modo altavoz.",
        androidAudioSource = MediaRecorder.AudioSource.VOICE_COMMUNICATION,
        oemOftenForcesMono = true
    ),
    CAMCORDER(
        displayName = "CAMCORDER",
        description = "Captación a distancia con soporte estéreo en múltiples micrófonos.",
        androidAudioSource = MediaRecorder.AudioSource.CAMCORDER,
        oemOftenForcesMono = false
    ),
    UNPROCESSED(
        displayName = "UNPROCESSED",
        description = "Audio crudo sin filtros OEM; ideal para micrófonos externos + refuerzo de volumen.",
        androidAudioSource = MediaRecorder.AudioSource.UNPROCESSED,
        oemOftenForcesMono = false
    ),
    MIC(
        displayName = "MIC (Estándar)",
        description = "Perfil equilibrado general del sistema.",
        androidAudioSource = MediaRecorder.AudioSource.MIC,
        oemOftenForcesMono = false
    );

    companion object {
        fun fromNameOrDefault(name: String?): AudioSourceProfile =
            entries.firstOrNull { it.name == name } ?: VOICE_RECOGNITION
    }
}

data class DspConfig(
    val gainDb: Float = 0f,
    val highPassEnabled: Boolean = false,
    val highPassCutoffHz: Float = 90f,
    val softClipperEnabled: Boolean = true
)

/**
 * Human-friendly recording presets inspired by studio workflows & Realme Recorder modes.
 * Each preset sets optimal format, AudioSource, and sound tuning in one tap while remaining editable.
 */
enum class RecordingModePreset(
    val title: String,
    val badge: String,
    val shortSummary: String,
    val detailedExplanation: String,
    val defaultFormat: AudioFormatProfile,
    val defaultSource: AudioSourceProfile,
    val defaultDsp: DspConfig
) {
    VOICE_NOTE_AI(
        title = "Nota de voz / IA",
        badge = "RECOMENDADO",
        shortSummary = "Voz clara y lista para transcribir rápido",
        detailedExplanation = "Ideal para dictados, notas personales o estudiar. Graba en WAV 16 kHz optimizado para Parakeet/Whisper y reduce golpes de aire.",
        defaultFormat = AudioFormatProfile.WAV_16K_MONO,
        defaultSource = AudioSourceProfile.VOICE_RECOGNITION,
        defaultDsp = DspConfig(gainDb = 0f, highPassEnabled = true, highPassCutoffHz = 85f)
    ),
    MEETING_CLASS(
        title = "Reunión / Clase",
        badge = "DISTANCIA",
        shortSummary = "Capta voces lejanas en mesas o aulas",
        detailedExplanation = "Aumenta el alcance con captación a distancia, añade refuerzo suave (+6 dB protegido) y filtra el murmullo grave de la sala.",
        defaultFormat = AudioFormatProfile.WAV_16K_MONO,
        defaultSource = AudioSourceProfile.CAMCORDER,
        defaultDsp = DspConfig(gainDb = 6f, highPassEnabled = true, highPassCutoffHz = 95f)
    ),
    INTERVIEW(
        title = "Entrevista",
        badge = "ESTÉREO",
        shortSummary = "Usa ambos micrófonos para dos voces",
        detailedExplanation = "Graba en 48 kHz Estéreo aprovechando los micrófonos superior e inferior del móvil para separar mejor a entrevistador e invitado.",
        defaultFormat = AudioFormatProfile.WAV_48K_STEREO,
        defaultSource = AudioSourceProfile.CAMCORDER,
        defaultDsp = DspConfig(gainDb = 3f, highPassEnabled = true, highPassCutoffHz = 80f)
    ),
    EXTERNAL_MIC(
        title = "Micrófono externo / Solapa",
        badge = "ALTA FIDELIDAD",
        shortSummary = "Audio puro sin filtros para solapa o USB-C",
        detailedExplanation = "Desactiva los filtros agresivos del teléfono (UNPROCESSED) en 48 kHz Mono y añade +8 dB con protección anti-saturación.",
        defaultFormat = AudioFormatProfile.WAV_48K_MONO,
        defaultSource = AudioSourceProfile.UNPROCESSED,
        defaultDsp = DspConfig(gainDb = 8f, highPassEnabled = false, highPassCutoffHz = 80f)
    ),
    LONG_SESSION(
        title = "Sesión larga",
        badge = "LIGERO",
        shortSummary = "Mínimo peso para varias horas seguidas",
        detailedExplanation = "Guarda directamente en M4A (~28 MB cada 30 min) manteniendo buena claridad vocal para congresos o jornadas completas.",
        defaultFormat = AudioFormatProfile.M4A_128K,
        defaultSource = AudioSourceProfile.VOICE_RECOGNITION,
        defaultDsp = DspConfig(gainDb = 0f, highPassEnabled = true, highPassCutoffHz = 85f)
    );

    companion object {
        fun fromNameOrDefault(name: String?): RecordingModePreset =
            entries.firstOrNull { it.name == name } ?: VOICE_NOTE_AI
    }
}

data class AudioInputDeviceOption(
    val id: Int,
    val friendlyName: String,
    val detailLabel: String,
    val guidanceNote: String,
    val isBluetooth: Boolean,
    val isExternal: Boolean,
    val deviceType: Int
) {
    companion object {
        val AutoDefault = AudioInputDeviceOption(
            id = -1,
            friendlyName = "Automático (Recomendado)",
            detailLabel = "Elige el mejor micrófono según el modo",
            guidanceNote = "Usa automáticamente micrófono externo si conectas uno, o los internos óptimos del teléfono.",
            isBluetooth = false,
            isExternal = false,
            deviceType = -1
        )
    }
}

enum class ThemeMode(val label: String) {
    SYSTEM("Sistema"),
    LIGHT("Claro (Papel)"),
    DARK("Oscuro (Tinta)");

    companion object {
        fun fromNameOrDefault(name: String?): ThemeMode =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

enum class ModelType(
    val label: String,
    val engineBadge: String,
    val isAsr: Boolean
) {
    ASR_SHERPA_PARAKEET("Parakeet (sherpa-onnx)", "PARAKEET", true),
    ASR_SHERPA_COHERE("Cohere Transcribe 2 (sherpa-onnx)", "COHERE 2", true),
    ASR_SHERPA_CANARY("NVIDIA Canary Flash (sherpa-onnx)", "CANARY", true),
    ASR_SHERPA_WHISPER("Whisper ONNX (sherpa-onnx)", "WHISPER", true),
    ASR_SHERPA_SENSEVOICE("SenseVoice (sherpa-onnx)", "SENSEVOICE", true),
    LLM_GGUF("Modelo LLM Local (.gguf)", "GGUF", false);

    companion object {
        fun fromNameOrDefault(name: String?): ModelType =
            entries.firstOrNull { it.name == name } ?: LLM_GGUF
    }
}

enum class TranscriptionStatus {
    NONE,
    PROCESSING,
    COMPLETED,
    FAILED;

    companion object {
        fun fromNameOrDefault(name: String?): TranscriptionStatus =
            entries.firstOrNull { it.name == name } ?: NONE
    }
}
