package com.browntowndev.enclave.domain.model.chat

@JvmInline
value class SteerId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "SteerId cannot be blank" }
    }

    fun toMessageId(): MessageId = MessageId(value)
}

enum class SteerPhase {
    PENDING,
    CONSUMED,
    DEGRADED_TO_NEXT_TURN,
    RETRACTED,
}

data class SteerRow(
    val id: SteerId,
    val assistantMessageId: MessageId,
    val chatId: ChatId,
    val phase: SteerPhase,
    val verbatim: String,
    val ordinal: Int,
)

data class ConsumedSteer(
    val id: SteerId,
    val verbatim: String,
    val modelFacingText: String,
    val transcriptOrdinal: Int,
)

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

    data class RejectedOccupied(
        val current: SteerRow,
    ) : SteerSubmitResult

    data object RejectedNotActive : SteerSubmitResult

    data object RejectedBlank : SteerSubmitResult
}

/** The one model-facing envelope. No mode field. Verbatim text follows [MARKER]. */
object SteeringEnvelope {
    const val MARKER: String = "[New user message received while you were working]"

    fun modelFacing(verbatim: String): String = "$MARKER\n$verbatim"
}

object SteerRowText {
    const val UNPLACED_ORDINAL: Int = -1
}
