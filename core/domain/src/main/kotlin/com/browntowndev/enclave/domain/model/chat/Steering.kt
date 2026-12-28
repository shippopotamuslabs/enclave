package com.browntowndev.enclave.domain.model.chat

/** Durable steer id. The phase moves only by compare-and-set. */
@JvmInline
value class SteerId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "SteerId cannot be blank" }
    }
}

enum class SteerPhase {
    PENDING,
    CONSUMED,
    DEGRADED_TO_NEXT_TURN,
    RETRACTED,
}

/** One stored steering row. [ordinal] is -1 until a boundary places it. */
data class SteerRow(
    val id: SteerId,
    val assistantMessageId: MessageId,
    val chatId: ChatId,
    val phase: SteerPhase,
    val verbatim: String,
    val ordinal: Int,
)

/** A steer consumed at a segment boundary. [modelFacingText] is the one envelope. */
data class ConsumedSteer(
    val id: SteerId,
    val verbatim: String,
    val modelFacingText: String,
    val transcriptOrdinal: Int,
)

/**
 * A steer that was still pending when the turn settled. [plainUserText]
 * is the verbatim text with no envelope. [sendImmediately] means the next
 * turn may send it now.
 */
data class DegradedSteerHandoff(
    val id: SteerId,
    val plainUserText: String,
    val userMessageId: MessageId,
    val sendImmediately: Boolean,
)

sealed interface SteerSubmitResult {
    data class Accepted(
        val row: SteerRow,
    ) : SteerSubmitResult

    /** The slot already holds a pending steer. The row is that steer, unchanged. */
    data class RejectedOccupied(
        val current: SteerRow,
    ) : SteerSubmitResult

    data object RejectedNotActive : SteerSubmitResult

    data object RejectedBlank : SteerSubmitResult
}

/**
 * The one model-facing envelope. No mode field. The user's text is the
 * line after [MARKER], verbatim.
 */
object SteeringEnvelope {
    const val MARKER: String = "[New user message received while you were working]"

    fun modelFacing(verbatim: String): String = "$MARKER\n$verbatim"
}

/** Length-prefixed codec so verbatim may contain newlines and the marker. */
object SteerRowText {
    const val UNPLACED_ORDINAL: Int = -1

    fun encode(
        phase: SteerPhase,
        chatId: String,
        verbatim: String,
    ): String =
        buildString {
            append(phase.name).append('\n')
            append(chatId.length).append('\n')
            append(chatId)
            append(verbatim.length).append('\n')
            append(verbatim)
        }

    fun decode(raw: String): Triple<SteerPhase, String, String>? {
        val phase = steerPhase(raw) ?: return null
        val chat = lengthPrefixed(raw.substring(raw.indexOf('\n') + 1)) ?: return null
        val verbatim = lengthPrefixed(chat.rest) ?: return null
        if (verbatim.rest.isNotEmpty()) return null
        return Triple(phase, chat.value, verbatim.value)
    }

    private fun steerPhase(raw: String): SteerPhase? {
        val end = raw.indexOf('\n')
        if (end <= 0) return null
        return SteerPhase.entries.firstOrNull { it.name == raw.substring(0, end) }
    }

    private fun lengthPrefixed(raw: String): LengthField? {
        val lenEnd = raw.indexOf('\n')
        if (lenEnd < 0) return null
        val len = raw.substring(0, lenEnd).toIntOrNull() ?: return null
        val start = lenEnd + 1
        if (len < 0 || start + len > raw.length) return null
        return LengthField(raw.substring(start, start + len), raw.substring(start + len))
    }

    private data class LengthField(
        val value: String,
        val rest: String,
    )
}
