package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.InferenceEvent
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
import com.browntowndev.enclave.domain.model.inference.GenerationEvent
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.browntowndev.enclave.domain.model.chat.ChatMessage as DomainChatMessage

/** Mutable KV-continuation state shared by the service and one steer-resume runner. */
internal class LlamaKvContinuationHolder {
    var rawTranscript: List<AgentLoopMessage> = emptyList()
    var transcriptAsSent: List<DomainChatMessage> = emptyList()
    var systemPrompt: String? = null
    var revision: Long? = null
    var continuationValid: Boolean = false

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
 * Streams one Llama turn and, when a steer stops the first slice cleanly,
 * streams one follow-up slice on the warm KV continuation (ENC-1237).
 * The follow-up never stops for a second steer.
 */
// ENC-1237 (LongParameterList, 14 params): Cohesive collaborator contract for the single-resume steer path.; grouping rejected: splitting scatters one turn execution across delegates.
// ENC-1237 (TooManyFunctions, 12 functions): Cohesive single-resume runner surface; grouping rejected: splitting scatters one turn execution across delegates.
// ENC-1237 (LargeClass, 455 lines): Large cohesive single-resume runner over delegated KV state; grouping rejected: splitting scatters one turn execution across delegates.
@Suppress("LongParameterList", "TooManyFunctions", "LargeClass")
internal class LlamaSteerResumeRunner(
    private val sessionManager: LlamaChatSessionManager,
    private val processThinkingTokens: ProcessThinkingTokensUseCase,
    private val telemetrySupport: InferenceTelemetrySupport?,
    private val turnSteerFeed: CloudTurnSteerFeed?,
    private val emitOperationOutcome: EmitOperationOutcomeUseCase?,
    private val modelType: ModelType,
    private val loggingPort: LoggingPort,
    private val mutex: Mutex,
    private val kvHolder: LlamaKvContinuationHolder,
    private val ensureModelLoaded:
        suspend (ModelType, GenerationOptions, suspend () -> Unit) -> Unit,
    private val recordHistory: suspend (List<DomainChatMessage>) -> Unit,
    private val toDomainMessage: (AgentLoopMessage) -> DomainChatMessage,
    private val injectSidecar: (List<DomainChatMessage>, String?) -> List<DomainChatMessage>,
    private val logDecision: (Long?, String, List<AgentLoopMessage>, Int) -> Unit,
) {
    internal suspend fun executeCompleteSingleTurn(
        plan: SingleTurnPlan,
        systemPrompt: String,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
    ): AgentModelTurnResult {
        val (firstSlice, stopRequested) =
            streamSliceWithSteerStop(
                plan = plan,
                onTextToken = onTextToken,
                onThinkingToken = onThinkingToken,
                onLifecycleEvent = onLifecycleEvent,
            )
        val (followUpPlan, pending) =
            resumeStoppedSliceOrCommit(
                plan = plan,
                slice = firstSlice,
                stopRequested = stopRequested,
                systemPrompt = systemPrompt,
                onLifecycleEvent = onLifecycleEvent,
            )
        val midTurnMessages = mutableListOf<AgentLoopMessage>()
        var foldedPartialText: String? = null
        var carriedText = ""
        var finalSlice = firstSlice
        if (followUpPlan != null) {
            val steer = checkNotNull(pending) { "a resumed slice always folded a pending steer" }
            foldedPartialText =
                recordFoldedSteer(
                    slice = firstSlice,
                    steer = steer,
                    targetModelType = plan.targetModelType,
                    onLifecycleEvent = onLifecycleEvent,
                    midTurnMessages = midTurnMessages,
                )
            carriedText = firstSlice.buffered.fullText
            finalSlice =
                streamOneSlice(
                    plan = followUpPlan,
                    onTextToken = onTextToken,
                    onThinkingToken = onThinkingToken,
                    onLifecycleEvent = onLifecycleEvent,
                    onAfterToken = {},
                )
            commitKvContinuation(
                messages = followUpPlan.sessionMessages,
                domainHistory = followUpPlan.domainHistory,
                systemPrompt = systemPrompt,
                revision = followUpPlan.revision,
            )
        }
        return AgentModelTurnResult(
            assistantText = (carriedText + finalSlice.buffered.fullText).takeIf { it.isNotBlank() },
            toolCalls = emptyList(),
            finishReason = AgentFinishReason.Stop,
            telemetry = finalSlice.telemetry,
            midTurnMessages = midTurnMessages.toList(),
            foldedPartialText = foldedPartialText,
        )
    }

    /** Streams the first slice, stopping early when a steer lands mid-slice. */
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
                    stopRequested =
                        steerStopRequested(stopRequested = stopRequested, options = plan.sourceOptions)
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
        val pending = if (stopRequested) peekPendingSteer(plan.sourceOptions) else null
        if (pending == null) {
            commitKvContinuation(
                messages = plan.sessionMessages,
                domainHistory = plan.domainHistory,
                systemPrompt = systemPrompt,
                revision = plan.revision,
            )
            return null to null
        }
        val resumed =
            resumeAfterStoppedSlice(
                plan = plan,
                buffered = slice.buffered,
                pending = pending,
                systemPrompt = systemPrompt,
                onLifecycleEvent = onLifecycleEvent,
            )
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
     * session receives via submitModelResponse. Returns the folded
     * partial text (F3 producer-stated prefix) or null when blank.
     */
    private suspend fun recordFoldedSteer(
        slice: LlamaSliceOutput,
        steer: CloudSteerSubmit,
        targetModelType: ModelType,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
        midTurnMessages: MutableList<AgentLoopMessage>,
    ): String? {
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
        return slice.buffered.fullText.takeIf { it.isNotBlank() }
    }

    private suspend fun streamOneSlice(
        plan: SingleTurnPlan,
        onTextToken: suspend (String) -> Unit,
        onThinkingToken: suspend (String) -> Unit,
        onLifecycleEvent: suspend (InferenceEvent) -> Unit,
        onAfterToken: suspend () -> Unit,
    ): LlamaSliceOutput {
        val targetModelType = plan.targetModelType
        recordHistory(plan.domainHistory)
        ensureModelLoaded(targetModelType, plan.turnOptions) {
            onLifecycleEvent(InferenceEvent.EngineLoading(targetModelType))
        }
        val nativeContinuation = plan.continuation && kvHolder.continuationValid
        val nativePrevMessageCount = if (nativeContinuation) plan.prevMessageCount else 0
        onLifecycleEvent(InferenceEvent.Processing(targetModelType))
        sessionManager.setHistory(plan.domainHistory)
        val timing = telemetrySupport?.let { InferenceTurnTiming() }
        val captureContext = telemetrySupport?.captureContext(plan.turnOptions)
        val buffered =
            streamBufferedGeneration(
                events =
                    sessionManager.streamAssistantResponseWithOptions(
                        options = plan.turnOptions,
                        continuation = nativeContinuation,
                        prevMessageCount = nativePrevMessageCount,
                    ),
                targetModelType = targetModelType,
                emitVisible = true,
                emitEvent = { event ->
                    forwardBufferedLlamaEvent(
                        event = event,
                        onTextToken = onTextToken,
                        onThinkingToken = onThinkingToken,
                    )
                },
                onAfterToken = onAfterToken,
                timing = timing,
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

    private suspend fun steerStopRequested(
        stopRequested: Boolean,
        options: GenerationOptions,
    ): Boolean {
        if (stopRequested || peekPendingSteer(options) == null) return stopRequested
        sessionManager.stopCurrentGeneration()
        return true
    }

    private suspend fun peekPendingSteer(options: GenerationOptions): CloudSteerSubmit? {
        val feed = turnSteerFeed ?: return null
        val chatId = options.chatId ?: return null
        val assistantMessageId = options.assistantMessageId ?: return null
        return feed.peek(ActiveChatTurnKey(chatId = chatId, assistantMessageId = assistantMessageId))
    }

    private suspend fun commitKvContinuation(
        messages: List<AgentLoopMessage>,
        domainHistory: List<DomainChatMessage>,
        systemPrompt: String,
        revision: Long?,
    ) {
        mutex.withLock {
            kvHolder.rawTranscript = messages.toList()
            kvHolder.transcriptAsSent = domainHistory.toList()
            kvHolder.systemPrompt = systemPrompt
            kvHolder.revision = revision
            kvHolder.continuationValid = true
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
            emitLlamaSteerPrefillFallback(
                emitOperationOutcome,
                llamaSteerPrefillWhy(
                    facts =
                        LlamaSteerPrefillFacts(
                            stoppedWithoutPrefix = missedPrefix,
                            continuationValid = kvHolder.continuationValid,
                            revision = plan.revision,
                            storedRevision = kvHolder.revision,
                            systemPrompt = systemPrompt,
                            storedSystemPrompt = kvHolder.systemPrompt,
                        ),
                    sessionMessages = followUpMessages,
                    storedTranscript = kvHolder.rawTranscript,
                ),
            )
        }
        recordHistory(followUp.domainHistory)
        return followUp
    }

    private suspend fun consumePendingSteer(
        options: GenerationOptions,
        steerId: String,
    ): Boolean {
        val feed = turnSteerFeed ?: return false
        val chatId = options.chatId ?: return false
        val assistantMessageId = options.assistantMessageId ?: return false
        return feed.consumeFolded(
            key = ActiveChatTurnKey(chatId = chatId, assistantMessageId = assistantMessageId),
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
                toDomainMessage = toDomainMessage,
                injectSidecar = injectSidecar,
                logDecision = logDecision,
            )
        // ENC-1236: a full-prefill follow-up re-renders the whole history,
        // so the context sidecars the first slice carried must come back —
        // on the ORIGINAL user message (injectSidecarIntoLastUserMessage
        // never targets the steer envelope), not dropped with the prefix.
        // The warm continuation path keeps the sidecar in its KV prefix
        // and its delta stays sidecar-free, exactly as planned above.
        if (planned.continuation || prior.contextSidecars.isNullOrBlank()) {
            return planned
        }
        return planned.copy(
            contextSidecars = prior.contextSidecars,
            domainHistory =
                injectSidecar(
                    planned.domainHistory,
                    prior.contextSidecars,
                ),
        )
    }

    private suspend fun streamBufferedGeneration(
        events: Flow<GenerationEvent>,
        targetModelType: ModelType,
        emitVisible: Boolean,
        emitEvent: suspend (InferenceEvent) -> Unit,
        onAfterToken: suspend () -> Unit,
        timing: InferenceTurnTiming? = null,
    ): BufferedGeneration {
        val collector =
            BufferedGenerationCollector(
                emitVisible = emitVisible,
                timing = timing,
                targetModelType = targetModelType,
                processThinkingTokens = processThinkingTokens,
                emitEvent = emitEvent,
            )
        events.catch { throw it }.collect { event ->
            when (event) {
                is GenerationEvent.Token -> {
                    collector.handleToken(event)
                    onAfterToken()
                }
                is GenerationEvent.Completed -> collector.handleCompleted(event)
                is GenerationEvent.Error -> {
                    throw event.throwable
                }
            }
        }
        return collector.toBufferedGeneration()
    }

    private companion object {
        private const val TAG = "LlamaInferenceService"
    }
}
