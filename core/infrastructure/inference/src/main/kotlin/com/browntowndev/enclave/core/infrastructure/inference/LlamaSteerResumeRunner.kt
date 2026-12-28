package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.toActiveChatTurnKey
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTurnTiming
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.AgentFinishReason
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.AgentModelTurnResult
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.browntowndev.enclave.domain.model.chat.ChatMessage as DomainChatMessage

/** Service surface the steer-resume runner needs from its host. */
internal interface LlamaSteerHost {
    suspend fun ensureModelLoaded(
        modelType: ModelType,
        options: GenerationOptions,
        onLoading: suspend () -> Unit = {},
    )

    suspend fun recordHistory(messages: List<DomainChatMessage>)

    fun toDomainMessage(message: AgentLoopMessage): DomainChatMessage
}

/** Mutable KV-continuation state shared by the service and one steer-resume runner. */
internal class LlamaKvContinuationHolder {
    var rawTranscript: List<AgentLoopMessage> = emptyList()
        private set
    var transcriptAsSent: List<DomainChatMessage> = emptyList()
        private set
    var systemPrompt: String? = null
        private set
    var revision: Long? = null
        private set
    var continuationValid: Boolean = false
        private set

    fun commit(
        rawTranscript: List<AgentLoopMessage>,
        transcriptAsSent: List<DomainChatMessage>,
        systemPrompt: String?,
        revision: Long?,
    ) {
        this.rawTranscript = rawTranscript.toList()
        this.transcriptAsSent = transcriptAsSent.toList()
        this.systemPrompt = systemPrompt
        this.revision = revision
        this.continuationValid = true
    }

    fun snapshot(): KvContinuationState =
        KvContinuationState(
            rawTranscript = rawTranscript,
            transcriptAsSent = transcriptAsSent,
            systemPrompt = systemPrompt,
            revision = revision,
            continuationValid = continuationValid,
        )

    fun invalidate() {
        continuationValid = false
    }
}

/**
 * ENC-1258: generation stopped on a peeked steer that was retracted before
 * consume was assured. Cancellation delivery (user-stop semantics): the
 * partial must never settle as a finished answer.
 */
internal class SteerRetractedCancellationException :
    CancellationException("steer retracted after generation stop; partial turn cancelled")

private class LlamaSliceOutput(
    val buffered: BufferedGeneration,
    val telemetry: TurnTelemetry?,
)

/**
 * Streams one Llama turn and, when a steer stops a slice cleanly,
 * streams a follow-up slice on the warm KV continuation (ENC-1237).
 * Each follow-up slice re-polls, so a second steer submitted during
 * it stops that slice and lands in-turn the same way (ENC-1257).
 */
