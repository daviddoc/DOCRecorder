package com.example.ai

import android.os.Build
import com.example.data.local.LocalModelEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

data class GgufHeaderSummary(
    val isValid: Boolean,
    val version: Int = 0,
    val tensorCount: Long = 0L,
    val kvCount: Long = 0L,
    val summaryLabel: String
)

/**
 * Pure Kotlin binary GGUF v2/v3 header validator so imported/downloaded models are verified
 * immediately on disk without needing to allocate GBs of RAM.
 */
object GgufHeaderParser {
    fun inspect(file: File): GgufHeaderSummary {
        if (!file.exists() || file.length() < 24L) {
            return GgufHeaderSummary(false, summaryLabel = "Archivo incompleto")
        }
        return runCatching {
            FileInputStream(file).use { fis ->
                val header = ByteArray(24)
                if (fis.read(header) < 24) {
                    return GgufHeaderSummary(false, summaryLabel = "Cabecera ilegible")
                }
                val magic = String(header, 0, 4, Charsets.US_ASCII)
                if (magic != "GGUF") {
                    return GgufHeaderSummary(false, summaryLabel = "No es un archivo GGUF válido")
                }
                val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                val version = bb.getInt(4)
                val tensorCount = bb.getLong(8)
                val kvCount = bb.getLong(16)
                GgufHeaderSummary(
                    isValid = true,
                    version = version,
                    tensorCount = tensorCount,
                    kvCount = kvCount,
                    summaryLabel = "GGUF v$version · $tensorCount tensores"
                )
            }
        }.getOrElse {
            GgufHeaderSummary(false, summaryLabel = "Error leyendo GGUF")
        }
    }
}

/**
 * Hierarchical Map-Reduce chunker for long recordings whose transcripts exceed local LLM n_ctx.
 */
object TranscriptChunker {
    fun estimateTokens(text: String): Int = (text.length / 3.6).toInt().coerceAtLeast(1)

    fun splitIntoTokenSafeChunks(
        transcriptText: String,
        contextSize: Int,
        reservedPromptAndOutputTokens: Int = 1100
    ): List<String> {
        val maxChunkTokens = (contextSize - reservedPromptAndOutputTokens).coerceAtLeast(600)
        if (estimateTokens(transcriptText) <= maxChunkTokens) {
            return listOf(transcriptText.trim())
        }

        val maxChars = (maxChunkTokens * 3.4).toInt()
        val paragraphs = transcriptText.split(Regex("\n+")).filter { it.isNotBlank() }
        val chunks = mutableListOf<String>()
        val current = StringBuilder()

        for (para in paragraphs) {
            if (current.length + para.length + 2 > maxChars && current.isNotEmpty()) {
                chunks += current.toString().trim()
                // Keep ~180 chars overlap for contextual continuity across boundaries
                val tail = current.takeLast(180).toString()
                current.clear()
                current.append(tail).append("\n")
            }
            if (para.length > maxChars) {
                var offset = 0
                while (offset < para.length) {
                    val end = (offset + maxChars).coerceAtMost(para.length)
                    chunks += para.substring(offset, end).trim()
                    offset = (end - 120).coerceAtLeast(end)
                }
            } else {
                current.append(para).append("\n")
            }
        }
        if (current.isNotBlank()) {
            chunks += current.toString().trim()
        }
        return chunks
    }
}

data class LlmGenerationParams(
    val threads: Int = 4,
    val contextSize: Int = 4096,
    val temperature: Float = 0.3f
)

data class LlmGenerationResult(
    val contentMarkdown: String,
    val tokensPerSec: Float
)

interface LocalLlmEngine {
    val backendName: String
    fun isNativeRuntimeAvailable(): Boolean
    suspend fun generateSummary(
        model: LocalModelEntity,
        systemInstruction: String,
        userPromptTemplate: String,
        transcriptText: String,
        params: LlmGenerationParams,
        onProgress: (stage: String, percent: Int, tokPerSec: Float) -> Unit
    ): LlmGenerationResult
    fun release()
}

