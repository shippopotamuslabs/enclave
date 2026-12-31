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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Outcome of one successful rollback (ENC-1232): the restored row plus the consumed ordinal whose transcript segment the caller drops. */
internal data class RolledBackSteer(
    val row: SteerRow,
    val consumedOrdinal: Int?,
)

/** Outcome of one turn-end degrade drain (ENC-1355): handoffs landed before any stop, plus the failure that stopped it. */
internal data class DegradedDrainResult(
    val drained: List<DegradedSteerHandoff>,
    val failure: SteerHandoffFailure?,
)

/**
 * One pending steer in the composer queue (ENC-1355): its stored row plus
 * the hold-from-delivery flag. A held steer stays visible and editable but
 * boundary delivery skips it until release.
 */
data class QueuedSteer(
    val row: SteerRow,
    val held: Boolean,
)

// ENC-1232/ENC-1355 (TooManyFunctions): Cohesive queue steer surface; rollbackConsumed and consumeById are the by-id counterparts of consumeAtBoundary.; grouping rejected: splitting would scatter the queue phase transitions.
@Suppress("TooManyFunctions")
internal class TurnSteering(
    private val steerPort: TurnSteerPort,
    private val handoff: SteerHandoffPort,
    private val newSteerId: () -> SteerId = { SteerId(UUID.randomUUID().toString()) },
) {
    // Pending steers in FIFO order, held flag on the entry itself (ENC-1355).
    // Only PENDING rows live here: consumed, degraded, and retracted rows
    // leave the queue and are read back through the port.
    private val queue = mutableListOf<QueuedSteer>()
    private val queueState = MutableStateFlow<List<QueuedSteer>>(emptyList())
    internal val pendingQueue: StateFlow<List<QueuedSteer>> = queueState.asStateFlow()
    private val consumed = mutableListOf<ConsumedSteer>()
    private val handoffs = mutableListOf<DegradedSteerHandoff>()
    private val failures = mutableListOf<SteerHandoffFailure>()
    private val handoffsLock = Any()

    // ENC-1232: rolled-back steers the engine has already folded. Retract stays
    // blocked until a re-consume or the turn-end degrade resolves them, so host
    // state cannot diverge from the engine-side delivery on retry.
    private val foldedAwaitingRetry = mutableSetOf<SteerId>()

    private fun publish() {
        queueState.value = queue.toList()
    }

    private fun indexOfQueued(id: SteerId): Int = queue.indexOfFirst { entry -> entry.row.id == id }

    private fun removeQueued(id: SteerId) {
        queue.removeAll { entry -> entry.row.id == id }
    }

    /**
     * Re-reads one queued row after a lost CAS and syncs the queue entry:
     * a still-pending store row replaces the entry row in place (hold kept),
     * any other phase (or a missing row) drops the entry. Returns the stored row.
     */
    private suspend fun syncQueuedFromStore(id: SteerId): SteerRow? {
        val loaded = steerPort.load(id)
        val index = indexOfQueued(id)
        if (index >= 0) {
            if (loaded?.phase == SteerPhase.PENDING) {
                queue[index] = queue[index].copy(row = loaded)
            } else {
                removeQueued(id)
            }
            publish()
        }
        return loaded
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

    /** First pending steer delivery may take: the oldest queued row that is not held. */
    val pendingRow: SteerRow?
        get() = queue.firstOrNull { entry -> !entry.held }?.row

    /** Every pending steer in FIFO order, held rows included. */
    fun pendingRows(): List<SteerRow> = queue.map { entry -> entry.row }

    fun isHeld(id: SteerId): Boolean = queue.firstOrNull { entry -> entry.row.id == id }?.held == true

    /** Holds one queued steer from delivery (ENC-1355 edit flow). False when the id is not queued. */
    fun hold(id: SteerId): Boolean {
        val index = indexOfQueued(id)
        if (index < 0) return false
        queue[index] = queue[index].copy(held = true)
        publish()
        return true
    }

    /** Releases one held steer back to delivery. True only when it was held. */
    fun release(id: SteerId): Boolean {
        val index = indexOfQueued(id)
        if (index < 0 || !queue[index].held) return false
        queue[index] = queue[index].copy(held = false)
        publish()
        return true
    }

    /** Adopts every stored pending steer for [assistantMessageId] in FIFO order, skipping ids already queued. */
    suspend fun adoptPending(assistantMessageId: MessageId) {
        val stored =
            steerPort.pending().filter { row -> row.assistantMessageId == assistantMessageId }
        var changed = false
        stored.forEach { row ->
            if (indexOfQueued(row.id) < 0) {
                queue += QueuedSteer(row = row, held = false)
                changed = true
            }
        }
        if (changed) publish()
    }

    /** Appends one steer to the queue tail. Blank and inactive submits reject as before (ENC-1355). */
    suspend fun submit(
        turnActive: Boolean,
        assistantMessageId: MessageId,
        chatId: ChatId,
        text: String,
    ): SteerSubmitResult {
        if (!turnActive) return SteerSubmitResult.RejectedNotActive
        if (text.isBlank()) return SteerSubmitResult.RejectedBlank
        val row =
            SteerRow(
                id = newSteerId(),
                assistantMessageId = assistantMessageId,
                chatId = chatId,
                phase = SteerPhase.PENDING,
                verbatim = text,
                ordinal = SteerRowText.UNPLACED_ORDINAL,
            )
        // insertPending refuses only a duplicate id; that race reads as not-active.
        if (!steerPort.insertPending(row)) return SteerSubmitResult.RejectedNotActive
        queue += QueuedSteer(row = row, held = false)
        publish()
        return SteerSubmitResult.Accepted(row)
    }

    /** Retracts the queued steer [id] wherever it sits (held included). The entry and its hold leave with it. */
    suspend fun retract(id: SteerId): SteerPhase? {
        if (id in foldedAwaitingRetry) {
            return steerPort.load(id)?.phase ?: queue.firstOrNull { entry -> entry.row.id == id }?.row?.phase
        }
        val current =
            queue.firstOrNull { entry -> entry.row.id == id }?.row ?: steerPort.load(id) ?: return null
        if (current.phase != SteerPhase.PENDING) return current.phase
        val retracted = current.copy(phase = SteerPhase.RETRACTED)
        if (!steerPort.transition(retracted, SteerPhase.PENDING)) {
            return syncQueuedFromStore(id)?.phase ?: current.phase
        }
        removeQueued(id)
        publish()
        return SteerPhase.RETRACTED
    }

    /**
     * Rewrites the verbatim of one PENDING steer (ENC-1355). Held steers are
     * editable while delivery stays suspended; a consumed steer keeps the
     * verbatim the engine folded. False for blank text or a non-pending row.
     */
    suspend fun updateVerbatim(
        id: SteerId,
        text: String,
    ): Boolean {
        if (text.isBlank()) return false
        if (!steerPort.updatePendingVerbatim(id, text)) return false
        val index = indexOfQueued(id)
        if (index >= 0) {
            queue[index] = queue[index].copy(row = queue[index].row.copy(verbatim = text))
            publish()
        }
        return true
    }

    /** Consumes the first non-held pending steer at a boundary. Held steers stay queued. */
    suspend fun consumeAtBoundary(transcriptOrdinal: Int): ConsumedSteer? {
        val current = queue.firstOrNull { entry -> !entry.held }?.row ?: return null
        val placed = current.copy(phase = SteerPhase.CONSUMED, ordinal = transcriptOrdinal)
        if (!steerPort.transition(placed, SteerPhase.PENDING)) {
            syncQueuedFromStore(current.id)
            return null
        }
        removeQueued(current.id)
        publish()
        return recordConsumed(placed, transcriptOrdinal)
    }

    /** Records one CAS-claimed consume: clears the retry hold, builds the envelope, and stores the outcome. */
    private fun recordConsumed(
        placed: SteerRow,
        transcriptOrdinal: Int,
    ): ConsumedSteer {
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
     * consume still lands when this session's queue does not hold [id] (it
     * was never adopted, or the queue claim lost). Only a PENDING row for
     * [assistantMessageId] may claim; no plain save ever runs on this path.
     * A by-id consume claims a held entry too: peek and boundary delivery
     * skip held rows, so a held id arriving here means the cloud fold raced
     * the hold and provider delivery already happened; the entry (and its
     * hold) leaves the queue. Returns the claimed steer on CAS success and
     * null otherwise (already consumed, or not claimable: row missing,
     * wrong assistant message, a phase other than PENDING/CONSUMED, or a
     * CAS lost to a non-consumed reload). An already CONSUMED row records
     * nothing, and the caller appends no segment because it sees null.
     */
    suspend fun consumeById(
        id: SteerId,
        assistantMessageId: MessageId,
        transcriptOrdinal: Int,
    ): ConsumedSteer? {
        val stored = steerPort.load(id) ?: return null
        val unclaimablePhase = stored.phase != SteerPhase.PENDING && stored.phase != SteerPhase.CONSUMED
        if (stored.assistantMessageId != assistantMessageId || unclaimablePhase) return null
        if (stored.phase == SteerPhase.CONSUMED) {
            if (indexOfQueued(id) >= 0) {
                removeQueued(id)
                publish()
            }
            return null
        }
        val placed = stored.copy(phase = SteerPhase.CONSUMED, ordinal = transcriptOrdinal)
        if (!steerPort.transition(placed, SteerPhase.PENDING)) {
            syncQueuedFromStore(id)
            return null
        }
        removeQueued(id)
        publish()
        return recordConsumed(placed, transcriptOrdinal)
    }

    /**
     * Rolls one fold-consumed steer back to pending (ENC-1232). Unlike the
     * ENC-1223 DEGRADED rollback rejected there, no plain save can be in
     * flight for a CONSUMED row: degrade claims only from PENDING and
     * adoption takes only PENDING rows, so the CONSUMED -> PENDING CAS is
     * the only exit and cannot resurrect a saved plain message.
     *
     * Works when this session's queue does not own the id — a fenced
     * session's rollback may resolve to its replacement: the stored row is
     * loaded and CASed directly, any local consumed entry is dropped, and
     * the restored row re-enters at the queue head (ENC-1355) because it
     * was delivered ahead of every steer submitted since.
     */
    suspend fun rollbackConsumed(id: SteerId): RolledBackSteer? {
        val pending = claimRollbackPending(id) ?: return null
        removeQueued(id)
        queue.add(0, QueuedSteer(row = pending, held = false))
        publish()
        return rolledBack(pending, id)
    }

    /** CASes the stored row for [id] CONSUMED -> PENDING. Null when no rollback claims it. */
    private suspend fun claimRollbackPending(id: SteerId): SteerRow? {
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

    /**
     * Degrades pending steers FIFO from the head (ENC-1355): each row claims
     * through [degradeStoredSteer] in queue order and leaves the queue, so
     * the plain messages save in submission order. A row the degrade
     * declines (already consumed, or its plain message already saved)
     * simply leaves the queue. The drain stops at a held head entry: the
     * held steer and everything behind it stay PENDING for release, a
     * replacement session, or the reconcile sweep. The first failure also
     * stops the drain: it records the failure against the attempting row
     * exactly once and returns it in the result, rows drained before it
     * stay degraded, and the failing row stays at the queue head with its
     * store row DEGRADED and resumable. Cancellation propagates unchanged.
     */
    suspend fun degradeIfPending(): DegradedDrainResult {
        val drained = mutableListOf<DegradedSteerHandoff>()
        var entry = queue.firstOrNull()
        while (entry != null && !entry.held) {
            val current = entry.row
            val ready =
                try {
                    degradeStoredSteer(steerPort, handoff, current)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    val failure = SteerHandoffFailure(steerId = current.id, cause = error)
                    recordHandoffFailure(failure)
                    return DegradedDrainResult(drained = drained, failure = failure)
                }
            removeQueued(current.id)
            publish()
            if (ready != null) {
                foldedAwaitingRetry.remove(current.id)
                synchronized(handoffsLock) { handoffs += ready }
                drained += ready
            }
            entry = queue.firstOrNull()
        }
        return DegradedDrainResult(drained = drained, failure = null)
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
 * the turn-end retry (queue head still PENDING), a concurrent caller that lost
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
