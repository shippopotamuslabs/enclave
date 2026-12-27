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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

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

    fun pendingRow(): SteerRow? = slot?.takeIf { it.phase == SteerPhase.PENDING }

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

    suspend fun degradeIfPending(): DegradedSteerHandoff? {
        val current = slot ?: return null
        if (current.phase != SteerPhase.PENDING) return null
        val ready = degradeStoredSteer(steerPort, handoff, current) ?: return null
        publish(current.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN))
        synchronized(handoffsLock) { handoffs += ready }
        return ready
    }
}

/** Typed diagnostic for a failed turn-end degrade: the settle committed, the steer stays pending. */
data class SteerHandoffFailure(
    val steerId: SteerId?,
    val cause: Throwable,
)

/** Model-facing session messages for steers consumed in this turn, in order. */
fun TurnSession.sessionSteerMessages(): List<ChatMessage> =
    steerView.steering.consumedSteers().map { steer ->
        ChatMessage(role = Role.USER, content = steer.modelFacingText)
    }

/**
 * Degrades one stored steer into a plain user message (ENC-1223).
 *
 * Claim first, then save. The PENDING -> DEGRADED transition is the only
 * cross-session claim: a replacement session adopts only PENDING rows, so
 * once this call claims the row no replacement can consume it mid-save, and
 * when the row was already consumed the claim fails and no plain message is
 * saved — never plain message plus consumed envelope. The save stays
 * retryable two ways. A failed save rolls this call's claim back to PENDING,
 * so the existing pending paths retry it; a process death between claim and
 * save leaves the DEGRADED row carrying the verbatim, and presenting that row
 * resumes the save. The production writer keys the plain message by steer
 * id, so a resumed save cannot insert a second row.
 */
internal suspend fun degradeStoredSteer(
    steerPort: TurnSteerPort,
    handoff: SteerHandoffPort,
    row: SteerRow,
): DegradedSteerHandoff? {
    if (row.phase != SteerPhase.PENDING && row.phase != SteerPhase.DEGRADED_TO_NEXT_TURN) return null
    val degraded = row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN)
    var claimedByThisCall = false
    if (row.phase == SteerPhase.PENDING) {
        if (steerPort.transition(degraded, SteerPhase.PENDING)) {
            claimedByThisCall = true
        } else {
            // Another actor moved the row. Only a DEGRADED claim is resumable:
            // its owner may have died before saving. CONSUMED or RETRACTED
            // means no plain message is saved.
            val loaded = steerPort.load(row.id) ?: return null
            if (loaded.phase != SteerPhase.DEGRADED_TO_NEXT_TURN) return null
        }
    }
    try {
        handoff.savePlainUserMessage(
            chatId = row.chatId,
            steerId = row.id,
            verbatim = row.verbatim,
        )
    } catch (error: CancellationException) {
        rollbackClaim(steerPort, row, claimedByThisCall, error)
        throw error
    } catch (error: Exception) {
        rollbackClaim(steerPort, row, claimedByThisCall, error)
        throw error
    }
    return DegradedSteerHandoff(
        id = degraded.id,
        plainUserText = degraded.verbatim,
        userMessageId = degraded.id.toMessageId(),
        sendImmediately = true,
    )
}

/**
 * Returns this call's claim to PENDING after a failed save, best effort under
 * NonCancellable. A failed rollback leaves the DEGRADED row, which the resume
 * branch above can still save from; the rollback failure rides as suppressed.
 */
private suspend fun rollbackClaim(
    steerPort: TurnSteerPort,
    row: SteerRow,
    claimedByThisCall: Boolean,
    cause: Throwable,
) {
    if (!claimedByThisCall) return
    try {
        withContext(NonCancellable) {
            steerPort.transition(row.copy(phase = SteerPhase.PENDING), SteerPhase.DEGRADED_TO_NEXT_TURN)
        }
    } catch (error: CancellationException) {
        // NonCancellable makes this near-impossible; propagate it unchanged.
        // The DEGRADED row stays resumable either way.
        throw error
    } catch (rollbackError: Throwable) {
        // The caller is already failing with the save failure: never mask it.
        if (rollbackError !== cause) cause.addSuppressed(rollbackError)
    }
}
