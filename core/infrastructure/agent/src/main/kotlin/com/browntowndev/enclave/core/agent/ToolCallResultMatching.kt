package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult

private const val NO_RESULT_JSON =
    """{"error":"Tool execution returned no result for this call"}"""

/**
 * Pairs each started call with its result by [AgentToolResult.callId], in call
 * order. A call with no matching result gets a synthetic soft-failure result
 * so every started call still emits exactly one finished event.
 */
internal fun matchToolResults(
    calls: List<AgentToolCall>,
    results: List<AgentToolResult>,
): List<Pair<AgentToolCall, AgentToolResult>> {
    val resultsByCallId = results.associateBy { it.callId }
    return calls.map { call ->
        val result =
            resultsByCallId[call.callId]
                ?: AgentToolResult(
                    callId = call.callId,
                    resultJson = NO_RESULT_JSON,
                    truncated = false,
                    softFailure = true,
                )
        call to result
    }
}
