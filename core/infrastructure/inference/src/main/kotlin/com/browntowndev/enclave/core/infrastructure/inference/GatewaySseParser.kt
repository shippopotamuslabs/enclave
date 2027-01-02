package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnUsage
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * SSE parser for the normalized gateway stream (ENC-1504): one JSON
 * object per `data:` line, discriminated by its `type` field
 * (`text_delta`, `thinking_delta`, `tool_call_delta`, `tool_call`,
 * `usage`, `done`, `error`). The `event:` line is ignored; the payload
 * type is authoritative. Unknown event types are ignored for forward
 * compatibility, and malformed lines are skipped, never thrown — a bad
 * chunk must not crash the turn (mirrors the former Provided parser's
 * tolerance). Final `tool_call` events override the matching
 * delta-assembled call (by id, then name, then position); calls seen
 * only as deltas are retained.
 */
internal class GatewaySseParser {
    internal class TrackedToolCall(
        var id: String? = null,
        var name: String? = null,
        val arguments: StringBuilder = StringBuilder(),
        var thoughtSignature: String? = null,
    )

    internal class SseState {
        val text = StringBuilder()
        val reasoning = StringBuilder()
        val deltaToolCalls = mutableMapOf<Int, TrackedToolCall>()
        var lastToolCallIndex: Int? = null
        val finalToolCalls = mutableListOf<AgentRawToolCall>()
        var finishReason: String? = null
        var resolvedModelId: String? = null
        var usage: AgentModelTurnUsage? = null
        var sawDone = false
        var errorCode: String? = null
        var errorMessage: String? = null
    }

    /** Returns true when the stream is terminal (`done` or `error` seen). */
    suspend fun processSseLine(
        line: String,
        state: SseState,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
    ): Boolean {
        val payload = dataPayload(line) ?: return false
        val event = parseGatewayEvent(payload) ?: return false
        return when (val type = event.gatewayString("type")) {
            "text_delta" -> {
                applyTextDelta(event, state.text, onTextToken)
                false
            }
            "thinking_delta" -> {
                applyTextDelta(event, state.reasoning, onThinkingToken)
                false
            }
            "tool_call_delta" -> {
                applyGatewayToolCallDelta(event, state)
                false
            }
            "tool_call" -> {
                applyGatewayFinalToolCall(event, state)
                false
            }
            "usage" -> {
                applyGatewayUsage(event, state)
                false
            }
            "done" -> {
                applyGatewayDone(event, state)
                true
            }
            "error" -> {
                state.errorCode = event.gatewayString("code")
                state.errorMessage = event.gatewayString("message")
                true
            }
            else -> {
                DebugLog.d(TAG, "Ignoring unknown gateway stream event type: $type")
                false
            }
        }
    }

    suspend fun SseState.toResult(includeProvidedOnlyCodes: Boolean): AgentModelTurnResult {
        val failure =
            when {
                !currentCoroutineContext().isActive ->
                    CancellationException("Gateway inference cancelled")
                else -> gatewayErrorException(includeProvidedOnlyCodes)
            } ?: if (!sawDone) ProvidedInferenceException.StreamEndedUnexpectedly() else null
        failure?.let { throw it }
        val calls = mergedGatewayToolCalls()
        return AgentModelTurnResult(
            assistantText = text.toString().takeIf { it.isNotBlank() },
            toolCalls = calls,
            finishReason = ProviderFinishReasonMapper.fromGateway(finishReason, calls.isNotEmpty()),
            providerReasoningContent = reasoning.toString().takeIf { it.isNotBlank() },
            resolvedModelId = resolvedModelId,
            usage = usage,
        )
    }

    /**
     * Consumes a live gateway SSE [response] body line by line until a
     * terminal event or EOF and assembles the turn result.
     */
    suspend fun consumeSse(
        response: Response,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        includeProvidedOnlyCodes: Boolean,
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
        return state.toResult(includeProvidedOnlyCodes)
    }

