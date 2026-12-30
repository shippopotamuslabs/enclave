package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnUsage
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import java.io.IOException
import java.math.BigDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Response
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * SSE parsing/assembly for Provided inference (ENC-1148), extracted from
 * [ProvidedInferenceServiceImpl]: the parser owns per-turn state and turns
 * upstream-controlled chunks into an [AgentModelTurnResult]. Malformed
 * elements are skipped, never thrown — a bad chunk must not crash the turn.
 */
internal class ProvidedSseParser {
    internal class TrackedToolCall(
        var id: String? = null,
        var name: String? = null,
        val arguments: StringBuilder = StringBuilder(),
    )

    internal class SseState {
        val text = StringBuilder()
        val reasoning = StringBuilder()
        val toolCalls = mutableMapOf<Int, TrackedToolCall>()
        var finishReason: String? = null
        var modelId: String? = null
        var usage: AgentModelTurnUsage? = null
        var sawDone = false
        var lastToolCallIndex: Int? = null
    }

    /** Returns true when the stream is finished ([DONE] seen). */
    suspend fun processSseLine(
        line: String,
        state: SseState,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
    ): Boolean {
        val trimmed = line.trim()
        val payload = trimmed.removePrefix("data:").trim()
        if (!trimmed.startsWith("data:") || payload.isEmpty()) return false
        if (payload == "[DONE]") {
            state.sawDone = true
            return true
        }
        val chunk = parseChunk(payload) ?: return false
        // Capture the resolved model slug reported by upstream (after any
        // routing/fallback substitution) for inference outcome telemetry.
        (chunk["model"] as? JsonPrimitive)
            ?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?.let { state.modelId = it }
        // Terminal usage chunk: choices may be empty/absent while usage is present.
        parseUsage(chunk["usage"] as? JsonObject)?.let { state.usage = it }
        val choices = chunk["choices"] as? JsonArray
        val firstChoice = choices?.firstOrNull() as? JsonObject
        // Capture finish_reason BEFORE the delta guard: a terminal chunk
        // may carry only finish_reason (e.g. "length") with no delta.
        (firstChoice?.get("finish_reason") as? JsonPrimitive)
            ?.contentOrNull
            ?.let { state.finishReason = it }
        val delta = firstChoice?.get("delta") as? JsonObject ?: return false
        (delta["content"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }?.let { chunkText ->
            state.text.append(chunkText)
            onTextToken(chunkText)
        }
        val reasoningText =
            (delta["reasoning_content"] as? JsonPrimitive)?.contentOrNull
                ?: (delta["reasoning"] as? JsonPrimitive)?.contentOrNull
        if (!reasoningText.isNullOrEmpty()) {
            state.reasoning.append(reasoningText)
            onThinkingToken(reasoningText)
        }
        (delta["tool_calls"] as? JsonArray)?.forEach { element ->
            applyToolCallDelta(element, state)
        }
        return false
    }

    suspend fun SseState.toResult(): AgentModelTurnResult {
        if (!currentCoroutineContext().isActive) {
            throw CancellationException("Provided inference cancelled")
        }
        if (finishReason == null && !sawDone) {
            throw ProvidedInferenceException.StreamEndedUnexpectedly()
        }
        val calls =
            toolCalls.entries.sortedBy { it.key }.mapNotNull { (_, tracked) ->
                tracked.name?.let { name ->
                    AgentRawToolCall(id = tracked.id, name = name, argumentsJson = tracked.arguments.toString())
                }
            }
        return AgentModelTurnResult(
            assistantText = text.toString().takeIf { it.isNotBlank() },
            toolCalls = calls,
            finishReason = ProviderFinishReasonMapper.fromProvided(finishReason, calls.isNotEmpty()),
            providerReasoningContent = reasoning.toString().takeIf { it.isNotBlank() },
            resolvedModelId = modelId,
            usage = usage,
        )
    }

    /**
     * Consumes a live SSE [response] body line by line until `[DONE]`
     * or EOF and assembles the turn result. Shared by the Provided and
     * BYOK-proxy clients (ENC-1159), which stream the same wire format.
     */
    suspend fun consumeSse(
        response: Response,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
    ): AgentModelTurnResult {
        val source = response.body.source()
        val state = SseState()
        try {
            var done = false
            while (!done) {
                val line = readSseLine(response, source) ?: break
                done = processSseLine(line, state, onTextToken, onThinkingToken)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw ProvidedInferenceException.StreamEndedUnexpectedly(e)
        }
        return state.toResult()
    }

    /**
     * Blocking read on IO, one SSE line at a time (no full buffering).
     * Cancellation handler closes the body immediately, unblocking the
     * read instead of waiting for job completion.
     */
    private suspend fun readSseLine(
        response: Response,
        source: okio.BufferedSource,
    ): String? =
        withContext(Dispatchers.IO) {
            suspendCancellableCoroutine<String?> { cont ->
                cont.invokeOnCancellation {
                    runCatching { response.body.close() }
                    runCatching { response.close() }
                }
                try {
                    if (cont.isActive) cont.resume(source.readUtf8Line()) {}
                } catch (e: Throwable) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }
        }

    private fun parseChunk(payload: String): JsonObject? =
        try {
            Json.parseToJsonElement(payload) as? JsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.d(TAG, "Skipping malformed SSE chunk: ${e.message}")
            null
        }

    private fun applyToolCallDelta(
        element: JsonElement,
        state: SseState,
) {
        val obj = element as? JsonObject ?: return
        val incomingId = (obj["id"] as? JsonPrimitive)?.contentOrNull
        val fn = obj["function"] as? JsonObject
        val incomingName = (fn?.get("name") as? JsonPrimitive)?.contentOrNull
        val explicitIndex = (obj["index"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
        val index =
            resolveToolCallIndex(
                explicitIndex = explicitIndex,
                incomingId = incomingId,
                incomingName = incomingName,
                state = state,
            )
        val tracked = state.toolCalls.getOrPut(index) { TrackedToolCall() }
        applyToolCallDeltaFields(
            tracked = tracked,
            incomingId = incomingId,
            incomingName = incomingName,
            fn = fn,
        )
        state.lastToolCallIndex = index
    }

    private fun applyToolCallDeltaFields(
        tracked: TrackedToolCall,
        incomingId: String?,
        incomingName: String?,
        fn: JsonObject?,
    ) {
        incomingId?.let { tracked.id = it }
        incomingName?.let { tracked.name = it }
        (fn?.get("arguments") as? JsonPrimitive)?.contentOrNull?.let { tracked.arguments.append(it) }
    }

    private fun resolveToolCallIndex(
        explicitIndex: Int?,
        incomingId: String?,
        incomingName: String?,
        state: SseState,
    ): Int {
        val toolCalls = state.toolCalls
        val lastIndex = state.lastToolCallIndex
        val lastTracked = lastIndex?.let { toolCalls[it] }
        // Index-less continuation fragments append to the most recently
        // touched call; only a delta carrying a new id/name that differs
        // from that call reserves a fresh index.
        val hasNewCallIdentity =
            carriesNewCall(
                incomingId = incomingId,
                incomingName = incomingName,
                lastTracked = lastTracked,
            )
        return when {
            explicitIndex != null -> explicitIndex
            toolCalls.isEmpty() -> 0
            hasNewCallIdentity -> (toolCalls.keys.maxOrNull() ?: -1) + 1
            lastIndex != null && toolCalls.containsKey(lastIndex) -> lastIndex
            toolCalls.size == 1 -> toolCalls.keys.single()
            else -> toolCalls.keys.maxOrNull() ?: 0
        }
    }

    private fun carriesNewCall(
        incomingId: String?,
        incomingName: String?,
        lastTracked: TrackedToolCall?,
    ): Boolean {
        val idDiffers =
            incomingId != null && lastTracked?.id != null && incomingId != lastTracked.id
        val nameDiffers =
            incomingName != null && lastTracked?.name != null && incomingName != lastTracked.name
        return idDiffers || nameDiffers
    }

    private companion object {
        const val TAG = "ProvidedInference"
    }
}

private fun parseUsage(usageObj: JsonObject?): AgentModelTurnUsage? {
    if (usageObj == null) return null
    val inputTokens =
        usageObj.nonNegativeInt("prompt_tokens")
            ?: usageObj.nonNegativeInt("input_tokens")
    val outputTokens =
        usageObj.nonNegativeInt("completion_tokens")
            ?: usageObj.nonNegativeInt("output_tokens")
    val cachedTokens =
        (usageObj["prompt_tokens_details"] as? JsonObject)?.nonNegativeInt("cached_tokens")
            ?: (usageObj["input_tokens_details"] as? JsonObject)?.nonNegativeInt("cached_tokens")
            ?: usageObj.nonNegativeInt("cache_read_input_tokens")
    val costUsd =
        (usageObj["cost"] as? JsonPrimitive)
            ?.contentOrNull
            ?.let { runCatching { BigDecimal(it) }.getOrNull() }
            ?.takeIf { it >= BigDecimal.ZERO }
    val hasAny = inputTokens != null || outputTokens != null || cachedTokens != null || costUsd != null
    return if (hasAny) {
        AgentModelTurnUsage(
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            cacheReadInputTokens = cachedTokens,
            reportedCostUsd = costUsd,
        )
    } else {
        null
    }
}

private fun JsonObject.nonNegativeInt(key: String): Int? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()?.takeIf { it >= 0 }
