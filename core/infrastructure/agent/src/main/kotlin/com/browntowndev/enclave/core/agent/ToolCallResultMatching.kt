package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult

private const val NO_RESULT_JSON =
    """{"error":"Tool execution returned no result for this call"}"""

/**
 * Pairs each started call with its result by [AgentToolResult.callId], in call
 * order. Call-id matching stays primary (queued per id, so duplicated ids
 * hand out distinct results in order instead of collapsing to one). Hosts
 * that leave call ids blank or duplicated fall back to position: a call
 * takes the unused result at its own index when that result is not claimed
 * by another call's id, else the first unused unclaimed result. A call with
 * no matching result gets a synthetic soft-failure result so every started
 * call still emits exactly one finished event.
 */
internal fun matchToolResults(
    calls: List<AgentToolCall>,
    results: List<AgentToolResult>,
): List<Pair<AgentToolCall, AgentToolResult>> = ToolResultMatcher(calls, results).match()

private class ToolResultMatcher(
    private val calls: List<AgentToolCall>,
    private val results: List<AgentToolResult>,
) {
    private val callIds = calls.map { it.callId }.toSet()
    private val indicesByCallId = mutableMapOf<String, MutableList<Int>>()
    private val used = BooleanArray(results.size)

    init {
        results.forEachIndexed { index, result ->
            if (result.callId.isNotBlank()) {
                indicesByCallId.getOrPut(result.callId) { mutableListOf() }.add(index)
            }
        }
    }

    fun match(): List<Pair<AgentToolCall, AgentToolResult>> =
        calls.mapIndexed { position, call ->
            val result =
                (if (call.callId.isNotBlank()) takeByCallId(call.callId) else null)
                    ?: takeFallback(position, call.callId)
                    ?: AgentToolResult(
                        callId = call.callId,
                        resultJson = NO_RESULT_JSON,
                        truncated = false,
                        softFailure = true,
                    )
            call to result
        }

    private fun takeByCallId(callId: String): AgentToolResult? {
        val queue = indicesByCallId[callId] ?: return null
        while (queue.isNotEmpty()) {
            val index = queue.removeAt(0)
            if (!used[index]) {
                used[index] = true
                return results[index]
            }
        }
        return null
    }

    private fun isFallbackCandidate(
        index: Int,
        callId: String,
    ): Boolean {
        if (used[index]) return false
        val resultId = results[index].callId
        return resultId.isBlank() || resultId == callId || resultId !in callIds
    }

    private fun takeFallback(
        position: Int,
        callId: String,
    ): AgentToolResult? {
        val index =
            if (position in results.indices && isFallbackCandidate(position, callId)) {
                position
            } else {
                results.indices.firstOrNull { isFallbackCandidate(it, callId) }
            } ?: return null
        used[index] = true
        return results[index]
    }
}