    private fun SseState.gatewayErrorException(includeProvidedOnlyCodes: Boolean): ProvidedInferenceException? =
        errorCode?.let { code ->
            mapProxyErrorByCode(
                status = 0,
                code = code,
                fallbackCode = if (includeProvidedOnlyCodes) "provided_upstream_error" else "byok_upstream_error",
                includeProvidedOnlyCodes = includeProvidedOnlyCodes,
            )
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

    private companion object {
        const val TAG = "GatewayInference"
    }
}

private fun dataPayload(line: String): String? {
    val trimmed = line.trim()
    if (!trimmed.startsWith("data:")) return null
    val payload = trimmed.removePrefix("data:").trim()
    return payload.takeIf { it.isNotEmpty() && it != "[DONE]" }
}

private fun parseGatewayEvent(payload: String): JsonObject? =
    try {
        Json.parseToJsonElement(payload) as? JsonObject
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        DebugLog.d("GatewayInference", "Skipping malformed gateway SSE event: ${e.message}")
        null
    }

private suspend fun applyTextDelta(
    event: JsonObject,
    sink: StringBuilder,
    onToken: suspend (String) -> Unit,
) {
    event.gatewayString("text")?.takeIf { it.isNotEmpty() }?.let { chunkText ->
        sink.append(chunkText)
        onToken(chunkText)
    }
}

private fun applyGatewayToolCallDelta(
    event: JsonObject,
    state: GatewaySseParser.SseState,
) {
    val index =
        event.gatewayInt("index")
            ?: state.lastToolCallIndex
            ?: (
                state.deltaToolCalls.keys
                    .maxOrNull()
                    ?.plus(1) ?: 0
            )
    val tracked = state.deltaToolCalls.getOrPut(index) { GatewaySseParser.TrackedToolCall() }
    event.gatewayString("id")?.takeIf { it.isNotBlank() }?.let { tracked.id = it }
    event.gatewayString("name")?.takeIf { it.isNotBlank() }?.let { tracked.name = it }
    event.gatewayString("argumentsDelta")?.let { tracked.arguments.append(it) }
    event.gatewayString("thoughtSignature")?.takeIf { it.isNotBlank() }?.let { tracked.thoughtSignature = it }
    state.lastToolCallIndex = index
}

private fun applyGatewayFinalToolCall(
    event: JsonObject,
    state: GatewaySseParser.SseState,
) {
    val name = event.gatewayString("name")?.takeIf { it.isNotBlank() } ?: return
    state.finalToolCalls +=
        AgentRawToolCall(
            id = event.gatewayString("id")?.takeIf { it.isNotBlank() },
            name = name,
            argumentsJson = event.gatewayString("arguments").orEmpty(),
            thoughtSignature = event.gatewayString("thoughtSignature")?.takeIf { it.isNotBlank() },
        )
}

private fun applyGatewayUsage(
    event: JsonObject,
    state: GatewaySseParser.SseState,
) {
    (event["usage"] as? JsonObject)?.let { parseGatewayUsage(it) }?.let { state.usage = it }
}

private fun applyGatewayDone(
    event: JsonObject,
    state: GatewaySseParser.SseState,
) {
    state.finishReason = event.gatewayString("finishReason")
    event.gatewayString("resolvedModelId")?.takeIf { it.isNotBlank() }?.let { state.resolvedModelId = it }
    state.sawDone = true
}

private fun GatewaySseParser.SseState.assembledGatewayDeltaCalls(): List<AgentRawToolCall> =
    deltaToolCalls.entries.sortedBy { it.key }.mapNotNull { (_, tracked) ->
        tracked.name?.let { name ->
            AgentRawToolCall(
                id = tracked.id,
                name = name,
                argumentsJson = tracked.arguments.toString(),
                thoughtSignature = tracked.thoughtSignature,
            )
        }
    }

/**
 * Merges final `tool_call` events into the delta-assembled calls: each
 * final overrides the first unconsumed assembled call matching by id,
 * then by name, then by position (adapters emit finals in delta
 * order). Assembled calls no final claims are retained; a delta-only
 * thought signature survives when the final carries none.
 */
private fun GatewaySseParser.SseState.mergedGatewayToolCalls(): List<AgentRawToolCall> {
    if (finalToolCalls.isEmpty()) return assembledGatewayDeltaCalls()
    val merged = assembledGatewayDeltaCalls().toMutableList()
    val consumed = mutableSetOf<Int>()
    fun firstUnconsumed(matches: (AgentRawToolCall) -> Boolean): Int? =
        merged.indices.firstOrNull { index -> index !in consumed && matches(merged[index]) }
    for (finalCall in finalToolCalls) {
        val matchIndex =
            firstUnconsumed { call -> finalCall.id != null && call.id == finalCall.id }
                ?: firstUnconsumed { call -> call.name == finalCall.name }
                ?: firstUnconsumed { true }
        if (matchIndex == null) {
            merged += finalCall
        } else {
            consumed += matchIndex
            merged[matchIndex] =
                finalCall.copy(
                    thoughtSignature = finalCall.thoughtSignature ?: merged[matchIndex].thoughtSignature,
                )
        }
    }
    return merged
}
