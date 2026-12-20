package com.example.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import com.example.data.local.RecordingEntity
import com.example.data.repository.DocRecorderRepository
import com.example.domain.AudioFormatProfile
import com.example.domain.AudioInputDeviceOption
import com.example.domain.AudioSourceProfile
import com.example.domain.DspConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class RecordingPhase {
    IDLE,
    RECORDING,
    PAUSED,
    FINALIZING
}

data class RecorderState(
    val phase: RecordingPhase = RecordingPhase.IDLE,
    val elapsedMs: Long = 0L,
    val rmsDb: Float = -60f,
    val rmsNormalized: Float = 0f,
    val peakNormalized: Float = 0f,
    val softClipped: Boolean = false,
    val waveformBars: List<Float> = List(56) { 0.04f },
    val activeSampleRateHz: Int = 16_000,
    val activeChannels: Int = 1,
    val activeFormatLabel: String = AudioFormatProfile.WAV_16K_MONO.displayName,
    val activeDeviceName: String = AudioInputDeviceOption.AutoDefault.friendlyName,
    val routingNotice: String? = null,
    val lastSavedRecordingId: Long? = null,
    val errorMessage: String? = null
)

/**
 * High-precision PCM AudioRecord engine supporting:
 * - 4 recording quality profiles (WAV 16k Mono, WAV 48k Mono, WAV 48k Stereo, M4A 128k)
 * - Automatic Bluetooth SCO/HFP 16kHz Mono fallback & OEM AudioSource Stereo fallback
 * - Real-time DSP (HPF + gain boost + tanh soft-clipper) adjustable mid-session
 * - Pause/Resume/Stop with exact WAV header finalization or native M4A encoding
 */
