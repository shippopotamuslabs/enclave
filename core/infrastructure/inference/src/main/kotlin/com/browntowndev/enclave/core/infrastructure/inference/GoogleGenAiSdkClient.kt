package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.logging.LoggingPort
import com.google.genai.Caches
import com.google.genai.Client
import com.google.genai.Models
import com.google.genai.types.Candidate
import com.google.genai.types.Content
import com.google.genai.types.CreateCachedContentConfig
import com.google.genai.types.DeleteCachedContentConfig
import com.google.genai.types.FunctionCall
import com.google.genai.types.GenerateContentConfig
import com.google.genai.types.GenerateContentResponse
import com.google.genai.types.Part
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible

data class GoogleSdkResult(
    val emittedAny: Boolean,
    val functionCall: FunctionCall?,
    val assistantContent: Content?,
    val finishReason: String?,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val cachedContentTokens: Int? = null,
    val thoughtsTokens: Int? = null,
)

interface GoogleGenAiSdkClient {
    suspend fun generateContentStream(
        modelId: String,
        contents: List<Content>,
        config: GenerateContentConfig,
        allowToolCall: Boolean = false,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): GoogleSdkResult

    suspend fun createCachedContent(
        modelId: String,
        contents: List<Content>,
        systemInstruction: Content?,
        tools: List<com.google.genai.types.Tool>?,
        ttlSeconds: Long,
    ): String

    suspend fun deleteCachedContent(name: String)
}

