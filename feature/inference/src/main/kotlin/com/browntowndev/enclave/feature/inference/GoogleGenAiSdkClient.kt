package com.browntowndev.enclave.feature.inference

import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.port.inference.InferenceEvent
import com.browntowndev.enclave.domain.port.inference.LoggingPort
import com.google.genai.Caches
import com.google.genai.Client
import com.google.genai.Models
import com.google.genai.types.Content
import com.google.genai.types.CreateCachedContentConfig
import com.google.genai.types.DeleteCachedContentConfig
import com.google.genai.types.FunctionCall
import com.google.genai.types.GenerateContentConfig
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
) : GoogleGenAiSdkClient {
    companion object {
        private const val TAG = "GoogleGenAiSdkClient"
    }

    // Secondary constructor to maintain compatibility with existing tests
    constructor(
        modelsApiProvider: () -> Models,
        modelType: ModelType,
        loggingPort: LoggingPort,
        @Suppress("UnusedPrivateParameter", "UnusedPrivateProperty") dummy: Unit = Unit,
    ) : this(
        clientProvider = { throw UnsupportedOperationException("Caches require Client, but only Models provider was supplied") },
        modelType = modelType,
        loggingPort = loggingPort,
    ) {
        _modelsApiOverride = modelsApiProvider
    }

    private var _modelsApiOverride: (() -> Models)? = null

    private val client: Client get() = clientProvider()
    private val modelsApi: Models get() = _modelsApiOverride?.invoke() ?: client.models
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

    @Suppress("NestedBlockDepth")
    override suspend fun generateContentStream(
        modelId: String,
        contents: List<Content>,
        config: GenerateContentConfig,
        allowToolCall: Boolean,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): GoogleSdkResult {
        logRequestDetails(modelId, contents)

        var emittedAny = false
        var outputTextDeltaCount = 0
        var lastFunctionCall: FunctionCall? = null
        var assistantContent: Content? = null
        var finishReason: String? = null
        var promptTokens: Int? = null
        var completionTokens: Int? = null
        var cachedContentTokens: Int? = null
        var thoughtsTokens: Int? = null

        try {
            runInterruptible(Dispatchers.IO) {
                modelsApi.generateContentStream(modelId, contents, config)
            }.use { responseStream ->
                val iterator = responseStream.iterator()
                while (currentCoroutineContext().isActive && runInterruptible(Dispatchers.IO) { iterator.hasNext() }) {
                    val response = runInterruptible(Dispatchers.IO) { iterator.next() }

                    response.usageMetadata().orElse(null)?.let { meta ->
                        meta.promptTokenCount().ifPresent { promptTokens = it }
                        meta.candidatesTokenCount().ifPresent { completionTokens = it }
                        meta.cachedContentTokenCount().ifPresent { cachedContentTokens = it }
                        meta.thoughtsTokenCount().ifPresent { thoughtsTokens = it }
                    }

                    response.candidates().orElse(emptyList()).forEach { candidate ->
                        finishReason = candidate.finishReason().map { it.toString() }.orElse(finishReason)
                        val content = candidate.content().orElse(null)
                        if (content != null) {
                            assistantContent = content
                            content.parts().orElse(emptyList()).forEach { part ->
                                val text = part.text().orElse("")
                                if (text.isNotBlank()) {
                                    emittedAny = true
                                    if (part.thought().orElse(false)) {
                                        emitEvent(InferenceEvent.Thinking(text, modelType))
                                    } else {
                                        outputTextDeltaCount++
                                        emitEvent(InferenceEvent.PartialResponse(text, modelType))
                                    }
                                }
                            }
                        }
                    }
                    lastFunctionCall = response.functionCalls()?.firstOrNull() ?: lastFunctionCall

                    val responseText = response.text().orEmpty()
                    if (responseText.isNotBlank() && !emittedAny) {
                        outputTextDeltaCount++
                        emitEvent(InferenceEvent.PartialResponse(responseText, modelType))
                        emittedAny = true
                    }
                }
            }
            // A function call is a complete unit even when the terminal chunk is lost, so it
            // exempts the guard. Everything else without a finish reason — including
            // thinking-only (CoT) streams and zero-delta streams — is a truncated turn.
            // The message must contain "stream ended unexpectedly" so retry classification
            // treats it as transient.
            if (finishReason == null && lastFunctionCall == null && currentCoroutineContext().isActive) {
                loggingPort.warning(
                    TAG,
                    "Gemini stream ended without finishReason model=$modelId " +
                        "outputTextDeltas=$outputTextDeltaCount emittedAny=$emittedAny",
                )
                throw RuntimeException(
                    "Model stream ended unexpectedly without finish signal (provider=Google model=$modelId)",
                )
            }
        } catch (e: Exception) {
            // ENC-269 (canon E2): propagate without logging; the boundary records
            // exceptional failures exactly once. Cancellation also flows through
            // here and must never be error-logged.
            throw e
        }

        return GoogleSdkResult(
            emittedAny = emittedAny,
            functionCall = lastFunctionCall,
            assistantContent = assistantContent,
            finishReason = finishReason,
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            cachedContentTokens = cachedContentTokens,
            thoughtsTokens = thoughtsTokens,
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
