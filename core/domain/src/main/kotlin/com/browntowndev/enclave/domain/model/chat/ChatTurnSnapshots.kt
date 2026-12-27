package com.browntowndev.enclave.domain.model.chat

import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry

data class AccumulatedMessages(
    val messages: Map<MessageId, MessageSnapshot>,
)

data class MessageSnapshot(
    val messageId: MessageId,
    val modelType: ModelType,
    val content: String,
    val thinkingRaw: String,
    val thinkingDurationSeconds: Long = 0,
    val thinkingStartTime: Long = 0,
    val thinkingEndTime: Long = 0,
    val isComplete: Boolean = false,
    val messageState: MessageState = if (isComplete) MessageState.COMPLETE else MessageState.GENERATING,
    val pipelineStep: PipelineStep? = null,
    val webSearchSources: List<WebSearchSource> = emptyList(),
    val artifacts: List<com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest> = emptyList(),
    val generatedMediaUris: List<String> = emptyList(),
    val generatedMediaAssetIds: List<String> = emptyList(),
    val generatedMediaTypes: List<String> = emptyList(),
    val generatedMediaPrompts: List<String> = emptyList(),
    val transcriptSegments: List<MessageTranscriptSegment> = emptyList(),
    val telemetryRows: List<TurnTelemetry> = emptyList(),
    val failureErrorCategory: ChatInferenceErrorCategory? = null,
    val failureKind: ChatInferenceFailureKind? = null,
    /** Short correlation reference logged with an UNKNOWN failure. */
    val failureCorrelationId: String? = null,
    /** True when generation completed but final persistence failed (messages not saved). */
    val completedButNotSaved: Boolean = false,
    /**
     * The one turn phase for this message (ENC-1194 slice F), stamped by
     * `TurnMessageProjector` at publish. Null on accumulator-built snapshots
     * that never passed through a session projector; presentation falls
     * back to [messageState] for those (DB rows, direct test publishes).
     */
    val turnPhase: TurnPhase? = null,
)

/** True while the turn is still streaming for this message. */
val MessageSnapshot.isLive: Boolean
    get() = !isComplete && messageState != MessageState.COMPLETE
