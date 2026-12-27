package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.SteerHandoffPort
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// ENC-1232 (TooManyFunctions): Cohesive single-slot steer surface; rollbackConsumed is the fold-failure counterpart of consumeAtBoundary.; grouping rejected: splitting would scatter the slot phase transitions.
@Suppress("TooManyFunctions")
internal class TurnSteering(
    private val steerPort: TurnSteerPort,
    private val handoff: SteerHandoffPort,
    private val newSteerId: () -> SteerId = { SteerId(UUID.randomUUID().toString()) },
) {
    private var slot: SteerRow? = null
    private val pendingTextState = MutableStateFlow<String?>(null)
    internal val pendingText: StateFlow<String?> = pendingTextState.asStateFlow()
    private val consumed = mutableListOf<ConsumedSteer>()
    private val handoffs = mutableListOf<DegradedSteerHandoff>()
    private val failures = mutableListOf<SteerHandoffFailure>()
    private val handoffsLock = Any()

    private fun publish(next: SteerRow?) {
        slot = next
        pendingTextState.value = next?.takeIf { it.phase == SteerPhase.PENDING }?.verbatim
    }

    fun consumedSteers(): List<ConsumedSteer> = consumed.toList()

    fun degradedHandoffs(): List<DegradedSteerHandoff> = synchronized(handoffsLock) { handoffs.toList() }

    /** Drops one handoff (a fence landed during degrade). The persisted plain message stays. */
    fun dropHandoff(id: SteerId) {
        synchronized(handoffsLock) { handoffs.removeAll { handoff -> handoff.id == id } }
    }

    /** Records one failed turn-end degrade beside the other steer outcomes. */
    fun recordHandoffFailure(failure: SteerHandoffFailure) {
        synchronized(handoffsLock) { failures += failure }
    }

    /** Every failed turn-end degrade, in order. */
    val handoffFailures: List<SteerHandoffFailure>
        get() = synchronized(handoffsLock) { failures.toList() }

    val pendingRow: SteerRow?
        get() = slot?.takeIf { it.phase == SteerPhase.PENDING }

    suspend fun adoptPending(assistantMessageId: MessageId) {
        if (slot != null) return
        publish(steerPort.pending().firstOrNull { it.assistantMessageId == assistantMessageId })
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
        publish(row)
        return SteerSubmitResult.Accepted(row)
    }

    suspend fun retract(id: SteerId): SteerPhase? {
        val current = slot ?: steerPort.load(id) ?: return null
        if (current.id != id) return current.phase
        if (current.phase != SteerPhase.PENDING) return current.phase
        val retracted = current.copy(phase = SteerPhase.RETRACTED)
        if (!steerPort.transition(retracted, SteerPhase.PENDING)) {
            val loaded = steerPort.load(id)
            publish(loaded)
            return loaded?.phase
        }
        publish(retracted)
        return SteerPhase.RETRACTED
    }

    suspend fun consumeAtBoundary(transcriptOrdinal: Int): ConsumedSteer? {
        val current = slot ?: return null
        if (current.phase != SteerPhase.PENDING) return null
        val placed = current.copy(phase = SteerPhase.CONSUMED, ordinal = transcriptOrdinal)
        if (!steerPort.transition(placed, SteerPhase.PENDING)) {
            publish(steerPort.load(current.id))
            return null
        }
        publish(placed)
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

    /**
     * Rolls one fold-consumed steer back to PENDING (ENC-1232). Unlike the
     * ENC-1223 DEGRADED rollback rejected there, no plain save can be in
     * flight for a CONSUMED row: degrade claims only from PENDING and
     * adoption takes only PENDING rows, so the CONSUMED -> PENDING CAS is
     * the only exit and cannot resurrect a saved plain message. Returns
     * the restored row only when this call performs the rollback.
     */
    suspend fun rollbackConsumed(id: SteerId): SteerRow? {
        val current = slot ?: return null
        if (current.id != id || current.phase != SteerPhase.CONSUMED) return null
        val pending = current.copy(phase = SteerPhase.PENDING, ordinal = SteerRowText.UNPLACED_ORDINAL)
        if (!steerPort.transition(pending, SteerPhase.CONSUMED)) {
            publish(steerPort.load(id))
            return null
        }
        publish(pending)
        consumed.removeAll { steer -> steer.id == id }
        return pending
    }

    suspend fun degradeIfPending(): DegradedSteerHandoff? {
        val current = slot ?: return null
        if (current.phase != SteerPhase.PENDING) return null
        val ready = degradeStoredSteer(steerPort, handoff, current) ?: return null
        publish(current.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN))
        synchronized(handoffsLock) { handoffs += ready }
        return ready
    }
}

/** Model-facing session messages for steers consumed in this turn, in order. */
fun TurnSession.sessionSteerMessages(): List<ChatMessage> =
    steerView.consumedSteers.map { steer ->
        ChatMessage(role = Role.USER, content = steer.modelFacingText)
    }

/**
 * Degrades one stored steer into a plain user message (ENC-1223).
 *
 * Claim first, then save. The PENDING -> DEGRADED transition is the only
 * cross-session claim: a replacement session adopts only PENDING rows, so
 * once this call claims the row no replacement can consume it mid-save, and
 * when the row was already consumed the claim fails and no plain message is
 * saved - never plain message plus consumed envelope.
 *
 * A failed save propagates unchanged and the row stays DEGRADED. Nothing
 * ever transitions DEGRADED back to PENDING (Chomp F2/F8): a rollback could
 * resurrect a row whose plain message a concurrent resume already saved,
 * and its catches could mask the original error. Instead the DEGRADED row
 * carries the verbatim durably, and presenting it again resumes the save:
 * the turn-end retry (slot still PENDING), a concurrent caller that lost
 * the claim, or the reconcile sweep over degraded rows. A resume whose
 * plain message already exists saves nothing and hands off nothing, so
 * presenters stay idempotent.
 */
internal suspend fun degradeStoredSteer(
    steerPort: TurnSteerPort,
    handoff: SteerHandoffPort,
    row: SteerRow,
): DegradedSteerHandoff? {
    if (row.phase != SteerPhase.PENDING && row.phase != SteerPhase.DEGRADED_TO_NEXT_TURN) return null
    val degraded = row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN)
    val stored =
        if (row.phase == SteerPhase.PENDING && steerPort.transition(degraded, SteerPhase.PENDING)) {
            row
        } else {
            // Claim lost or a DEGRADED row presented for resume. Only a stored
            // DEGRADED row with no plain message yet may be saved by this
            // call; CONSUMED or RETRACTED means no plain message is saved.
            resumableDegradedRow(steerPort, handoff, row.id) ?: return null
        }
    handoff.savePlainUserMessage(
        chatId = stored.chatId,
        steerId = stored.id,
        verbatim = stored.verbatim,
    )
    return DegradedSteerHandoff(
        id = stored.id,
        plainUserText = stored.verbatim,
        userMessageId = stored.id.toMessageId(),
        sendImmediately = true,
    )
}

/** The stored DEGRADED row for [id] when a resume may still save it, else null. */
private suspend fun resumableDegradedRow(
    steerPort: TurnSteerPort,
    handoff: SteerHandoffPort,
    id: SteerId,
): SteerRow? {
    val loaded = steerPort.load(id) ?: return null
    if (loaded.phase != SteerPhase.DEGRADED_TO_NEXT_TURN) return null
    if (handoff.plainMessageExists(id)) return null
    return loaded
}
