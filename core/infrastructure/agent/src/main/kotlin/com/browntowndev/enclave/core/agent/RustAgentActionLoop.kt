package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.AgentLoopConfig
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.AgentSummaryRequest
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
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

    internal class ActionLoopState(
        val engine: FfiAgentEngine,
        val session: FfiSession,
        val host: AgentLoopHostCallbacks,
        val config: AgentLoopConfig,
    ) {
        var lastModelTurnError: Throwable? = null

        // ENC-1226: steer fed to the engine but not yet folded into a CallModel.
        var submittedSteer: CloudSteerSubmit? = null

        // ENC-1232: steer consumed at fold but not yet delivered by a successful call.
        var foldedSteer: CloudSteerSubmit? = null
    }

    suspend fun kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.runActionLoop(
        engine: FfiAgentEngine,
        session: FfiSession,
        host: AgentLoopHostCallbacks,
        config: AgentLoopConfig,
    ) {
        val state = ActionLoopState(engine, session, host, config)
        try {
            while (true) {
                emitEngineEvents(state.engine, state.session)
                val pending =
                    feedPendingCloudSteer(
                        engine = state.engine,
                        session = state.session,
                        host = state.host,
                        previouslySubmitted = state.submittedSteer,
                    )
                state.submittedSteer = pending
                val action = state.engine.nextAction(state.session)
                if (consumeFoldedCloudSteer(state.host, action, pending)) {
                    state.submittedSteer = null
                    state.foldedSteer = pending
                }
                val outcome = dispatchAction(state, action)
                if (outcome == LoopOutcome.RETURN) return
            }
        } catch (e: AgentException) {
            send(
                e.toFailedEvent(
                    message = "Agent engine failed: ${e.message ?: e.toString()}",
                    modelTurnError = state.lastModelTurnError,
                ),
            )
            state.lastModelTurnError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // A producer-block throw cancels the collecting coroutineScope job and
            // races channel-cause delivery (ENC-1202): the collector can see a
            // CancellationException while this failure escapes to the uncaught
            // handler, so production callers cannot reliably catch it. Close with
            // the cause instead so the collector deterministically receives it.
            loggingPort.error(TAG, "agent action loop failed: ${e.message ?: e.toString()}", e)
            channel.close(e)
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
        state: ActionLoopState,
        action: FfiAgentAction,
    ): LoopOutcome =
        when (action) {
            is FfiAgentAction.CallModel -> handleCallModel(state, action)
            is FfiAgentAction.ExecuteTools -> handleExecuteTools(state.engine, state.session, state.host, action)
            is FfiAgentAction.RequestSummary -> {
                handleSummaryRequest(state.engine, state.session, state.host, action)
                LoopOutcome.CONTINUE
            }
            is FfiAgentAction.Finished -> {
                drainEvents(state.engine, state.session)
                send(AgentLoopEvent.Finished)
                LoopOutcome.RETURN
            }
            is FfiAgentAction.Failed -> {
                drainEvents(state.engine, state.session)
                send(
                    action.error.toFailedEvent(
                        message = action.error.message ?: "agent failed",
                        modelTurnError = state.lastModelTurnError,
                    ),
                )
                state.lastModelTurnError = null
                LoopOutcome.RETURN
            }
            is FfiAgentAction.ManualCompactCompleted -> {
                drainEvents(state.engine, state.session)
                LoopOutcome.CONTINUE
            }
        }

    private suspend fun kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.handleCallModel(
        state: ActionLoopState,
        action: FfiAgentAction.CallModel,
    ): LoopOutcome {
        var callCompleted = false
        try {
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
                    state.config.agent.toolCallFormat,
                )
            val resp = runModelTurn(state, action, textGate) ?: return LoopOutcome.CONTINUE
            callCompleted = true
            state.lastModelTurnError = null
            val bufferedText = finishTextGate(textGate, resp)
            loggingPort.debug(TAG, "model turn raw text (${bufferedText.length} chars)")
            bufferedText.chunked(3000).forEachIndexed { i, part ->
                loggingPort.debug(TAG, "model turn raw[$i]: $part")
            }
            state.engine.submitModelResponse(
                state.session,
                resp.copy(assistantText = bufferedText.takeIf { it.isNotBlank() }).toFfi(loggingPort),
            )
            state.foldedSteer = null
            return LoopOutcome.CONTINUE
        } catch (e: CancellationException) {
            // ENC-1232: a cancel before the provider call completed never delivered the
            // folded steer. Roll it back to pending (NonCancellable) so settle degrades
            // it plain; a cancel after success keeps the consumed delivery.
            if (!callCompleted) {
                withContext(NonCancellable) { rollbackFoldedSteer(state, loggingPort) }
            }
            throw e
        }
    }

    private suspend fun kotlinx.coroutines.channels.ProducerScope<AgentLoopEvent>.runModelTurn(
        state: ActionLoopState,
        action: FfiAgentAction.CallModel,
        textGate: ModelTurnStreamGate,
    ): AgentModelTurnResult? =
        try {
            withContext(Dispatchers.IO) {
                state.host.completeModelTurn(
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
            state.lastModelTurnError = e
            try {
                reportModelTurnFailure(state.engine, state.session, textGate, e)
            } finally {
                // ENC-1232: the folded steer never reached the model. Roll it back to
                // pending: a transient retry re-folds it, a terminal failure degrades plain.
                rollbackFoldedSteer(state, loggingPort)
            }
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
        send(AgentLoopEvent.ToolCallsStarted(domainCalls))
        val results =
            withContext(Dispatchers.IO) {
                host.executeTools(domainCalls)
            }
        matchToolResults(domainCalls, results).forEach { (call, result) ->
            host.onToolResult(call.name, call.argumentsJson, result.resultJson)
            send(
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
        return try {
            engine.submitToolResults(session, results.map { it.toFfi() })
            LoopOutcome.CONTINUE
        } catch (e: AgentException) {
            send(e.toFailedEvent(message = "Failed to submit tool results: ${e.message ?: e.toString()}"))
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
