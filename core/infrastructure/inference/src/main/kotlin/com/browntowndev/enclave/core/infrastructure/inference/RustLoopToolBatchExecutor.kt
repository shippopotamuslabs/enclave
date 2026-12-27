package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.usecase.inference.AgentTurnTaintTracker
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

private const val TAG = "RustLoopInferenceService"

private const val NANOS_PER_MS = 1_000_000L

private const val OUTBOUND_TOOL_BLOCKED_JSON =
    """{"error":"outbound_tool_blocked","reason":"User declined outbound network request after private vault access."}"""

internal class RustLoopToolBatchExecutor(
    private val dispatch: RustLoopToolDispatch,
    private val loggingPort: LoggingPort,
    private val outboundToolConfirmationPort: OutboundToolConfirmationPort,
) {
internal suspend fun executeUnguardedToolBatch(
    calls: List<AgentToolCall>,
    options: GenerationOptions,
    taintTracker: AgentTurnTaintTracker,
): List<AgentToolResult> {
    val results =
        coroutineScope {
            calls
                .map { call ->
                    async(Dispatchers.IO) { dispatch.executeOneTool(call, options) }
                }.awaitAll()
        }
    calls.zip(results).forEach { (call, result) ->
        if (!result.softFailure) {
            taintTracker.recordToolCompleted(call.name)
        }
    }
    dispatch.applyHintActivationsFromToolResults(results, options)
    return results
}

internal suspend fun executeNonOutboundTools(
    nonOutboundCalls: List<IndexedValue<AgentToolCall>>,
    resultsByIndex: Array<AgentToolResult?>,
    options: GenerationOptions,
    taintTracker: AgentTurnTaintTracker,
) {
    coroutineScope {
        nonOutboundCalls
            .map { (index, call) ->
                async(Dispatchers.IO) {
                    val result = dispatch.executeOneTool(call, options)
                    if (!result.softFailure) {
                        taintTracker.recordToolCompleted(call.name)
                    }
                    index to result
                }
            }.awaitAll()
            .forEach { (index, result) -> resultsByIndex[index] = result }
    }
}

internal suspend fun executeOutboundToolsSequentially(
    outboundCalls: List<IndexedValue<AgentToolCall>>,
    resultsByIndex: Array<AgentToolResult?>,
    options: GenerationOptions,
    taintTracker: AgentTurnTaintTracker,
) {
    for ((index, call) in outboundCalls) {
        val result =
            executeOutboundTool(
                call = call,
                options = options,
                taintTracker = taintTracker,
            )
        if (!result.softFailure) {
            taintTracker.recordToolCompleted(call.name)
        }
        resultsByIndex[index] = result
    }
}

internal suspend fun executeOutboundTool(
    call: AgentToolCall,
    options: GenerationOptions,
    taintTracker: AgentTurnTaintTracker,
): AgentToolResult {
    if (!taintTracker.requiresOutboundConfirmation(call.name)) {
        return dispatch.executeOneTool(call, options)
    }
    val startedNanos = System.nanoTime()
    val approved = outboundToolConfirmationPort.requestConfirmation(options.chatId, call.name)
    if (approved) {
        return dispatch.executeOneTool(call, options)
    }
    loggingPort.warning(TAG, "Blocked tainted outbound tool call tool=${call.name}")
    return blockedOutboundToolResult(call, durationMs = (System.nanoTime() - startedNanos) / NANOS_PER_MS)
}

internal fun blockedOutboundToolResult(
    call: AgentToolCall,
    durationMs: Long? = null,
): AgentToolResult =
    AgentToolResult(
        callId = call.callId,
        resultJson = OUTBOUND_TOOL_BLOCKED_JSON,
        truncated = false,
        softFailure = true,
        durationMs = durationMs,
    )
}