internal class GoogleGenAiSdkClientImpl(
    private val clientProvider: () -> Client,
    private val modelType: ModelType,
    private val loggingPort: LoggingPort,
    private val modelsApiOverride: (() -> Models)? = null,
) : GoogleGenAiSdkClient {
    companion object {
        private const val TAG = "GoogleGenAiSdkClient"
    }

    // Test-facing constructor (ENC-774): supplies only a Models provider;
    // cache operations then fail fast from the placeholder client provider.
    constructor(
        modelsApiProvider: () -> Models,
        modelType: ModelType,
        loggingPort: LoggingPort,
    ) : this(
        clientProvider = { throw UnsupportedOperationException("Caches require Client, but only Models provider was supplied") },
        modelType = modelType,
        loggingPort = loggingPort,
        modelsApiOverride = modelsApiProvider,
    )

    private val client: Client get() = clientProvider()
    private val modelsApi: Models get() = modelsApiOverride?.invoke() ?: client.models
    private val cachesApi: Caches get() = client.caches

    override suspend fun createCachedContent(
        modelId: String,
        contents: List<Content>,
        systemInstruction: Content?,
        tools: List<com.google.genai.types.Tool>?,
        ttlSeconds: Long,
    ): String =
        runInterruptible(Dispatchers.IO) {
            val builder =
                CreateCachedContentConfig
                    .builder()
                    .contents(contents)
                    .ttl(java.time.Duration.ofSeconds(ttlSeconds))

            if (systemInstruction != null) {
                builder.systemInstruction(systemInstruction)
            }
            if (!tools.isNullOrEmpty()) {
                builder.tools(tools)
            }

            val result = cachesApi.create(modelId, builder.build())
            result.name().orElseThrow {
                IllegalStateException("CachedContent creation failed to return resource name")
            }
        }

    override suspend fun deleteCachedContent(name: String) {
        runInterruptible(Dispatchers.IO) {
            cachesApi.delete(name, DeleteCachedContentConfig.builder().build())
        }
    }

    override suspend fun generateContentStream(
        modelId: String,
        contents: List<Content>,
        config: GenerateContentConfig,
        allowToolCall: Boolean,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): GoogleSdkResult {
        logRequestDetails(modelId, contents)

        val state = StreamAccumulation()
        runInterruptible(Dispatchers.IO) {
            modelsApi.generateContentStream(modelId, contents, config)
        }.use { responseStream ->
            val iterator = responseStream.iterator()
            while (currentCoroutineContext().isActive && runInterruptible(Dispatchers.IO) { iterator.hasNext() }) {
                val response = runInterruptible(Dispatchers.IO) { iterator.next() }
                processStreamResponse(response = response, state = state, emitEvent = emitEvent)
            }
        }
        requireStreamFinishSignal(state = state, modelId = modelId)

        return GoogleSdkResult(
            emittedAny = state.emittedAny,
            functionCall = state.lastFunctionCall,
            assistantContent = state.assistantContent,
            finishReason = state.finishReason,
            promptTokens = state.promptTokens,
            completionTokens = state.completionTokens,
            cachedContentTokens = state.cachedContentTokens,
            thoughtsTokens = state.thoughtsTokens,
        )
    }

    private class StreamAccumulation {
        var emittedAny = false
        var outputTextDeltaCount = 0
        var lastFunctionCall: FunctionCall? = null
        var assistantContent: Content? = null
        var finishReason: String? = null
        var promptTokens: Int? = null
        var completionTokens: Int? = null
        var cachedContentTokens: Int? = null
        var thoughtsTokens: Int? = null
    }

    private suspend fun processStreamResponse(
        response: GenerateContentResponse,
        state: StreamAccumulation,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ) {
        accumulateUsageMetadata(response = response, state = state)
        response.candidates().orElse(emptyList()).forEach { candidate ->
            processCandidate(candidate = candidate, state = state, emitEvent = emitEvent)
        }
        state.lastFunctionCall = response.functionCalls()?.firstOrNull() ?: state.lastFunctionCall
        emitFallbackResponseText(response = response, state = state, emitEvent = emitEvent)
    }

    private fun accumulateUsageMetadata(
        response: GenerateContentResponse,
        state: StreamAccumulation,
    ) {
        response.usageMetadata().orElse(null)?.let { meta ->
            meta.promptTokenCount().ifPresent { state.promptTokens = it }
            meta.candidatesTokenCount().ifPresent { state.completionTokens = it }
            meta.cachedContentTokenCount().ifPresent { state.cachedContentTokens = it }
            meta.thoughtsTokenCount().ifPresent { state.thoughtsTokens = it }
        }
    }

    private suspend fun processCandidate(
        candidate: Candidate,
        state: StreamAccumulation,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ) {
        state.finishReason =
            candidate.finishReason().map { it.toString() }.orElse(state.finishReason)
        val content = candidate.content().orElse(null) ?: return
        state.assistantContent = content
        content.parts().orElse(emptyList()).forEach { part ->
            processCandidatePart(part = part, state = state, emitEvent = emitEvent)
        }
    }

    private suspend fun processCandidatePart(
        part: Part,
        state: StreamAccumulation,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ) {
        val text = part.text().orElse("")
        if (text.isBlank()) return
        state.emittedAny = true
        if (part.thought().orElse(false)) {
            emitEvent(InferenceEvent.Thinking(text, modelType))
        } else {
            state.outputTextDeltaCount++
            emitEvent(InferenceEvent.PartialResponse(text, modelType))
        }
    }

    private suspend fun emitFallbackResponseText(
        response: GenerateContentResponse,
        state: StreamAccumulation,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ) {
        val responseText = response.text().orEmpty()
        if (responseText.isBlank() || state.emittedAny) return
        state.outputTextDeltaCount++
        emitEvent(InferenceEvent.PartialResponse(responseText, modelType))
        state.emittedAny = true
    }

    private suspend fun requireStreamFinishSignal(
        state: StreamAccumulation,
        modelId: String,
    ) {
        // A function call is a complete unit even when the terminal chunk is lost, so it
        // exempts the guard. Everything else without a finish reason — including
        // thinking-only (CoT) streams and zero-delta streams — is a truncated turn.
        // The message must contain "stream ended unexpectedly" so retry classification
        // treats it as transient.
        val missingFinishSignal =
            state.finishReason == null &&
                state.lastFunctionCall == null &&
                currentCoroutineContext().isActive
        if (!missingFinishSignal) return
        loggingPort.warning(
            TAG,
            "Gemini stream ended without finishReason model=$modelId " +
                "outputTextDeltas=${state.outputTextDeltaCount} emittedAny=${state.emittedAny}",
        )
        throw RuntimeException(
            "Model stream ended unexpectedly without finish signal (provider=Google model=$modelId)",
        )
    }

    private fun logRequestDetails(
        modelId: String,
        contents: List<Content>,
    ) {
        var totalTextLength = 0
        var imageCount = 0
        val imageDetails = mutableListOf<String>()

        contents.forEach { content ->
            content.parts().ifPresent { parts ->
                parts.forEach { part ->
                    part.text().ifPresent { totalTextLength += it.length }
                    part.inlineData().ifPresent { inlineData ->
                        imageCount++
                        imageDetails.add("inline(mime=${inlineData.mimeType()})")
                    }
                    part.fileData().ifPresent { fileData ->
                        imageCount++
                        imageDetails.add("file(mime=${fileData.mimeType()}, uri=${fileData.fileUri()})")
                    }
                }
            }
        }

        loggingPort.info(
            TAG,
            "Gemini SDK Request: model=$modelId, promptTextLen=$totalTextLength, images=$imageCount, details=$imageDetails",
        )
    }
}
