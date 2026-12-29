package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.port.inference.AgentLoopEvent
import com.browntowndev.enclave.application.port.inference.ToolStreamGatePort
import com.browntowndev.enclave.application.telemetry.Telemetry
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

// ENC-1232 (TooManyFunctions): Cohesive action-loop dispatch surface; the rollback helpers are the fold-failure counterparts of the model-turn handlers.; grouping rejected: splitting would scatter one engine loop.
@Suppress("TooManyFunctions")
/**
 * Action-loop half of [RustAgentEngineAdapter] (ENC-943 decomposition of the
 * former 186-line `execute`): dispatching engine actions to the model, tool,
 * and summary handlers lives here so the adapter stays bounded.
 */
internal class RustAgentActionLoop(
    private val loggingPort: LoggingPort,
    private val toolStreamGatePort: ToolStreamGatePort,
    private val telemetry: Telemetry,
) {
    companion object {
        private const val TAG = "RustAgentEngineAdapter"
    }

    private class ActionLoopState(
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
                        loggingPort = loggingPort,
                        telemetry = telemetry,
                    )
                state.submittedSteer = pending
                val action = state.engine.nextAction(state.session)
                if (
                    consumeFoldedCloudSteer(
                        host = state.host,
                        action = action,
                        pending = pending,
                        loggingPort = loggingPort,
                        telemetry = telemetry,
                    )
                ) {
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
            val bufferedText = finishTextGate(textGate, resp)
            loggingPort.debug(TAG, "model turn raw text (${bufferedText.length} chars)")
            bufferedText.chunked(3000).forEachIndexed { i, part ->
                loggingPort.debug(TAG, "model turn raw[$i]: $part")
            }
            state.engine.submitModelResponse(
                state.session,
                resp.copy(assistantText = bufferedText.takeIf { it.isNotBlank() }).toFfi(loggingPort),
            )
            // ENC-1232: the engine received the response, so the folded steer is
            // delivered. Only now may the no-rollback decision be taken.
            state.foldedSteer = null
            state.lastModelTurnError = null
            return LoopOutcome.CONTINUE
        } catch (e: CancellationException) {
            // ENC-1232: any failure before submitModelResponse succeeded means the
            // engine never received the response; roll the folded steer back.
            rollbackSuppressingOnto(state, e)
            throw e
        } catch (e: Throwable) {
            rollbackSuppressingOnto(state, e)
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
                    // ENC-1239: lifecycle signals (e.g. a steered slice's answer
                    // stream boundary) enqueue on this same channel, behind the
                    // tokens the slice already streamed, so the collector
                    // forwards them in emission order. F1: flush gate-held text
                    // first, so the signal never enqueues ahead of held slice
                    // text the gate has not emitted yet.
                    onLifecycleEvent = { lifecycle ->
                        textGate.flushHeldText { emitted ->
                            channel.send(AgentLoopEvent.TextToken(emitted))
                        }
                        channel.send(AgentLoopEvent.ModelTurnLifecycle(lifecycle))
                    },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            state.lastModelTurnError = e
            var reportError: Throwable? = null
            try {
                reportModelTurnFailure(state.engine, state.session, textGate, e)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                reportError = t
            }
            // ENC-1232: the folded steer never reached the model. Roll it back to
            // pending: a transient retry re-folds it, a terminal failure degrades plain.
            rollbackSuppressingOnto(state, reportError ?: e)
            if (reportError != null) throw reportError
            null
        }

    /**
     * Rolls the folded steer back to pending host-side. Clears [ActionLoopState.foldedSteer]
     * only after the host call returns normally, so a failed attempt stays retryable by a
     * later path. Cancellation propagates silently; other exceptions are logged and
     * swallowed (the steer stays marked folded); Errors propagate.
     */
    private suspend fun rollbackFoldedSteer(state: ActionLoopState) {
        val folded = state.foldedSteer ?: return
        try {
            state.host.onCloudSteerFoldFailed(folded.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loggingPort.error(
                TAG,
                "cloud steer rollback failed for ${folded.id}: ${e.message ?: e.toString()}",
                e,
            )
            return
        }
        state.foldedSteer = null
    }

    /**
     * Runs the rollback under [NonCancellable] and suppresses any rollback failure onto
     * [original], so the provider failure or cancellation is never masked or replaced.
     */
    private suspend fun rollbackSuppressingOnto(
        state: ActionLoopState,
        original: Throwable,
    ) {
        try {
            withContext(NonCancellable) { rollbackFoldedSteer(state) }
        } catch (e: CancellationException) {
            throw e
        } catch (rollbackError: Throwable) {
            if (rollbackError !== original) {
                original.addSuppressed(rollbackError)
            }
        }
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