/**
 * llama.cpp local GGUF engine with ARM64 NEON CPU configuration and automatic Map-Reduce chunking
 * for long transcripts. Integrates cleanly with native llama-android bindings bundled via app/libs.
 */
class LlamaCppLlmEngine : LocalLlmEngine {
    override val backendName: String = "llama.cpp (CPU NEON)"

    private var activeNativeHandle: Any? = null

    override fun isNativeRuntimeAvailable(): Boolean {
        return findNativeBridgeClass() != null
    }

    private fun findNativeBridgeClass(): Class<*>? {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                add("net.ladenthin.llama.LlamaModel")
            }
            add("de.kherud.llama.LlamaModel")
            add("dev.ffmpegkit.llama.Llama")
            add("io.github.ljcamargo.llamacpp.LlamaAndroid")
        }
        for (name in candidates) {
            val cls = runCatching { Class.forName(name) }.getOrNull()
            if (cls != null) return cls
        }
        return null
    }

    override suspend fun generateSummary(
        model: LocalModelEntity,
        systemInstruction: String,
        userPromptTemplate: String,
        transcriptText: String,
        params: LlmGenerationParams,
        onProgress: (stage: String, percent: Int, tokPerSec: Float) -> Unit
    ): LlmGenerationResult = withContext(Dispatchers.Default) {
        val file = File(model.localPath)
        val header = GgufHeaderParser.inspect(file)
        if (!header.isValid) {
            error("El archivo del modelo no es un GGUF válido: ${header.summaryLabel}")
        }

        val bridgeClass = findNativeBridgeClass()
            ?: throw NativeRuntimeMissingException(
                "El motor nativo llama.cpp no está disponible en esta arquitectura."
            )

        val chunks = TranscriptChunker.splitIntoTokenSafeChunks(transcriptText, params.contextSize)
        onProgress("Cargando ${model.displayName} (${header.summaryLabel})…", 8, 0f)

        val startTimeNs = System.nanoTime()
        var generatedTokensTotal = 0

        try {
            if (chunks.size == 1) {
                val prompt = buildFullPrompt(systemInstruction, userPromptTemplate, chunks.first())
                onProgress("Generando resumen…", 35, 0f)
                val output = runSingleCompletion(bridgeClass, file.absolutePath, prompt, params)
                generatedTokensTotal += TranscriptChunker.estimateTokens(output)
                val elapsedSec = ((System.nanoTime() - startTimeNs) / 1e9f).coerceAtLeast(0.1f)
                val tps = generatedTokensTotal / elapsedSec
                onProgress("Resumen completado", 100, tps)
                return@withContext LlmGenerationResult(output.trim(), tps)
            }

            // Hierarchical Map-Reduce for long sessions exceeding n_ctx
            val partials = mutableListOf<String>()
            chunks.forEachIndexed { idx, chunk ->
                coroutineContext.ensureActive()
                val pct = 15 + ((idx.toFloat() / (chunks.size + 1)) * 65f).toInt()
                val elapsedSec = ((System.nanoTime() - startTimeNs) / 1e9f).coerceAtLeast(0.1f)
                val currentTps = if (generatedTokensTotal > 0) generatedTokensTotal / elapsedSec else 0f
                onProgress("Resumiendo bloque ${idx + 1}/${chunks.size}…", pct, currentTps)

                val mapPrompt = buildFullPrompt(
                    systemInstruction = systemInstruction,
                    template = "Resume de forma fiel y densa este fragmento (${idx + 1}/${chunks.size}) conservando hechos, nombres y acuerdos:\n\n{{TRANSCRIPCION}}",
                    transcript = chunk
                )
                val partial = runSingleCompletion(bridgeClass, file.absolutePath, mapPrompt, params)
                generatedTokensTotal += TranscriptChunker.estimateTokens(partial)
                partials += partial.trim()
            }

            coroutineContext.ensureActive()
            onProgress("Sintetizando resumen final…", 86, generatedTokensTotal / ((System.nanoTime() - startTimeNs) / 1e9f).coerceAtLeast(0.1f))

            val combined = partials.mapIndexed { i, p -> "### Bloque ${i + 1}\n$p" }.joinToString("\n\n")
            val reducePrompt = buildFullPrompt(systemInstruction, userPromptTemplate, combined)
            val finalOutput = runSingleCompletion(bridgeClass, file.absolutePath, reducePrompt, params)
            generatedTokensTotal += TranscriptChunker.estimateTokens(finalOutput)
            val totalSec = ((System.nanoTime() - startTimeNs) / 1e9f).coerceAtLeast(0.1f)
            val finalTps = generatedTokensTotal / totalSec
            onProgress("Resumen completado", 100, finalTps)
            LlmGenerationResult(finalOutput.trim(), finalTps)
        } finally {
            release()
        }
    }

    private fun buildFullPrompt(
        systemInstruction: String,
        template: String,
        transcript: String
    ): String {
        val body = if (template.contains("{{TRANSCRIPCION}}")) {
            template.replace("{{TRANSCRIPCION}}", transcript)
        } else {
            "$template\n\n$transcript"
        }
        return "<|system|>\n$systemInstruction\n<|user|>\n$body\n<|assistant|>\n"
    }

    private fun runSingleCompletion(
        bridgeClass: Class<*>,
        modelPath: String,
        prompt: String,
        params: LlmGenerationParams
    ): String {
        val pkg = bridgeClass.`package`?.name.orEmpty()
        if (pkg == "net.ladenthin.llama" || pkg == "de.kherud.llama") {
            val modelParamsCls = Class.forName("$pkg.ModelParameters")
            val modelParams = modelParamsCls.getDeclaredConstructor().newInstance()
            invokeSetterIfPresent(modelParams, "setModelFilePath", String::class.java, modelPath)
            invokeSetterIfPresent(modelParams, "setModel", String::class.java, modelPath)
            invokeSetterIfPresent(modelParams, "setNThreads", Int::class.javaPrimitiveType, params.threads)
            invokeSetterIfPresent(modelParams, "setThreads", Int::class.javaPrimitiveType, params.threads)
            invokeSetterIfPresent(modelParams, "setNCtx", Int::class.javaPrimitiveType, params.contextSize)
            invokeSetterIfPresent(modelParams, "setCtxSize", Int::class.javaPrimitiveType, params.contextSize)

            val model = runCatching {
                bridgeClass.getConstructor(modelParamsCls).newInstance(modelParams)
            }.getOrElse {
                bridgeClass.getConstructor(File::class.java, modelParamsCls).newInstance(File(modelPath), modelParams)
            }
            activeNativeHandle = model

            val inferParamsCls = Class.forName("$pkg.InferenceParameters")
            val inferParams = inferParamsCls.getConstructor(String::class.java).newInstance(prompt)
            invokeSetterIfPresent(inferParams, "setTemperature", Float::class.javaPrimitiveType, params.temperature)
            val out = bridgeClass.getMethod("complete", inferParamsCls).invoke(model, inferParams) as String
            runCatching { bridgeClass.getMethod("close").invoke(model) }
            activeNativeHandle = null
            return out
        }
        throw NativeRuntimeMissingException(
            "Se detectó ${bridgeClass.simpleName}, pero requiere adaptador específico en LlamaCppLlmEngine."
        )
    }

    private fun invokeSetterIfPresent(target: Any, methodName: String, argType: Class<*>?, value: Any) {
        if (argType == null) return
        runCatching {
            target.javaClass.getMethod(methodName, argType).invoke(target, value)
        }
    }

    override fun release() {
        val handle = activeNativeHandle ?: return
        activeNativeHandle = null
        runCatching { handle.javaClass.getMethod("close").invoke(handle) }
    }
}
