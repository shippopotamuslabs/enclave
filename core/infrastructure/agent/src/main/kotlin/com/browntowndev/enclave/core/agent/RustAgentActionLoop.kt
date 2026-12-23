package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.AgentLoopConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentSummaryRequest
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal enum class LoopOutcome { CONTINUE, RETURN }

/**
 * Action-loop half of [RustAgentEngineAdapter] (ENC-943 decomposition of the
 * former 186-line `execute`): dispatching engine actions to the model, tool,
 * and summary handlers lives here so the adapter stays bounded.
 */
internal class RustAgentActionLoop(
    private val loggingPort: LoggingPort,
    private val toolStreamGatePort: ToolStreamGatePort,
) {
    companion object {
        private const val TAG = "RustAgentEngineAdapter"
    }

    suspend fun kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.runActionLoop(
        engine: FfiAgentEngine,
        session: FfiSession,
        host: AgentLoopHostCallbacks,
        config: AgentLoopConfig,
    ) {
        // Uniform engine-failure policy (thermos): any AgentException
        // from an engine call in this loop surfaces as a Failed event.
        try {
            while (true) {
                emitEngineEvents(engine, session)
                val outcome = dispatchAction(engine, session, host, config, engine.nextAction(session))
                if (outcome == LoopOutcome.RETURN) return
            }
        } catch (e: AgentException) {
            send(AgentLoopEvent.Failed("Agent engine failed: ${e.message ?: e.toString()}"))
        }
    }

    private suspend fun kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.emitEngineEvents(
        engine: FfiAgentEngine,
        session: FfiSession,
    ) {
        for (ev in engine.drainEvents(session)) {
            AgentEventMapper.log(ev, loggingPort)
            AgentEventMapper.toDomain(ev)?.let { send(it) }
        }
    }

    private suspend fun kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.dispatchAction(
        engine: FfiAgentEngine,
        session: FfiSession,
        host: AgentLoopHostCallbacks,
        config: AgentLoopConfig,
        action: FfiAgentAction,
    ): LoopOutcome =
        when (action) {
            is FfiAgentAction.CallModel -> handleCallModel(engine, session, host, config, action)
            is FfiAgentAction.ExecuteTools -> handleExecuteTools(engine, session, host, action)
            is FfiAgentAction.RequestSummary -> {
                handleSummaryRequest(engine, session, host, action)
                LoopOutcome.CONTINUE
            }
            is FfiAgentAction.Finished -> {
                drainEvents(engine, session)
                send(AgentLoopEvent.Finished)
                LoopOutcome.RETURN
            }
            is FfiAgentAction.Failed -> {
                drainEvents(engine, session)
                send(AgentLoopEvent.Failed(action.error.message ?: "agent failed"))
                LoopOutcome.RETURN
            }
            is FfiAgentAction.ManualCompactCompleted -> {
                drainEvents(engine, session)
                LoopOutcome.CONTINUE
            }
        }

    private suspend fun kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.handleCallModel(
        engine: FfiAgentEngine,
        session: FfiSession,
        host: AgentLoopHostCallbacks,
        config: AgentLoopConfig,
        action: FfiAgentAction.CallModel,
    ): LoopOutcome {
        action.request.retryAfterMs?.takeIf { it > 0uL }?.let { backoffMs ->
            loggingPort.info(
                TAG,
                "model api retry backoff ${backoffMs}ms " +
                    "(attempt ${action.request.modelRetryAttempt ?: 0})",
            )
            delay(backoffMs.toLong())
        }
        val textGate =
            ModelTurnStreamGate(
                toolStreamGatePort,
                action.request.allowToolCall,
                config.agent.toolCallFormat,
            )
        val resp = runModelTurn(engine, session, host, action, textGate) ?: return LoopOutcome.CONTINUE
        val bufferedText = finishTextGate(textGate, resp)
        loggingPort.debug(TAG, "model turn raw text (${bufferedText.length} chars)")
        bufferedText.chunked(3000).forEachIndexed { i, part ->
            loggingPort.debug(TAG, "model turn raw[$i]: $part")
        }
        engine.submitModelResponse(
            session,
            resp.copy(assistantText = bufferedText.takeIf { it.isNotBlank() }).toFfi(loggingPort),
        )
        return LoopOutcome.CONTINUE
    }

    private suspend fun kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.runModelTurn(
        engine: FfiAgentEngine,
        session: FfiSession,
        host: AgentLoopHostCallbacks,
        action: FfiAgentAction.CallModel,
        textGate: ModelTurnStreamGate,
    ): AgentModelTurnResult? =
        try {
            withContext(Dispatchers.IO) {
                host.completeModelTurn(
                    sessionMessages = action.request.sessionMessages.map { it.toDomain() },
                    systemPrompt = action.request.systemPrompt,
                    activeToolNames = action.request.activeTools,
                    allowToolCall = action.request.allowToolCall,
                    contextReferenceIds = action.request.contextReferenceIds,
                    cacheHints = action.request.cacheHints,
                    transcriptRevision = action.request.providerContext.transcriptRevision.toLong(),
                    onTextToken = { text ->
                        textGate.onProviderTextChunk(text) { emitted ->
                            channel.send(AgentLoopEvent.TextToken(emitted))
                        }
                    },
                    onThinkingToken = { text ->
                        channel.send(AgentLoopEvent.ThinkingToken(text))
                    },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            reportModelTurnFailure(engine, session, textGate, e)
            null
        }

    private suspend fun kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.finishTextGate(
        textGate: ModelTurnStreamGate,
        resp: AgentModelTurnResult,
    ): String =
        textGate.finish(resp.toolCalls.isNotEmpty()) { trailing ->
            if (trailing.isNotEmpty()) {
                channel.send(AgentLoopEvent.TextToken(trailing))
            }
        }

    private fun reportModelTurnFailure(
        engine: FfiAgentEngine,
        session: FfiSession,
        textGate: ModelTurnStreamGate,
        error: Throwable,
    ) {
        val partialChars = safeBufferedTextLength(textGate)
        val report =
            ModelTurnFailureClassifier.classify(
                error = error,
                partialOutputChars = partialChars,
            )
        loggingPort.error(TAG, "model turn failed (${report.errorClass}): ${report.message}", error)
        engine.submitModelTurnFailure(session, report)
    }

    private suspend fun kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.handleExecuteTools(
        engine: FfiAgentEngine,
        session: FfiSession,
        host: AgentLoopHostCallbacks,
        action: FfiAgentAction.ExecuteTools,
    ): LoopOutcome {
        val domainCalls =
            action.calls.map { c ->
                AgentToolCall(
                    callId = c.callId,
                    name = c.name,
                    argumentsJson = c.argumentsJson,
                )
            }
        val results =
            withContext(Dispatchers.IO) {
                host.executeTools(domainCalls)
            }
        domainCalls.zip(results).forEach { (call, result) ->
            host.onToolResult(call.name, call.argumentsJson, result.resultJson)
            send(
                AgentLoopEvent.ToolCallExecuted(
                    toolName = call.name,
                    resultJson = result.resultJson,
                ),
            )
        }
        return try {
            engine.submitToolResults(session, results.map { it.toFfi() })
            LoopOutcome.CONTINUE
        } catch (e: AgentException) {
            send(AgentLoopEvent.Failed("Failed to submit tool results: ${e.message ?: e.toString()}"))
            LoopOutcome.RETURN
        }
    }

    private suspend fun handleSummaryRequest(
        engine: FfiAgentEngine,
        session: FfiSession,
        host: AgentLoopHostCallbacks,
        action: FfiAgentAction.RequestSummary,
    ) {
        val summary =
            withContext(Dispatchers.IO) {
                host.summarize(summaryRequestFrom(action.request))
            }
        engine.submitSummary(session, summary.toFfi())
    }

    private suspend fun kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.drainEvents(
        engine: FfiAgentEngine,
        session: FfiSession,
    ) =
        emitEngineEvents(engine, session)
}

internal fun summaryRequestFrom(request: FfiSummaryRequest): AgentSummaryRequest =
    AgentSummaryRequest(
        messagesToSummarize = request.messagesToSummarize.map { it.toDomain() },
        instruction = request.instruction,
        lastMessageId = request.lastMessageId,
        trigger = request.trigger.toDomain(),
        focusInstruction = request.focusInstruction,
        historyRef = request.historyRef,
        stateLedger = request.stateLedgerSnapshot?.toDomain(),
    )
