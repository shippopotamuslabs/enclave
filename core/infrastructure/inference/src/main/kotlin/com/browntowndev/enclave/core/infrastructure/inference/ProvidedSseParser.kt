package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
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
internal class ProvidedSseParser(
    private val loggingPort: LoggingPort,
) {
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
        // Terminal usage chunk: choices empty/absent, usage present.
        // Server-side metering settles from the same stream; the client
        // only needs deltas + finish signal, so usage is acknowledged.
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
        )
    }

    private fun parseChunk(payload: String): JsonObject? =
        try {
            Json.parseToJsonElement(payload) as? JsonObject
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loggingPort.debug(TAG, "Skipping malformed SSE chunk: ${e.message}")
            null
        }

    private fun applyToolCallDelta(
        element: JsonElement,
        state: SseState,
    ) {
        val obj = element as? JsonObject ?: return
        val toolCalls = state.toolCalls
        val incomingId = (obj["id"] as? JsonPrimitive)?.contentOrNull
        val fn = obj["function"] as? JsonObject
        val incomingName = (fn?.get("name") as? JsonPrimitive)?.contentOrNull
        val explicitIndex = (obj["index"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
        val lastIndex = state.lastToolCallIndex
        val lastTracked = lastIndex?.let { toolCalls[it] }
        // Index-less continuation fragments append to the most recently
        // touched call; only a delta carrying a new id/name that differs
        // from that call reserves a fresh index.
        val carriesNewCall =
            (incomingId != null && lastTracked?.id != null && incomingId != lastTracked.id) ||
                (incomingName != null && lastTracked?.name != null && incomingName != lastTracked.name)
        val index =
            explicitIndex ?: when {
                toolCalls.isEmpty() -> 0
                carriesNewCall -> (toolCalls.keys.maxOrNull() ?: -1) + 1
                lastIndex != null && toolCalls.containsKey(lastIndex) -> lastIndex
                toolCalls.size == 1 -> toolCalls.keys.single()
                else -> toolCalls.keys.maxOrNull() ?: 0
            }
        val tracked = toolCalls.getOrPut(index) { TrackedToolCall() }
        incomingId?.let { tracked.id = it }
        incomingName?.let { tracked.name = it }
        (fn?.get("arguments") as? JsonPrimitive)?.contentOrNull?.let { tracked.arguments.append(it) }
        state.lastToolCallIndex = index
    }

    private companion object {
        const val TAG = "ProvidedInference"
    }
}
