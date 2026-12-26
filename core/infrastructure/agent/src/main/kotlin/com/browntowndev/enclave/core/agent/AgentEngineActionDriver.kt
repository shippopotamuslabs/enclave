package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.inference.AgentLoopAgentConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.toAgentLoopMessages
import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

data class AgentEngineRuntimeConfig(
    val toolResultBudgetRelaxedBytes: ULong,
    val preflightTokenThreshold: UInt?,
    val retentionWindowTokens: UInt,
    val maxModelRequestsPerTurn: UInt,
    val enableLoopHooks: Boolean,
    val enablePendingWorkGuard: Boolean,
)

class AgentEngineActionDriver {
    fun mapConfigToFfi(config: AgentLoopAgentConfig): AgentEngineRuntimeConfig =
        AgentEngineRuntimeConfig(
            toolResultBudgetRelaxedBytes = config.toolResultBudgetRelaxedBytes,
            preflightTokenThreshold = config.preflightTokenThreshold,
            retentionWindowTokens = config.retentionWindowTokens,
            maxModelRequestsPerTurn = config.maxModelRequestsPerTurn,
            enableLoopHooks = config.enableLoopHooks,
            enablePendingWorkGuard = config.enablePendingWorkGuard,
        )

    fun execute(
        initialMessages: List<ChatMessage>,
        actions: List<FfiAgentAction>,
        host: AgentLoopHostCallbacks,
    ): Flow<AgentLoopEvent> =
        flow {
            val loopMessages = initialMessages.toAgentLoopMessages()
            for (action in actions) {
                when (action) {
                    is FfiAgentAction.CallModel -> {
                        host.completeModelTurn(
                            sessionMessages =
                                action.request.sessionMessages
                                    .map { it.toDomainMessage() }
                                    .ifEmpty { loopMessages },
                            systemPrompt = action.request.systemPrompt,
                            activeToolNames = action.request.activeTools,
                            allowToolCall = action.request.allowToolCall,
                            contextReferenceIds = action.request.contextReferenceIds,
                            cacheHints = action.request.cacheHints,
                            transcriptRevision = action.request.providerContext.transcriptRevision.toLong(),
                            onTextToken = { emit(AgentLoopEvent.TextToken(it)) },
                            onThinkingToken = { emit(AgentLoopEvent.ThinkingToken(it)) },
                        )
                    }
                    is FfiAgentAction.ExecuteTools -> {
                        val calls =
                            action.calls.map {
                                AgentToolCall(
                                    callId = it.callId,
                                    name = it.name,
                                    argumentsJson = it.argumentsJson,
                                )
                            }
                        val results = host.executeTools(calls)
                        calls.zip(results).forEach { (call, result) ->
                            emit(AgentLoopEvent.ToolCallExecuted(call.name, result.resultJson))
                        }
                    }
                    is FfiAgentAction.Finished -> {
                        emit(AgentLoopEvent.Finished)
                        return@flow
                    }
                    is FfiAgentAction.Failed -> {
                        emit(
                            AgentLoopEvent.Failed(
                                message = action.error.toDomainMessage(),
                                cause = action.error,
                                failureKind = mapAgentExceptionKind(action.error),
                            ),
                        )
                        return@flow
                    }
                    is FfiAgentAction.ManualCompactCompleted,
                    is FfiAgentAction.RequestSummary,
                    -> Unit
                }
            }
        }
}

private fun FfiAgentMessage.toDomainMessage() =
    com.browntowndev.enclave.domain.model.inference.AgentLoopMessage(
        id = id,
        role = role.toDomainRole(),
        content = content,
        metadataJson = metadataJson,
    )

private fun AgentException.toDomainMessage(): String =
    when (this) {
        is AgentException.Internal -> detail
        is AgentException.GuardrailExceeded ->
            if (detail.isNullOrBlank()) {
                "Guardrail exceeded: $kind"
            } else {
                "Guardrail exceeded: $kind: $detail"
            }
        is AgentException.ModelStopped -> "Model stopped before completion: $reason"
        is AgentException.RepairFailed -> "Tool repair failed for '$name': $reason"
        is AgentException.CompactionFailed -> "Compaction failed (tier=$tier): $reason"
        is AgentException.InvalidTransition -> "Invalid state transition from '$from' to '$to'"
        is AgentException.ContextReferenceNotFound -> "Context reference not found: $referenceId"
        is AgentException.ModelApiUnavailable -> "Model API unavailable: $detail (attempts=$attempts)"
    }

internal fun mapAgentExceptionKind(error: AgentException): ChatInferenceFailureKind =
    when (error) {
        is AgentException.CompactionFailed -> ChatInferenceFailureKind.PROMPT_TOO_LARGE
        is AgentException.ModelStopped ->
            if (error.reason == "max_tokens") {
                ChatInferenceFailureKind.TOKEN_LIMIT
            } else {
                ChatInferenceFailureKind.MODEL_STOPPED
            }
        is AgentException.GuardrailExceeded ->
            when (error.kind) {
                "model_api_retries_exhausted" -> ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED
                "max_tool_turns", "max_turns", "max_model_requests_per_turn" -> ChatInferenceFailureKind.AGENT_LIMIT
                else -> ChatInferenceFailureKind.AGENT_LIMIT
            }
        is AgentException.ModelApiUnavailable -> ChatInferenceFailureKind.PROVIDER_UNAVAILABLE
        is AgentException.Internal,
        is AgentException.RepairFailed,
        is AgentException.InvalidTransition,
        is AgentException.ContextReferenceNotFound,
        -> ChatInferenceFailureKind.AGENT_INTERNAL
    }
