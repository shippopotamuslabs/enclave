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
    val generatedMediaUris: List<String> = emptyList(),
    val generatedMediaAssetIds: List<String> = emptyList(),
    val generatedMediaTypes: List<String> = emptyList(),
    val generatedMediaPrompts: List<String> = emptyList(),
    val transcriptSegments: List<MessageTranscriptSegment> = emptyList(),
    val telemetryRows: List<TurnTelemetry> = emptyList(),
    val failureErrorCategory: ChatInferenceErrorCategory? = null,
    val failureKind: ChatInferenceFailureKind? = null,
    /** Stable persisted failure-kind code for a FAILED terminal snapshot (slice G). */
    val failureKindCode: String? = null,
    /** Short correlation reference logged with an UNKNOWN failure. */
    val failureCorrelationId: String? = null,
    /** True when generation completed but final persistence failed (messages not saved). */
    val completedButNotSaved: Boolean = false,
    /** Stamped turn phase; null falls back to [messageState] in presentation. */
    val turnPhase: TurnPhase? = null,
)

/** True while the turn is still streaming for this message. */
val MessageSnapshot.isLive: Boolean
    get() = !isComplete && !messageState.isTerminal

/**
 * True when every message in the snapshot has settled terminally.
 * A message counts as terminal when its stamped [MessageSnapshot.turnPhase]
 * is terminal, when [MessageSnapshot.isComplete] is set, or when its
 * [MessageSnapshot.messageState] is terminal. Null and empty snapshots
 * are never terminal.
 */
fun AccumulatedMessages?.isTerminalSnapshot(): Boolean =
    this != null &&
        messages.isNotEmpty() &&
        messages.values.all { snapshot ->
            snapshot.turnPhase is TurnPhase.Terminal || snapshot.isComplete || snapshot.messageState.isTerminal
        }

/**
 * Minimum spacing between coalesced streaming updates, shared by every
 * snapshot/text stage of the chat streaming pipeline.
 *
 * Each stage may add up to one window of delay, so the end-to-end budget
 * stacks across stages: `TurnSession` coalesces non-terminal publishes inside
 * the window with a trailing-edge flush (bypassing for structural changes),
 * the session interactor throttle collapses to the latest value per window,
 * and the markdown feeder appends at most once per window. Snapshot stages
 * bypass the window for terminal snapshots, so turn completion never waits
 * out the stacked budget. Tune the total latency here only; per-stage windows
 * must not drift apart.
 */
const val SNAPSHOT_COALESCE_WINDOW_MS: Long = 50L