class AudioRecorderEngine(
    private val context: Context,
    private val deviceRouter: AudioDeviceRouter,
    private val repository: DocRecorderRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(RecorderState())
    val state: StateFlow<RecorderState> = _state.asStateFlow()

    @Volatile
    private var liveDspConfig: DspConfig = DspConfig()

    @Volatile
    private var isPausedFlag = false

    private var recordJob: Job? = null
    private var activeSession: SessionContext? = null

    private data class SessionContext(
        val formatProfile: AudioFormatProfile,
        val sourceProfile: AudioSourceProfile,
        val deviceOption: AudioInputDeviceOption,
        val tempWavFile: File,
        val finalTargetFile: File,
        val effectiveSampleRate: Int,
        val effectiveChannels: Int,
        val startTimestamp: Long,
        var totalActiveMs: Long = 0L
    )

    fun updateLiveDsp(config: DspConfig) {
        liveDspConfig = config
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun clearLastSaved() {
        _state.update { it.copy(lastSavedRecordingId = null) }
    }

    @SuppressLint("MissingPermission")
    fun startRecording(
        formatProfile: AudioFormatProfile,
        sourceProfile: AudioSourceProfile,
        dspConfig: DspConfig
    ) {
        if (_state.value.phase != RecordingPhase.IDLE) return

        liveDspConfig = dspConfig
        isPausedFlag = false

        val selectedDevice = deviceRouter.getSelectedOption()
        val notices = mutableListOf<String>()

        var effectiveSampleRate = formatProfile.sampleRateHz
        var effectiveChannels = formatProfile.channelCount

        // Risk mitigation 1: Bluetooth SCO/BLE HFP limits sample rate to 16 kHz Mono
        if (selectedDevice.isBluetooth) {
            deviceRouter.prepareRoutingForRecording(selectedDevice.id)
            if (effectiveSampleRate > 16_000 || effectiveChannels > 1) {
                effectiveSampleRate = 16_000
                effectiveChannels = 1
                notices += "Bluetooth limita la captura a 16 kHz Mono automáticamente."
            }
        }

        // Risk mitigation 2: VOICE_COMMUNICATION / VOICE_RECOGNITION often force Mono on OEMs
        if (effectiveChannels == 2 && sourceProfile.oemOftenForcesMono) {
            notices += "${sourceProfile.displayName} puede forzar Mono en algunos dispositivos; validando hardware."
        }

        val recordingsDir = File(context.getExternalFilesDir(null), "recordings").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val tempWavFile = File(recordingsDir, "DOC_${stamp}.wav")
        val finalTargetFile = if (formatProfile.isCompressed) {
            File(recordingsDir, "DOC_${stamp}.m4a")
        } else {
            tempWavFile
        }

        val audioRecord = createValidatedAudioRecord(
            sourceProfile = sourceProfile,
            requestedSampleRate = effectiveSampleRate,
            requestedChannels = effectiveChannels,
            preferredDeviceId = selectedDevice.id,
            notices = notices
        )

        if (audioRecord == null) {
            deviceRouter.releaseRoutingAfterRecording()
            _state.update {
                it.copy(
                    phase = RecordingPhase.IDLE,
                    errorMessage = "No se pudo inicializar el micrófono con el perfil seleccionado."
                )
            }
            return
        }

        val actualChannels = audioRecord.channelCount.coerceIn(1, 2)
        val actualSampleRate = audioRecord.sampleRate

        val session = SessionContext(
            formatProfile = formatProfile,
            sourceProfile = sourceProfile,
            deviceOption = selectedDevice,
            tempWavFile = tempWavFile,
            finalTargetFile = finalTargetFile,
            effectiveSampleRate = actualSampleRate,
            effectiveChannels = actualChannels,
            startTimestamp = System.currentTimeMillis()
        )
        activeSession = session

        _state.value = RecorderState(
            phase = RecordingPhase.RECORDING,
            elapsedMs = 0L,
            waveformBars = List(56) { 0.04f },
            activeSampleRateHz = actualSampleRate,
            activeChannels = actualChannels,
            activeFormatLabel = formatProfile.displayName,
            activeDeviceName = selectedDevice.friendlyName,
            routingNotice = notices.joinToString(" ").ifBlank { null }
        )

        recordJob = scope.launch {
            val wavWriter = WavFileWriter(tempWavFile, actualSampleRate, actualChannels)
            val dsp = RealTimeDsp(actualSampleRate, actualChannels)
            val readBufferSize = (actualSampleRate / 25) * actualChannels // ~40 ms frame
            val pcmBuffer = ShortArray(readBufferSize.coerceAtLeast(1024))
            var lastTickMs = System.currentTimeMillis()
            val bars = ArrayDeque<Float>(56).apply { repeat(56) { addLast(0.04f) } }

            try {
                audioRecord.startRecording()
                while (isActive) {
                    val now = System.currentTimeMillis()
                    if (isPausedFlag) {
                        lastTickMs = now
                        delay(40)
                        continue
                    }

                    val readCount = audioRecord.read(pcmBuffer, 0, pcmBuffer.size)
                    if (readCount > 0) {
                        val meter = dsp.processInPlace(pcmBuffer, readCount, liveDspConfig)
                        wavWriter.writePcm16(pcmBuffer, readCount)

                        val deltaMs = (now - lastTickMs).coerceIn(0L, 500L)
                        lastTickMs = now
                        session.totalActiveMs += deltaMs

                        if (bars.size >= 56) bars.removeFirst()
                        bars.addLast(meter.rmsNormalized.coerceAtLeast(0.04f))

                        _state.update { current ->
                            current.copy(
                                elapsedMs = session.totalActiveMs,
                                rmsDb = meter.rmsDb,
                                rmsNormalized = meter.rmsNormalized,
                                peakNormalized = meter.peakNormalized,
                                softClipped = meter.softClipped,
                                waveformBars = bars.toList()
                            )
                        }
                    } else if (readCount < 0) {
                        delay(20)
                    }
                }
            } catch (e: Exception) {
                if (e !is kotlinx.coroutines.CancellationException) {
                    _state.update { it.copy(errorMessage = "Error durante la grabación: ${e.message}") }
                }
            } finally {
                runCatching { audioRecord.stop() }
                runCatching { audioRecord.release() }
                wavWriter.finalizeFile()
                deviceRouter.releaseRoutingAfterRecording()
            }
        }
    }

    fun pauseRecording() {
        if (_state.value.phase != RecordingPhase.RECORDING) return
        isPausedFlag = true
        _state.update { it.copy(phase = RecordingPhase.PAUSED, rmsNormalized = 0f, softClipped = false) }
    }

    fun resumeRecording() {
        if (_state.value.phase != RecordingPhase.PAUSED) return
        isPausedFlag = false
        _state.update { it.copy(phase = RecordingPhase.RECORDING) }
    }

    fun stopRecording(onFinished: (Long?) -> Unit = {}) {
        val session = activeSession ?: return
        if (_state.value.phase == RecordingPhase.IDLE || _state.value.phase == RecordingPhase.FINALIZING) return

        _state.update { it.copy(phase = RecordingPhase.FINALIZING) }

        scope.launch {
            recordJob?.cancel()
            recordJob?.join()
            recordJob = null
            activeSession = null

            var outputFile = session.tempWavFile
            var finalFormatName = session.formatProfile.name

            // If user selected M4A 128k profile, transcode the clean DSP-processed WAV natively to M4A
            if (session.formatProfile.isCompressed && session.tempWavFile.exists()) {
                val transcode = M4aTranscoder.transcodeWavToM4a(
                    sourceWav = session.tempWavFile,
                    targetM4a = session.finalTargetFile
                )
                if (transcode.isSuccess) {
                    outputFile = session.finalTargetFile
                    runCatching { session.tempWavFile.delete() }
                } else {
                    finalFormatName = AudioFormatProfile.WAV_16K_MONO.name
                }
            }

            val savedId = if (outputFile.exists() && outputFile.length() > 44L) {
                val friendlyTitle = "Grabación " + SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault())
                    .format(Date(session.startTimestamp))
                repository.insertRecording(
                    RecordingEntity(
                        title = friendlyTitle,
                        createdAt = session.startTimestamp,
                        durationMs = session.totalActiveMs.coerceAtLeast(1000L),
                        filePath = outputFile.absolutePath,
                        fileSizeBytes = outputFile.length(),
                        audioFormat = finalFormatName,
                        audioSource = session.sourceProfile.displayName,
                        inputDeviceName = session.deviceOption.friendlyName,
                        sampleRate = session.effectiveSampleRate,
                        channels = session.effectiveChannels
                    )
                )
            } else {
                runCatching { outputFile.delete() }
                null
            }

            _state.value = RecorderState(
                phase = RecordingPhase.IDLE,
                lastSavedRecordingId = savedId
            )

            withContext(Dispatchers.Main) {
                onFinished(savedId)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createValidatedAudioRecord(
        sourceProfile: AudioSourceProfile,
        requestedSampleRate: Int,
        requestedChannels: Int,
        preferredDeviceId: Int,
        notices: MutableList<String>
    ): AudioRecord? {
        val attempts = buildList {
            add(Triple(sourceProfile.androidAudioSource, requestedSampleRate, requestedChannels))
            if (requestedChannels == 2) {
                add(Triple(sourceProfile.androidAudioSource, requestedSampleRate, 1))
            }
            if (requestedSampleRate != 16_000) {
                add(Triple(AudioSourceProfile.MIC.androidAudioSource, 16_000, 1))
            }
        }

        val preferredInfo = deviceRouter.resolveAudioDeviceInfo(preferredDeviceId)

        for ((index, attempt) in attempts.withIndex()) {
            val (src, rate, ch) = attempt
            val channelMask = if (ch == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
            val minBuf = AudioRecord.getMinBufferSize(rate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) continue

            val record = runCatching {
                AudioRecord.Builder()
                    .setAudioSource(src)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(rate)
                            .setChannelMask(channelMask)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 4)
                    .build()
            }.getOrNull()

            if (record != null && record.state == AudioRecord.STATE_INITIALIZED) {
                if (preferredInfo != null) {
                    record.setPreferredDevice(preferredInfo)
                }
                if (index > 0) {
                    notices += "Ajuste automático aplicado (${rate / 1000} kHz · ${if (ch == 2) "Estéreo" else "Mono"})."
                }
                return record
            } else {
                record?.release()
            }
        }
        return null
    }
}
