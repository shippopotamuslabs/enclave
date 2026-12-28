package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.SteerHandoffWriter
import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.ConsumedSteer
import com.browntowndev.enclave.domain.model.chat.DegradedSteerHandoff
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import java.util.UUID

/** One pending slot. Callers hold the session mutex. Consumption only appends. */
internal class TurnSteering(
    private val steerPort: TurnSteerPort,
    private val handoff: SteerHandoffWriter,
    private val newSteerId: () -> SteerId = { SteerId(UUID.randomUUID().toString()) },
) {
    private var slot: SteerRow? = null
    private val consumed = mutableListOf<ConsumedSteer>()
    private val handoffs = mutableListOf<DegradedSteerHandoff>()

    fun consumedSteers(): List<ConsumedSteer> = consumed.toList()

    fun degradedHandoffs(): List<DegradedSteerHandoff> = handoffs.toList()

    fun sessionSteerMessages(): List<ChatMessage> = consumed.map { steer ->
        ChatMessage(role = Role.USER, content = steer.modelFacingText)
    }

    suspend fun adoptPending(assistantMessageId: MessageId) {
        if (slot != null) return
        slot = steerPort.pending().firstOrNull { it.assistantMessageId == assistantMessageId }
    }

    suspend fun submit(
        turnActive: Boolean,
        assistantMessageId: MessageId,
        chatId: ChatId,
        text: String,
    ): SteerSubmitResult {
        if (!turnActive) return SteerSubmitResult.RejectedNotActive
        if (text.isBlank()) return SteerSubmitResult.RejectedBlank
        val occupied = steerPort.pending().firstOrNull { it.assistantMessageId == assistantMessageId }
        if (occupied != null) return SteerSubmitResult.RejectedOccupied(occupied)
        val row =
            SteerRow(
                id = newSteerId(),
                assistantMessageId = assistantMessageId,
                chatId = chatId,
                phase = SteerPhase.PENDING,
                verbatim = text,
                ordinal = SteerRowText.UNPLACED_ORDINAL,
            )
        if (!steerPort.insertPending(row)) {
            val current = steerPort.pending().firstOrNull { it.assistantMessageId == assistantMessageId }
            return if (current == null) {
                SteerSubmitResult.RejectedNotActive
            } else {
                SteerSubmitResult.RejectedOccupied(current)
            }
        }
        slot = row
        return SteerSubmitResult.Accepted(row)
    }

    suspend fun retract(id: SteerId): SteerPhase? {
        val current = slot ?: steerPort.load(id) ?: return null
        if (current.id != id) return current.phase
        if (current.phase != SteerPhase.PENDING) return current.phase
        val retracted = current.copy(phase = SteerPhase.RETRACTED)
        if (!steerPort.transition(retracted, SteerPhase.PENDING)) {
            return steerPort.load(id)?.phase
        }
        slot = retracted
        return SteerPhase.RETRACTED
    }

    suspend fun consumeAtBoundary(transcriptOrdinal: Int): ConsumedSteer? {
        val current = slot ?: return null
        if (current.phase != SteerPhase.PENDING) return null
        val placed = current.copy(phase = SteerPhase.CONSUMED, ordinal = transcriptOrdinal)
        if (!steerPort.transition(placed, SteerPhase.PENDING)) return null
        slot = placed
        val consumedSteer =
            ConsumedSteer(
                id = placed.id,
                verbatim = placed.verbatim,
                modelFacingText = SteeringEnvelope.modelFacing(placed.verbatim),
                transcriptOrdinal = transcriptOrdinal,
            )
        consumed += consumedSteer
        return consumedSteer
    }

    suspend fun degradeIfPending(): DegradedSteerHandoff? {
        val current = slot ?: return null
        val ready = degradeStoredSteer(steerPort, handoff, current) ?: return null
        slot = current.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN)
        handoffs += ready
        return ready
    }
}

internal suspend fun degradeStoredSteer(
    steerPort: TurnSteerPort,
    handoff: SteerHandoffWriter,
    row: SteerRow,
): DegradedSteerHandoff? {
    if (row.phase != SteerPhase.PENDING) return null
    handoff.savePlainUserMessage(
        chatId = row.chatId,
        steerId = row.id,
        verbatim = row.verbatim,
    )
    val degraded = row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN)
    if (!steerPort.transition(degraded, SteerPhase.PENDING)) return null
    return DegradedSteerHandoff(
        id = degraded.id,
        plainUserText = degraded.verbatim,
        userMessageId = degraded.id.toMessageId(),
        sendImmediately = true,
    )
}
