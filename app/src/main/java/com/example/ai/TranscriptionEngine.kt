package com.example.ai

import com.example.data.local.LocalModelEntity
import com.example.domain.ModelType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

data class TranscribedSegment(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

interface TranscriptionEngine {
    val backendName: String
    fun isNativeRuntimeAvailable(): Boolean
    suspend fun transcribe(
        audioFile: File,
        model: LocalModelEntity,
        threads: Int,
        onProgress: (stage: String, percent: Int) -> Unit
    ): List<TranscribedSegment>
    fun release()
}

class NativeRuntimeMissingException(message: String) : IllegalStateException(message)

/**
 * Modular sherpa-onnx transcription engine supporting:
 * - NVIDIA Parakeet TDT (nemo_transducer int8 / fp32)
 * - Whisper ONNX
 * - SenseVoice ONNX
 *
 * Uses runtime reflection against com.k2fsa.sherpa.onnx.* when the official sherpa-onnx AAR is
 * bundled in app/libs (automated by .github/workflows/release.yml), preventing compile-time
 * lock-in and avoiding ggml symbol collisions with llama.cpp.
 */
class SherpaOnnxTranscriptionEngine : TranscriptionEngine {
    override val backendName: String = "sherpa-onnx"

    private var activeRecognizer: Any? = null

    override fun isNativeRuntimeAvailable(): Boolean {
        return runCatching {
            Class.forName("com.k2fsa.sherpa.onnx.OfflineRecognizer")
            true
        }.getOrDefault(false)
    }

    override suspend fun transcribe(
        audioFile: File,
        model: LocalModelEntity,
        threads: Int,
        onProgress: (stage: String, percent: Int) -> Unit
    ): List<TranscribedSegment> = withContext(Dispatchers.Default) {
        if (!isNativeRuntimeAvailable()) {
            throw NativeRuntimeMissingException(
                "El binario nativo sherpa-onnx (.aar) no está empaquetado en esta compilación de vista previa. " +
                    "Compila la release desde GitHub Actions (que incluye sherpa-onnx.aar automáticamente) o copia el AAR en app/libs/."
            )
        }

        val modelDir = File(model.localPath).let { if (it.isDirectory) it else it.parentFile }
            ?: error("Directorio del modelo ASR no encontrado: ${model.localPath}")
        val files = modelDir.listFiles()?.toList().orEmpty()
        val tokensFile = files.firstOrNull { it.name.contains("tokens", ignoreCase = true) }
            ?: error("Falta el archivo tokens.txt en ${modelDir.name}")

        onProgress("Preparando audio 16 kHz Mono…", 5)
        val pcm16k = AudioResampler.loadAs16kMonoFloat(audioFile) { p ->
            onProgress("Remuestreando a 16 kHz Mono…", (5 + p * 15).toInt())
        }
        val windows = AudioResampler.segmentIntoWindows(pcm16k)
        if (windows.isEmpty()) return@withContext emptyList()

        onProgress("Cargando ${model.displayName} (sherpa-onnx)…", 22)
        val recognizer = buildOfflineRecognizerReflectively(
            modelType = ModelType.fromNameOrDefault(model.type),
            files = files,
            tokensPath = tokensFile.absolutePath,
            threads = threads.coerceIn(1, 6)
        )
        activeRecognizer = recognizer

        val results = mutableListOf<TranscribedSegment>()
        try {
            val createStreamMethod = recognizer.javaClass.getMethod("createStream")
            val decodeMethod = recognizer.javaClass.getMethod("decode", createStreamMethod.returnType)
            val getResultMethod = recognizer.javaClass.getMethod("getResult", createStreamMethod.returnType)

            windows.forEachIndexed { idx, window ->
                coroutineContext.ensureActive()
                val pct = 25 + ((idx.toFloat() / windows.size) * 72f).toInt()
                onProgress("Transcribiendo segmento ${idx + 1}/${windows.size}…", pct)

                val stream = createStreamMethod.invoke(recognizer)
                try {
                    val acceptMethod = stream.javaClass.getMethod(
                        "acceptWaveform",
                        FloatArray::class.java,
                        Int::class.javaPrimitiveType
                    )
                    acceptMethod.invoke(stream, window.samples16k, AudioResampler.TARGET_SAMPLE_RATE)
                    decodeMethod.invoke(recognizer, stream)
                    val resObj = getResultMethod.invoke(recognizer, stream)
                    val text = runCatching {
                        resObj.javaClass.getMethod("getText").invoke(resObj) as? String
                    }.getOrNull()?.trim().orEmpty()

                    if (text.isNotBlank()) {
                        results += TranscribedSegment(
                            startMs = window.startMs,
                            endMs = window.endMs,
                            text = text
                        )
                    }
                } finally {
                    runCatching { stream.javaClass.getMethod("release").invoke(stream) }
                }
            }
            onProgress("Transcripción completada", 100)
        } finally {
            release()
        }

        results
    }

    private fun buildOfflineRecognizerReflectively(
        modelType: ModelType,
        files: List<File>,
        tokensPath: String,
        threads: Int
    ): Any {
        val recognizerCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineRecognizer")
        val recognizerCfgCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineRecognizerConfig")
        val modelCfgCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineModelConfig")

        val modelCfg = modelCfgCls.getDeclaredConstructor().newInstance()
        setFieldOrSetter(modelCfg, "tokens", tokensPath)
        setFieldOrSetter(modelCfg, "numThreads", threads)
        setFieldOrSetter(modelCfg, "provider", "cpu")

        when (modelType) {
            ModelType.ASR_SHERPA_PARAKEET -> {
                val encoder = files.firstOrNull { it.name.contains("encoder", true) && it.extension == "onnx" }
                    ?: error("Falta encoder.onnx / encoder.int8.onnx para Parakeet TDT")
                val decoder = files.firstOrNull { it.name.contains("decoder", true) && it.extension == "onnx" }
                    ?: error("Falta decoder.onnx / decoder.int8.onnx para Parakeet TDT")
                val joiner = files.firstOrNull { it.name.contains("joiner", true) && it.extension == "onnx" }
                    ?: error("Falta joiner.onnx / joiner.int8.onnx para Parakeet TDT")

                val transducerCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig")
                val transducerCfg = transducerCls.getDeclaredConstructor().newInstance()
                setFieldOrSetter(transducerCfg, "encoder", encoder.absolutePath)
                setFieldOrSetter(transducerCfg, "decoder", decoder.absolutePath)
                setFieldOrSetter(transducerCfg, "joiner", joiner.absolutePath)
                setFieldOrSetter(modelCfg, "transducer", transducerCfg)
                setFieldOrSetter(modelCfg, "modelType", "nemo_transducer")
            }
            ModelType.ASR_SHERPA_COHERE -> {
                val encoder = files.firstOrNull { it.name.contains("encoder", true) && it.extension == "onnx" }
                    ?: error("Falta encoder.onnx / cohere-encoder.int8.onnx para Cohere Transcribe 2")
                val decoder = files.firstOrNull { it.name.contains("decoder", true) && it.extension == "onnx" }
                    ?: error("Falta decoder.onnx / cohere-decoder.int8.onnx para Cohere Transcribe 2")
                val cohereCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineCohereTranscribeModelConfig")
                val cohereCfg = cohereCls.getDeclaredConstructor().newInstance()
                setFieldOrSetter(cohereCfg, "encoder", encoder.absolutePath)
                setFieldOrSetter(cohereCfg, "decoder", decoder.absolutePath)
                setFieldOrSetter(cohereCfg, "language", "es")
                setFieldOrSetter(cohereCfg, "usePunct", true)
                setFieldOrSetter(cohereCfg, "useItn", true)
                setFieldOrSetter(modelCfg, "cohereTranscribe", cohereCfg)
            }
            ModelType.ASR_SHERPA_CANARY -> {
                val encoder = files.firstOrNull { it.name.contains("encoder", true) && it.extension == "onnx" }
                    ?: error("Falta encoder.int8.onnx para NVIDIA Canary Flash")
                val decoder = files.firstOrNull { it.name.contains("decoder", true) && it.extension == "onnx" }
                    ?: error("Falta decoder.int8.onnx para NVIDIA Canary Flash")
                val canaryCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineCanaryModelConfig")
                val canaryCfg = canaryCls.getDeclaredConstructor().newInstance()
                setFieldOrSetter(canaryCfg, "encoder", encoder.absolutePath)
                setFieldOrSetter(canaryCfg, "decoder", decoder.absolutePath)
                setFieldOrSetter(canaryCfg, "srcLang", "es")
                setFieldOrSetter(canaryCfg, "tgtLang", "es")
                setFieldOrSetter(canaryCfg, "usePnc", true)
                setFieldOrSetter(modelCfg, "canary", canaryCfg)
            }
            ModelType.ASR_SHERPA_WHISPER -> {
                val encoder = files.firstOrNull { it.name.contains("encoder", true) && it.extension == "onnx" }
                    ?: error("Falta encoder.onnx para Whisper ONNX")
                val decoder = files.firstOrNull { it.name.contains("decoder", true) && it.extension == "onnx" }
                    ?: error("Falta decoder.onnx para Whisper ONNX")
                val whisperCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig")
                val whisperCfg = whisperCls.getDeclaredConstructor().newInstance()
                setFieldOrSetter(whisperCfg, "encoder", encoder.absolutePath)
                setFieldOrSetter(whisperCfg, "decoder", decoder.absolutePath)
                setFieldOrSetter(whisperCfg, "language", "es")
                setFieldOrSetter(whisperCfg, "task", "transcribe")
                setFieldOrSetter(modelCfg, "whisper", whisperCfg)
            }
            ModelType.ASR_SHERPA_SENSEVOICE -> {
                val modelOnnx = files.firstOrNull { it.extension == "onnx" }
                    ?: error("Falta model.onnx / model.int8.onnx para SenseVoice")
                val svCls = Class.forName("com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig")
                val svCfg = svCls.getDeclaredConstructor().newInstance()
                setFieldOrSetter(svCfg, "model", modelOnnx.absolutePath)
                setFieldOrSetter(svCfg, "language", "auto")
                setFieldOrSetter(svCfg, "useInverseTextNormalization", true)
                setFieldOrSetter(modelCfg, "senseVoice", svCfg)
            }
            ModelType.LLM_GGUF -> error("Tipo de modelo no válido para ASR")
        }

        val recognizerCfg = recognizerCfgCls.getDeclaredConstructor().newInstance()
        setFieldOrSetter(recognizerCfg, "modelConfig", modelCfg)

        val ctor = recognizerCls.constructors.firstOrNull { it.parameterCount == 2 }
            ?: error("Constructor compatible de OfflineRecognizer no encontrado")
        return ctor.newInstance(null, recognizerCfg)
    }

    private fun setFieldOrSetter(target: Any, name: String, value: Any) {
        val setterName = "set" + name.replaceFirstChar { it.uppercaseChar() }
        val setter = target.javaClass.methods.firstOrNull {
            it.name == setterName && it.parameterCount == 1
        }
        if (setter != null) {
            setter.invoke(target, value)
            return
        }
        runCatching {
            val f = target.javaClass.getDeclaredField(name)
            f.isAccessible = true
            f.set(target, value)
        }
    }

    override fun release() {
        val rec = activeRecognizer ?: return
        activeRecognizer = null
        runCatching { rec.javaClass.getMethod("release").invoke(rec) }
    }
}
