package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.ConversationResponse
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase.SegmentKind
import com.browntowndev.enclave.core.infrastructure.inference.conversation.CompletedNativeToolTurnsProvider
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTurnTiming
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.LOCAL_TELEMETRY_PROVIDER
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.TokenCounts
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.emitInferenceExecutionOutcome
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.estimateLiteRtPromptTokens
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.estimateTokenCount
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.inferenceFailureErrorType
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.resolveLiteRtInputTelemetry
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ProducerScope

private const val TAG = "LiteRtInferenceService"

private class LiteRtSteerInterrupt : RuntimeException()

internal class LiteRtTurnState {
    var isThinking = false
    val accumulatedThought = StringBuilder()
    val accumulatedText = StringBuilder()
    var buffer = ""

    // ENC-1244: set by LiteRtSteerSession.resume immediately after setHistory
    // commits the preface (consume hit or ENC-1247 miss), before consume.
    // Once history has changed in this turn, the one-shot retry must not
    // resend the original prompt on the amended preface with the consumed
    // steer lost, so a later non-cancellation failure fails the turn instead.
    var steerPrefaceCommitted = false

    // ENC-1244: the latch deliberately survives retries within a turn; a fresh state per sendPrompt clears it.
    fun resetForRetry() {
        isThinking = false
        accumulatedThought.clear()
        accumulatedText.clear()
        buffer = ""
    }
}

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class LiteRtTurnRunner(
    private val conversationManager: ConversationManagerPort,
    private val nativeToolTurnsProvider: CompletedNativeToolTurnsProvider,
    private val processThinkingTokens: ProcessThinkingTokensUseCase,
    private val telemetrySupport: InferenceTelemetrySupport?,
    private val steerFeed: CloudTurnSteerFeed? = null,
    private val telemetry: Telemetry? = null,
) {
    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal suspend fun attemptLiteRtInference(
        scope: ProducerScope<InferenceEvent>,
        prompt: String,
        options: GenerationOptions,
        targetModelType: ModelType,
        state: LiteRtTurnState,
        retryOnFail: Boolean,
    ) {
        val captureContext = telemetrySupport?.captureContext(options)
        val attemptStartedAtMs = System.currentTimeMillis()
        try {
            runLiteRtConversationTurn(
                scope = scope,
                prompt = prompt,
                options = options,
                targetModelType = targetModelType,
                state = state,
                captureContext = captureContext,
            )
        } catch (e: SteerRetractedCancellationException) {
            // ENC-1258: no Finished cleanup send on this path (unlike the
            // user-stop catch below): no session cancel pre-settles the turn,
            // so Finished would settle it Finished before the driver cancel
            // settle. Rethrow bare; TurnSession.execute settles Cancelled.
            throw e
        } catch (e: CancellationException) {
            // Native cancelProcess() and coroutine cancellation both surface as
            // CancellationException on JVM. Emit Finished for UI cleanup; rethrow
            // for structured concurrency. Do not call cancelProcess() here — that
            // would bump the epoch and break a newer in-flight request.
            DebugLog.i(
                TAG,
                "LiteRT inference cancelled for modelType=$targetModelType\n${e.stackTraceToString()}",
            )
            scope.send(InferenceEvent.Finished(targetModelType))
            throw e
        } catch (e: LiteRtSteerRecreateException) {
            telemetry?.emitLiteRtFailureOutcome(attemptStartedAtMs, options, targetModelType, e)
            scope.send(InferenceEvent.Error(e, targetModelType))
        } catch (e: Exception) {
            // ENC-1244: see LiteRtTurnState.steerPrefaceCommitted.
            if (retryOnFail && !state.steerPrefaceCommitted) {
                telemetry?.emitLiteRtFailureOutcome(attemptStartedAtMs, options, targetModelType, e)
                DebugLog.w(TAG, "LiteRT inference failed; resetting engine and retrying once", e)
                resetLiteRtEngineForRetry()
                state.resetForRetry()
                attemptLiteRtInference(
                    scope = scope,
                    prompt = prompt,
                    options = options,
                    targetModelType = targetModelType,
                    state = state,
                    retryOnFail = false,
                )
            } else {
                telemetry?.emitLiteRtFailureOutcome(attemptStartedAtMs, options, targetModelType, e)
                scope.send(InferenceEvent.Error(e, targetModelType))
            }
        }
    }

    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    internal suspend fun runLiteRtConversationTurn(
        scope: ProducerScope<InferenceEvent>,
        prompt: String,
        options: GenerationOptions,
        targetModelType: ModelType,
        state: LiteRtTurnState,
        captureContext: InferenceTelemetrySupport.CaptureContext?,
    ) {
        val timing = telemetrySupport?.let { InferenceTurnTiming() }
        val session = LiteRtSteerSession(
            feed = steerFeed, telemetry = telemetry,
            conversationManager = conversationManager,
            nativeToolTurnsProvider = nativeToolTurnsProvider,
        )
        val turn = LiteRtOpenTurn(
            scope = scope, options = options, targetModelType = targetModelType,
            state = state, captureContext = captureContext, timing = timing,
        )
        var nextPrompt = prompt
        var conversation = conversationManager.getConversation(targetModelType, options) {
            scope.send(InferenceEvent.EngineLoading(targetModelType))
        }
        scope.send(InferenceEvent.Processing(targetModelType))
        if (BuildConfig.DEBUG) {
            DebugLog.d(TAG, "Sending prompt promptChars=${prompt.length} modelType=$targetModelType")
        }
        var stripImages = false
        while (true) {
            val epochAtHandoff =
                collectUntilSteer(
                    session = session, conversation = conversation, prompt = nextPrompt,
                    turn = turn, stripImages = stripImages,
                )
            if (epochAtHandoff == null) break
            val resumed = session.resume(turn = turn, originalPrompt = prompt, epochAtHandoff = epochAtHandoff)
            val envelope = resumed?.envelope
            if (resumed == null || envelope == null) {
                // ENC-1258: generation was cancelled for a peeked steer retracted
                // before consume was assured (resume peek miss, or the ENC-1247
                // consume miss after recreate). Cancel delivery like a user stop;
                // exiting the loop would send Finished with the partial as the
                // complete answer. The retracted row stays retracted: the CAS
                // miss is final and nothing resurrects it.
                throw SteerRetractedCancellationException()
            }
            nextPrompt = envelope
            conversation = resumed.conversation
            stripImages = true
        }
        emitLiteRtTurnTelemetry(turn = turn, conversation = conversation, prompt = prompt)
        scope.send(InferenceEvent.Finished(targetModelType))
    }

    /**
     * Returns the cancellation epoch snapshot at the steer handoff, or null
     * when the turn finished without a steer. Resume re-checks the epoch at
     * its own checkpoints (ENC-1243 review F1).
     */
    private suspend fun collectUntilSteer(
        session: LiteRtSteerSession,
        conversation: OnDeviceConversationPort,
        prompt: String,
        turn: LiteRtOpenTurn,
        stripImages: Boolean,
    ): Int? {
        var steerStop = false
        val options = if (!stripImages) turn.options else turn.options.copy(imageUris = emptyList())
        return try {
            conversation.sendMessageAsync(prompt, options).collect { response ->
                handleConversationResponse(
                    scope = turn.scope, response = response, state = turn.state,
                    timing = turn.timing, targetModelType = turn.targetModelType,
                )
                if (!session.cancel(conversation, turn.options)) return@collect
                steerStop = true
                throw LiteRtSteerInterrupt()
            }
            flushRemainingBuffer(scope = turn.scope, state = turn.state, targetModelType = turn.targetModelType)
            null
        } catch (_: LiteRtSteerInterrupt) {
            steerHandoff(turn, originalCancellation = null)
        } catch (cancelled: CancellationException) {
            if (!steerStop) throw cancelled
            steerHandoff(turn, originalCancellation = cancelled)
        }
    }

    private suspend fun steerHandoff(turn: LiteRtOpenTurn, originalCancellation: CancellationException?): Int {
        flushRemainingBuffer(scope = turn.scope, state = turn.state, targetModelType = turn.targetModelType)
        turn.state.isThinking = false
        // ENC-1243: a user stop latched on the manager must abort the steer
        // handoff, not resume it. The steer's own port cancel never latches
        // the manager, and resume must not reach getConversation past the
        // stop, where preparing the conversation would clear the latch.
        // The steer stays pending because resume never consumed it. On the
        // CancellationException path the original exception is rethrown; the
        // synthetic one covers the LiteRtSteerInterrupt path, which has none.
        if (conversationManager.isCurrentGenerationCancelled()) {
            throw originalCancellation
                ?: CancellationException("LiteRT steer handoff aborted: user stop cancelled the generation")
        }
        // Snapshot taken inside this generation's handoff (review F3): only a
        // manager cancelProcess after this point changes it, and it survives
        // the latch clear in prepareForGetConversation during resume.
        return conversationManager.currentCancellationEpoch
    }

    internal suspend fun resetLiteRtEngineForRetry() {
        try {
            conversationManager.closeEngine()
        } catch (e: CancellationException) {
            throw e
        } catch (teardownError: Throwable) {
            DebugLog.w(TAG, "Failed to close engine during inference reset", teardownError)
        }
    }

    internal suspend fun handleConversationResponse(
        scope: ProducerScope<InferenceEvent>,
        response: ConversationResponse,
        state: LiteRtTurnState,
        timing: InferenceTurnTiming?,
        targetModelType: ModelType,
    ) {
        if (response.thought.isNotEmpty()) {
            timing?.markFirstOutput()
            state.accumulatedThought.append(response.thought)
            scope.send(InferenceEvent.Thinking(response.thought, targetModelType))
        }
        if (response.text.isNotEmpty()) {
            handleResponseText(
                scope = scope,
                text = response.text,
                state = state,
                timing = timing,
                targetModelType = targetModelType,
            )
        }
    }

    internal suspend fun handleResponseText(
        scope: ProducerScope<InferenceEvent>,
        text: String,
        state: LiteRtTurnState,
        timing: InferenceTurnTiming?,
        targetModelType: ModelType,
    ) {
        val processState = processThinkingTokens(state.buffer, text, state.isThinking)
        state.buffer = processState.buffer
        state.isThinking = processState.isThinking
        processState.emittedSegments.forEach { segment ->
            emitProcessedSegment(
                scope = scope,
                segment = segment,
                state = state,
                timing = timing,
                targetModelType = targetModelType,
            )
        }
    }

    internal suspend fun emitProcessedSegment(
        scope: ProducerScope<InferenceEvent>,
        segment: ProcessThinkingTokensUseCase.EmittedSegment,
        state: LiteRtTurnState,
        timing: InferenceTurnTiming?,
        targetModelType: ModelType,
    ) {
        when (segment.kind) {
            SegmentKind.THINKING -> {
                timing?.markFirstOutput()
                state.accumulatedThought.append(segment.text)
                scope.send(InferenceEvent.Thinking(segment.text, targetModelType))
            }
            SegmentKind.VISIBLE -> {
                timing?.markFirstOutput()
                state.accumulatedText.append(segment.text)
                scope.send(InferenceEvent.PartialResponse(segment.text, targetModelType))
            }
        }
    }

    internal suspend fun flushRemainingBuffer(
        scope: ProducerScope<InferenceEvent>,
        state: LiteRtTurnState,
        targetModelType: ModelType,
    ) {
        if (state.buffer.isEmpty()) return
        if (state.isThinking) {
            state.accumulatedThought.append(state.buffer)
            scope.send(InferenceEvent.Thinking(state.buffer, targetModelType))
        } else {
            state.accumulatedText.append(state.buffer)
            scope.send(InferenceEvent.PartialResponse(state.buffer, targetModelType))
        }
        state.buffer = ""
    }

    internal suspend fun emitLiteRtTurnTelemetry(
        turn: LiteRtOpenTurn,
        conversation: OnDeviceConversationPort,
        prompt: String,
    ) {
        val benchmark = conversation.benchmarkInfo()
        val outputTokens =
            benchmark?.lastDecodeTokenCount?.takeIf { it > 0 }
                ?: estimateTokenCount(turn.state.accumulatedText)
        val reasoningTokens = estimateTokenCount(turn.state.accumulatedThought)
        val telemetryContext = conversationManager.telemetryContext()
        // ENC-1250: a steer resume commits the preface (original prompt plus its
        // closing assistant row) to the history cache via setHistory on a consume
        // hit. Derive prompt-in-history from that same cached history here, so
        // the fact cannot drift from the history it describes. A retry after a
        // committed preface no longer occurs (ENC-1244), and the ENC-1247
        // consume miss cancels before this telemetry runs (ENC-1258).
        val promptInHistory =
            telemetryContext.history.zipWithNext().any { (prior, next) ->
                prior.role == Role.USER && prior.content == prompt && next.role == Role.ASSISTANT
            }
        val estimatedPromptTokens =
            estimateLiteRtPromptTokens(
                history = telemetryContext.history,
                currentPrompt = prompt,
                systemPrompt = telemetryContext.systemPrompt,
                options = turn.options,
                includeCurrentPrompt = !promptInHistory,
            )
        val inputTelemetry =
            resolveLiteRtInputTelemetry(
                benchmarkPrefillTokens = benchmark?.lastPrefillTokenCount,
                estimatedTotalPromptTokens = estimatedPromptTokens,
            )
        val telemetry =
            if (telemetrySupport != null && turn.timing != null && turn.captureContext != null) {
                telemetrySupport.localTurnTelemetry(
                    context = turn.captureContext,
                    providerLabel = "LiteRT",
                    modelLabel = turn.options.modelId ?: "local",
                    timing = turn.timing,
                    tokens =
                        TokenCounts(
                            outputTokens = outputTokens,
                            inputTokens = inputTelemetry.inputTokens,
                            cacheReadInputTokens = inputTelemetry.cacheReadInputTokens,
                            reasoningTokens = reasoningTokens,
                        ),
                )
            } else {
                null
            }
        telemetrySupport?.emitCaptured(telemetry, turn.targetModelType) { event -> turn.scope.send(event) }
        this.telemetry?.emitInferenceExecutionOutcome(
            startedAtMs = turn.timing?.requestStartedAtMs ?: System.currentTimeMillis(),
            provider = LOCAL_TELEMETRY_PROVIDER,
            modelId = turn.options.modelId?.takeIf { it.isNotBlank() } ?: turn.targetModelType.name,
            success = true,
            tokenCount = outputTokens,
            inputTokens = inputTelemetry.inputTokens,
            cacheReadInputTokens = inputTelemetry.cacheReadInputTokens,
            providerLabel = "LiteRT",
        )
    }
}

private suspend fun Telemetry.emitLiteRtFailureOutcome(
    startedAtMs: Long,
    options: GenerationOptions,
    targetModelType: ModelType,
    cause: Throwable,
) {
    emitInferenceExecutionOutcome(
        startedAtMs = startedAtMs,
        provider = LOCAL_TELEMETRY_PROVIDER,
        modelId = options.modelId?.takeIf { it.isNotBlank() } ?: targetModelType.name,
        success = false,
        errorType = inferenceFailureErrorType(failureKind = null, cause = cause),
        providerLabel = "LiteRT",
    )
}
