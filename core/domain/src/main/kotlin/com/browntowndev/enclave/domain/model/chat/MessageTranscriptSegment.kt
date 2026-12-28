package com.browntowndev.enclave.domain.model.chat

/**
 * One ordered piece of an assistant message transcript: a CoT run, visible answer text,
 * or one batch of tool calls.
 * [ordinal] is 0-based and strictly increasing per message.
 */
sealed class MessageTranscriptSegment {
    abstract val ordinal: Int

    data class Thinking(
        override val ordinal: Int,
        val text: String,
        val thinkingDurationSeconds: Long? = null,
        val thinkingStartTime: Long? = null,
        val thinkingEndTime: Long? = null,
    ) : MessageTranscriptSegment()

    data class AssistantText(
        override val ordinal: Int,
        val text: String,
    ) : MessageTranscriptSegment()

    /**
     * One ExecuteTools batch from the engine, in engine order.
     * A batch is never merged with a neighboring batch and never split.
     */
    data class ToolCalls(
        override val ordinal: Int,
        val calls: List<ToolCallRecord>,
    ) : MessageTranscriptSegment()

    /**
     * A user steer consumed mid-turn (ENC-1210). [verbatim] is the user's own
     * text as typed; the model-facing envelope derives via
     * [SteeringEnvelope.modelFacing] and is never stored here.
     */
    data class UserSteer(
        override val ordinal: Int,
        val verbatim: String,
    ) : MessageTranscriptSegment()
}

enum class ToolCallStatus {
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED,
    INTERRUPTED,
}

/**
 * One captured tool call inside a [MessageTranscriptSegment.ToolCalls] batch.
 *
 * [argumentsJson] and [resultJson] are kept verbatim up to
 * [MAX_TOOL_CALL_JSON_CHARS] characters. Over-cap arguments truncate and set
 * [argumentsTruncated]; an over-cap result keeps a bounded head excerpt and
 * sets [resultTruncated]. [summary] and [detailJson] are always kept whole.
 */
data class ToolCallRecord(
    val callId: String,
    val toolName: String,
    val status: ToolCallStatus,
    val startedAtMs: Long? = null,
    val durationMs: Long? = null,
    val argumentsJson: String = "",
    val argumentsTruncated: Boolean = false,
    val summary: String? = null,
    val detailJson: String? = null,
    val resultJson: String? = null,
    val resultTruncated: Boolean = false,
    val failureMessage: String? = null,
)

/** Verbatim character cap for captured tool-call argument and result JSON. */
const val MAX_TOOL_CALL_JSON_CHARS: Int = 8192
