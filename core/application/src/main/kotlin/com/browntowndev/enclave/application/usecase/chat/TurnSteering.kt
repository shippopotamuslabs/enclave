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

/** Outcome of one successful rollback (ENC-1232): the restored row plus the consumed ordinal whose transcript segment the caller drops. */
internal data class RolledBackSteer(
    val row: SteerRow,
    val consumedOrdinal: Int?,
)

/**
 * Outcome of a consume-by-id claim (ENC-1355). [AlreadyConsumed] is distinct
 * from [NotClaimable] so the caller appends no second transcript segment for
 * a steer another claim already consumed.
 */
internal sealed interface ConsumeByIdResult {
    /** This call CAS-claimed the stored PENDING row; the caller appends its segment. */
    data class Consumed(
        val steer: ConsumedSteer,
    ) : ConsumeByIdResult

    /** The stored row is already CONSUMED; no segment may be appended again. */
    data object AlreadyConsumed : ConsumeByIdResult

    /** No claim: row missing, for another assistant message, or not PENDING. */
    data object NotClaimable : ConsumeByIdResult
}

// ENC-1232/ENC-1355 (TooManyFunctions): Cohesive single-slot steer surface; rollbackConsumed and consumeById are the by-id counterparts of consumeAtBoundary.; grouping rejected: splitting would scatter the slot phase transitions.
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

    // ENC-1232: rolled-back steers the engine has already folded. Retract stays
    // blocked until a re-consume or the turn-end degrade resolves them, so host
    // state cannot diverge from the engine-side delivery on retry.
    private val foldedAwaitingRetry = mutableSetOf<SteerId>()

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
        val current = slot ?: steerPort.load(id)
        return when {
            id in foldedAwaitingRetry -> steerPort.load(id)?.phase ?: current?.phase
            current == null -> null
            current.id != id -> current.phase
            current.phase != SteerPhase.PENDING -> current.phase
            else -> {
                val retracted = current.copy(phase = SteerPhase.RETRACTED)
                if (steerPort.transition(retracted, SteerPhase.PENDING)) {
                    publish(retracted)
                    SteerPhase.RETRACTED
                } else {
                    val loaded = steerPort.load(id)
                    publish(loaded)
                    loaded?.phase
                }
            }
        }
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
        foldedAwaitingRetry.remove(placed.id)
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
     * Consumes one stored steer by id (ENC-1355). Mirrors [rollbackConsumed]:
     * the stored row is loaded and CASed PENDING -> CONSUMED directly, so a
     * consume still lands when this session's slot does not hold [id] (a newer
     * submit overwrote it, it was never adopted, or the slot claim lost). Only
     * a PENDING row for [assistantMessageId] may claim; no plain save ever runs
     * on this path. The slot is published only when it is empty or already
     * holds [id], so a newer pending slot is never overwritten. An already
     * CONSUMED row returns [ConsumeByIdResult.AlreadyConsumed] and records
     * nothing, so the caller appends no second segment.
     */
    suspend fun consumeById(
        id: SteerId,
        assistantMessageId: MessageId,
        transcriptOrdinal: Int,
    ): ConsumeByIdResult {
        val stored = steerPort.load(id) ?: return ConsumeByIdResult.NotClaimable
        val unclaimablePhase = stored.phase != SteerPhase.PENDING && stored.phase != SteerPhase.CONSUMED
        if (stored.assistantMessageId != assistantMessageId || unclaimablePhase) {
            return ConsumeByIdResult.NotClaimable
        }
        if (stored.phase == SteerPhase.CONSUMED) {
            if (slot?.id == id) publish(stored)
            return ConsumeByIdResult.AlreadyConsumed
        }
        val placed = stored.copy(phase = SteerPhase.CONSUMED, ordinal = transcriptOrdinal)
        if (!steerPort.transition(placed, SteerPhase.PENDING)) {
            val reloaded = steerPort.load(id)
            if (slot?.id == id) publish(reloaded)
            return if (reloaded?.phase == SteerPhase.CONSUMED) {
                ConsumeByIdResult.AlreadyConsumed
            } else {
                ConsumeByIdResult.NotClaimable
            }
        }
        if (slot == null || slot?.id == id) publish(placed)
        foldedAwaitingRetry.remove(id)
        val consumedSteer =
            ConsumedSteer(
                id = placed.id,
                verbatim = placed.verbatim,
                modelFacingText = SteeringEnvelope.modelFacing(placed.verbatim),
                transcriptOrdinal = transcriptOrdinal,
            )
        consumed += consumedSteer
        return ConsumeByIdResult.Consumed(consumedSteer)
    }

    /**
     * Rolls one fold-consumed steer back to PENDING by id (ENC-1232). Unlike the
     * ENC-1223 DEGRADED rollback rejected there, no plain save can be in
     * flight for a CONSUMED row: degrade claims only from PENDING and
     * adoption takes only PENDING rows, so the CONSUMED -> PENDING CAS is
     * the only exit and cannot resurrect a saved plain message.
     *
     * Works when this session's slot does not own the id — a newer submit may
     * have overwritten the slot, or a fenced session's rollback may resolve to
     * its replacement: the stored row is loaded and CASed directly, any local
     * consumed entry is dropped, and the slot is disturbed only when it is
     * empty (adopting the restored row) or already holds this id.
     */
    suspend fun rollbackConsumed(id: SteerId): RolledBackSteer? {
        val pending = claimRollbackPending(id) ?: return null
        if (slot == null || slot?.id == id) publish(pending)
        return rolledBack(pending, id)
    }

    /** CASes the stored row for [id] CONSUMED -> PENDING. Null when no rollback claims it. */
    private suspend fun claimRollbackPending(id: SteerId): SteerRow? {
        val slotRow = slot
        if (slotRow?.id == id && slotRow.phase == SteerPhase.CONSUMED) {
            val pending = slotRow.copy(phase = SteerPhase.PENDING, ordinal = SteerRowText.UNPLACED_ORDINAL)
            return if (steerPort.transition(pending, SteerPhase.CONSUMED)) {
                pending
            } else {
                publish(steerPort.load(id))
                null
            }
        }
        val stored = steerPort.load(id) ?: return null
        if (stored.phase != SteerPhase.CONSUMED) return null
        val pending = stored.copy(phase = SteerPhase.PENDING, ordinal = SteerRowText.UNPLACED_ORDINAL)
        return if (steerPort.transition(pending, SteerPhase.CONSUMED)) pending else null
    }

    private fun rolledBack(
        pending: SteerRow,
        id: SteerId,
    ): RolledBackSteer {
        val consumedOrdinal = consumed.firstOrNull { steer -> steer.id == id }?.transcriptOrdinal
        consumed.removeAll { steer -> steer.id == id }
        foldedAwaitingRetry += id
        return RolledBackSteer(row = pending, consumedOrdinal = consumedOrdinal)
    }

    suspend fun degradeIfPending(): DegradedSteerHandoff? {
        val current = slot ?: return null
        if (current.phase != SteerPhase.PENDING) return null
        val ready = degradeStoredSteer(steerPort, handoff, current) ?: return null
        foldedAwaitingRetry.remove(current.id)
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
    return stored.toDegradedHandoff()
}

/** The canonical row-to-handoff mapping for a degraded steer (ENC-1265). */
internal fun SteerRow.toDegradedHandoff(): DegradedSteerHandoff =
    DegradedSteerHandoff(
        id = id,
        plainUserText = verbatim,
        userMessageId = id.toMessageId(),
        sendImmediately = true,
    )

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
