package com.browntowndev.enclave.domain.model.chat

import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry

/**
 * Sealed interface for message generation states.
 * AccumulatedMessages is the primary emission for UI updates.
 */
sealed interface MessageGenerationState {
    /** Model type this state belongs to. Every subtype carries one. */
    val modelType: ModelType

    /**
     * Returns `true` if this state represents a terminal event that signals
     * the end of the generation stream. [Finished], [Failed], [Blocked], and
     * [CompletedButNotSaved] are terminal; all other states (including
     * [StepCompleted]) are not.
     *
     * Pipeline consumers that also treat [StepCompleted] with a terminal
     * [PipelineStep] as a completion signal should use a local extension
     * that adds pipeline-specific terminal logic on top of this property.
     */
    val isTerminal: Boolean
        get() =
            when (this) {
                is Finished -> true
                is Failed -> true
                is Blocked -> true
                is CompletedButNotSaved -> true
                else -> false
            }

    data class EngineLoading(
        override val modelType: ModelType,
    ) : MessageGenerationState

    data class Processing(
        override val modelType: ModelType,
    ) : MessageGenerationState

    data class ThinkingLive(
        val thinkingChunk: String,
        override val modelType: ModelType,
    ) : MessageGenerationState

    data class GeneratingText(
        val textDelta: String,
        override val modelType: ModelType,
    ) : MessageGenerationState

    /**
     * Marks that the next answer tokens belong to a fresh model response and should not be
     * concatenated directly against prior assistant text unless thinking separates them.
     */
    data class AnswerStreamBoundary(
        override val modelType: ModelType,
    ) : MessageGenerationState

    data class Finished(
        override val modelType: ModelType,
    ) : MessageGenerationState

    /**
     * Generation completed but final persistence failed, so the turn's
     * messages were not saved. Distinct from [Failed]: generation itself
     * succeeded. Terminal; [error] carries the persistence cause.
     */
    data class CompletedButNotSaved(
        override val modelType: ModelType,
        val error: Throwable,
    ) : MessageGenerationState

    data class Blocked(
        val reason: String,
        override val modelType: ModelType,
    ) : MessageGenerationState

    data class Failed(
        val error: Throwable,
        override val modelType: ModelType,
    ) : MessageGenerationState

    data class WebSearchSourcesAttached(
        val sources: List<WebSearchSource>,
        override val modelType: ModelType,
    ) : MessageGenerationState

    data class ArtifactsAttached(
        val artifacts: List<com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest>,
        override val modelType: ModelType,
    ) : MessageGenerationState

    data class MediaAttached(
        val mediaUris: List<String>,
        val mediaIds: List<String> = emptyList(),
        val mediaTypes: List<String> = emptyList(),
        val prompts: List<String> = emptyList(),
        override val modelType: ModelType,
    ) : MessageGenerationState

    /** One ExecuteTools batch started; the accumulator opens one ToolCalls segment for it. */
    data class ToolCallsStarted(
        val calls: List<AgentToolCall>,
        override val modelType: ModelType,
    ) : MessageGenerationState

    /** One tool call in a started batch finished; the accumulator completes its record by callId. */
    data class ToolCallFinished(
        val callId: String,
        val toolName: String,
        val resultJson: String,
        val softFailure: Boolean,
        val truncated: Boolean,
        val durationMs: Long? = null,
        override val modelType: ModelType,
    ) : MessageGenerationState

    data class StepCompleted(
        val stepOutput: String,
        val modelDisplayName: String,
        override val modelType: ModelType,
        val stepType: PipelineStep,
    ) : MessageGenerationState

    data class TelemetryCaptured(
        val telemetry: TurnTelemetry,
        override val modelType: ModelType,
    ) : MessageGenerationState

    /** Provider transport failed transiently; partial streamed text was discarded and a retry is pending. */
    data class ModelApiRetryScheduled(
        val attempt: Int,
        val maxAttempts: Int,
        val delayMs: Long,
        override val modelType: ModelType,
    ) : MessageGenerationState
}

/**
 * Pipeline-specific terminal check: treats [MessageGenerationState.StepCompleted] with
 * [PipelineStep.FINAL] as terminal, in addition to the base [MessageGenerationState.isTerminal]
 * states ([Finished], [Failed], [Blocked], [CompletedButNotSaved]).
 */
val MessageGenerationState.isPipelineTerminal: Boolean
    get() =
        isTerminal ||
            (this is MessageGenerationState.StepCompleted && stepType == PipelineStep.FINAL)