// ENC-1237 (LongParameterList, 10 params): Cohesive collaborator contract for the steer-resume path.; grouping rejected: splitting scatters one turn execution across delegates.
// ENC-1237 (LargeClass, 362 lines): Large cohesive steer-resume runner over delegated KV state; grouping rejected: splitting scatters one turn execution across delegates.
@Suppress("LongParameterList", "LargeClass")
internal class LlamaSteerResumeRunner(
    private val host: LlamaSteerHost,
    private val sessionManager: LlamaChatSessionManager,
    private val processThinkingTokens: ProcessThinkingTokensUseCase,
    private val telemetrySupport: InferenceTelemetrySupport?,
    private val turnSteerFeed: CloudTurnSteerFeed?,
    private val emitOperationOutcome: EmitOperationOutcomeUseCase?,
    private val modelType: ModelType,
    private val loggingPort: LoggingPort,
    private val mutex: Mutex,
    private val kvHolder: LlamaKvContinuationHolder,
) {
    internal suspend fun executeCompleteSingleTurn(
        plan: SingleTurnPlan,
        systemPrompt: String,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
    ): AgentModelTurnResult {
        var currentPlan = plan
        val midTurnMessages = mutableListOf<AgentLoopMessage>()
        val stoppedTexts = mutableListOf<String>()
        while (true) {
            val (slice, stopRequested) =
                streamSliceWithSteerStop(
                    plan = currentPlan,
                    onTextToken = onTextToken,
                    onThinkingToken = onThinkingToken,
                    onLifecycleEvent = onLifecycleEvent,
                )
            val (followUpPlan, pending) =
                resumeStoppedSliceOrCommit(
                    plan = currentPlan,
                    slice = slice,
                    stopRequested = stopRequested,
                    systemPrompt = systemPrompt,
                    onLifecycleEvent = onLifecycleEvent,
                )
            if (followUpPlan == null) {
                val carriedText = stoppedTexts.joinToString("")
                return AgentModelTurnResult(
                    assistantText = (carriedText + slice.buffered.fullText).takeIf { it.isNotBlank() },
                    toolCalls = emptyList(),
                    finishReason = AgentFinishReason.Stop,
                    telemetry = slice.telemetry,
                    midTurnMessages = midTurnMessages.toList(),
                    foldedPartialText = carriedText.takeIf { it.isNotBlank() },
                )
            }
            val steer = checkNotNull(pending) { "a resumed slice always folded a pending steer" }
            recordFoldedSteer(
                slice = slice,
                steer = steer,
                targetModelType = currentPlan.targetModelType,
                onLifecycleEvent = onLifecycleEvent,
                midTurnMessages = midTurnMessages,
            )
            stoppedTexts += slice.buffered.fullText
            currentPlan = followUpPlan
        }
    }

    /** Streams one slice, stopping early when a steer lands mid-slice. */
    private suspend fun streamSliceWithSteerStop(
        plan: SingleTurnPlan,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
    ): Pair<LlamaSliceOutput, Boolean> {
        var stopRequested = false
        val slice =
            streamOneSlice(
                plan = plan,
                onTextToken = onTextToken,
                onThinkingToken = onThinkingToken,
                onLifecycleEvent = onLifecycleEvent,
                onAfterToken = {
                    if (!stopRequested && peekPendingSteer(plan.sourceOptions) != null) {
                        sessionManager.stopCurrentGeneration()
                        stopRequested = true
                    }
                },
            )
        return slice to stopRequested
    }

    private suspend fun resumeStoppedSliceOrCommit(
        plan: SingleTurnPlan,
        slice: LlamaSliceOutput,
        stopRequested: Boolean,
        systemPrompt: String,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
    ): Pair<SingleTurnPlan?, CloudSteerSubmit?> {
        if (!stopRequested) {
            commitKvContinuation(
                messages = plan.sessionMessages,
                domainHistory = plan.domainHistory,
                systemPrompt = systemPrompt,
                revision = plan.revision,
            )
            return null to null
        }
        val pending = peekPendingSteer(plan.sourceOptions)
        if (pending == null) {
            // ENC-1258: the slice stopped on a peeked steer retracted before
            // consume. No resume exists; finishing here would present the
            // partial as the complete answer. Cancel delivery instead. The
            // retracted row stays retracted: nothing consumes or revives it.
            kvHolder.invalidate()
            throw SteerRetractedCancellationException()
        }
        val resumed =
            resumeAfterStoppedSlice(
                plan = plan,
                buffered = slice.buffered,
                pending = pending,
                systemPrompt = systemPrompt,
                onLifecycleEvent = onLifecycleEvent,
            )
        if (resumed == null) {
            // ENC-1258 consume miss: retracted between peek and consumeFolded
            // (claim-first CAS, ENC-1223/1247). Same cancel delivery; the
            // miss is final and the steer is never folded.
            kvHolder.invalidate()
            throw SteerRetractedCancellationException()
        }
        return resumed to pending
    }

    /**
     * ENC-1236 bookkeeping for one slice stopped by a folded steer: the
     * stopped slice's telemetry rides its own lifecycle event (the final
     * slice's telemetry rides the result, which the host emits), and the
     * folded exchange — partial slice, then envelope — is reported in
     * [midTurnMessages] so the committed provider transcript (and the
     * next turn's engine session rebuilt from it) carries the envelope
     * exactly once. assistantText stays the concatenation the engine
     * session receives via submitModelResponse.
     */
    private suspend fun recordFoldedSteer(
        slice: LlamaSliceOutput,
        steer: CloudSteerSubmit,
        targetModelType: ModelType,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
        midTurnMessages: MutableList<AgentLoopMessage>,
    ) {
        slice.telemetry?.let { telemetry ->
            onLifecycleEvent(InferenceEvent.TelemetryCaptured(telemetry, targetModelType))
        }
        if (slice.buffered.fullText.isNotBlank()) {
            midTurnMessages +=
                AgentLoopMessage(
                    id = "partial-${steer.id}",
                    role = Role.ASSISTANT,
                    content = slice.buffered.fullText,
                )
        }
        midTurnMessages +=
            AgentLoopMessage(
                id = steer.id,
                role = Role.USER,
                content = SteeringEnvelope.modelFacing(steer.verbatim),
            )
    }

    private suspend fun streamOneSlice(
        plan: SingleTurnPlan,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
        onAfterToken: suspend () -> Unit,
    ): LlamaSliceOutput {
        val targetModelType = plan.targetModelType
        host.recordHistory(plan.domainHistory)
        host.ensureModelLoaded(targetModelType, plan.turnOptions) {
            onLifecycleEvent(InferenceEvent.EngineLoading(targetModelType))
        }
        val nativeContinuation = plan.continuation && kvHolder.snapshot().continuationValid
        val nativePrevMessageCount = if (nativeContinuation) plan.prevMessageCount else 0
        onLifecycleEvent(InferenceEvent.Processing(targetModelType))
        sessionManager.setHistory(plan.domainHistory)
        val timing = telemetrySupport?.let { InferenceTurnTiming() }
        val captureContext = telemetrySupport?.captureContext(plan.turnOptions)
        val collector =
            BufferedGenerationCollector(
                emitVisible = true,
                timing = timing,
                targetModelType = targetModelType,
                processThinkingTokens = processThinkingTokens,
                emitEvent = { event ->
                    forwardBufferedLlamaEvent(
                        event = event,
                        onTextToken = onTextToken,
                        onThinkingToken = onThinkingToken,
                    )
                },
            )
        val buffered =
            streamBufferedGeneration(
                events =
                    sessionManager.streamAssistantResponseWithOptions(
                        options = plan.turnOptions,
                        continuation = nativeContinuation,
                        prevMessageCount = nativePrevMessageCount,
                    ),
                collector = collector,
                onAfterToken = onAfterToken,
            )
        val telemetry =
            buildLlamaTurnTelemetry(
                buffered = buffered,
                rawText = buffered.fullText,
                turnOptions = plan.turnOptions,
                telemetryContext =
                    LlamaTelemetryContext(
                        timing = timing,
                        captureContext = captureContext,
                        telemetrySupport = telemetrySupport,
                    ),
            )
        return LlamaSliceOutput(buffered = buffered, telemetry = telemetry)
    }

    private suspend fun peekPendingSteer(options: GenerationOptions): CloudSteerSubmit? {
        val feed = turnSteerFeed ?: return null
        val key = options.toActiveChatTurnKey() ?: return null
        return feed.peek(key)
    }

    private suspend fun commitKvContinuation(
        messages: List<AgentLoopMessage>,
        domainHistory: List<DomainChatMessage>,
        systemPrompt: String,
        revision: Long?,
    ) {
        mutex.withLock {
            kvHolder.commit(
                rawTranscript = messages,
                transcriptAsSent = domainHistory,
                systemPrompt = systemPrompt,
                revision = revision,
            )
        }
    }

    private suspend fun resumeAfterStoppedSlice(
        plan: SingleTurnPlan,
        buffered: BufferedGeneration,
        pending: CloudSteerSubmit,
        systemPrompt: String,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
    ): SingleTurnPlan? {
        val missedPrefix = plan.continuation && buffered.prefixReusedTokens == 0
        if (missedPrefix) {
            kvHolder.invalidate()
        } else {
            commitKvContinuation(
                messages = plan.sessionMessages,
                domainHistory = plan.domainHistory,
                systemPrompt = systemPrompt,
                revision = plan.revision,
            )
        }
        if (!consumePendingSteer(plan.sourceOptions, pending.id)) return null
        val followUpMessages =
            plan.sessionMessages +
                AgentLoopMessage(
                    id = "partial-${pending.id}",
                    role = Role.ASSISTANT,
                    content = buffered.fullText,
                ) +
                AgentLoopMessage(
                    id = pending.id,
                    role = Role.USER,
                    content = SteeringEnvelope.modelFacing(pending.verbatim),
                )
        onLifecycleEvent(InferenceEvent.AnswerStreamBoundary(plan.targetModelType))
        val followUp =
            planFollowUp(
                prior = plan,
                sessionMessages = followUpMessages,
                systemPrompt = systemPrompt,
            )
        if (!followUp.continuation) {
            val stored = kvHolder.snapshot()
            emitLlamaSteerPrefillFallback(
                emitOperationOutcome,
                llamaSteerPrefillWhy(
                    facts =
                        LlamaSteerPrefillFacts(
                            stoppedWithoutPrefix = missedPrefix,
                            continuationValid = stored.continuationValid,
                            revision = plan.revision,
                            storedRevision = stored.revision,
                            systemPrompt = systemPrompt,
                            storedSystemPrompt = stored.systemPrompt,
                        ),
                    sessionMessages = followUpMessages,
                    storedTranscript = stored.rawTranscript,
                ),
            )
        }
        host.recordHistory(followUp.domainHistory)
        return followUp
    }

    private suspend fun consumePendingSteer(
        options: GenerationOptions,
        steerId: String,
    ): Boolean {
        val feed = turnSteerFeed ?: return false
        val key = options.toActiveChatTurnKey() ?: return false
        return feed.consumeFolded(
            key = key,
            steerId = steerId,
        )
    }

    private fun planFollowUp(
        prior: SingleTurnPlan,
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
    ): SingleTurnPlan {
        val planned =
            planCompleteSingleTurn(
                sessionMessages = sessionMessages,
                systemPrompt = systemPrompt,
                contextSidecars = null,
                availableTools = prior.availableTools,
                allowToolCall = prior.allowToolCall,
                options = prior.sourceOptions,
                modelType = modelType,
                loggingPort = loggingPort,
                tag = TAG,
                kvState = kvHolder.snapshot(),
                toDomainMessage = host::toDomainMessage,
                injectSidecar = ::injectSidecarIntoLastUserMessage,
                logDecision = { revision, prompt, messages, mismatchIndex ->
                    kvHolder.snapshot().logKvContinuationDecision(
                        loggingPort = loggingPort,
                        revision = revision,
                        systemPrompt = prompt,
                        sessionMessages = messages,
                        prefixMismatchIndex = mismatchIndex,
                    )
                },
            )
        // ENC-1236: a full-prefill follow-up re-renders the whole history,
        // so the context sidecars the first slice carried must come back —
        // on the ORIGINAL user message (injectSidecarIntoLastUserMessage
        // never targets the steer envelope), not dropped with the prefix.
        // The warm continuation path keeps the sidecar in its KV prefix
        // and its delta stays sidecar-free, exactly as planned above; the
        // plan still carries the sidecars (ENC-1257) so a later hop sees
        // the same provenance if it falls back to full prefill.
        if (planned.continuation) {
            return planned.copy(contextSidecars = prior.contextSidecars)
        }
        if (prior.contextSidecars.isNullOrBlank()) {
            return planned
        }
        return planned.copy(
            contextSidecars = prior.contextSidecars,
            domainHistory =
                injectSidecarIntoLastUserMessage(
                    planned.domainHistory,
                    prior.contextSidecars,
                ),
        )
    }

    private companion object {
        private const val TAG = "LlamaInferenceService"
    }
}
