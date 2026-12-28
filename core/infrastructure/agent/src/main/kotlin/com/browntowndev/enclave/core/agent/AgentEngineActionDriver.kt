package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.chat.ChatMessage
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
                            // ENC-1239: same channel as the tokens, in emission order.
                            onLifecycleEvent = { emit(AgentLoopEvent.ModelTurnLifecycle(it)) },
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
                        emit(AgentLoopEvent.ToolCallsStarted(calls))
                        val results = host.executeTools(calls)
                        matchToolResults(calls, results).forEach { (call, result) ->
                            emit(
                                AgentLoopEvent.ToolCallFinished(
                                    callId = call.callId,
                                    toolName = call.name,
                                    resultJson = result.resultJson,
                                    softFailure = result.softFailure,
                                    truncated = result.truncated,
                                    durationMs = result.durationMs,
                                ),
                            )
                        }
                    }
                    is FfiAgentAction.Finished -> {
                        emit(AgentLoopEvent.Finished)
                        return@flow
                    }
                    is FfiAgentAction.Failed -> {
                        emit(action.error.toFailedEvent())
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
