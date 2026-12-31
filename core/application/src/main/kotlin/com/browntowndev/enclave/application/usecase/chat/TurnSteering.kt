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
    // Pending steers in FIFO order (ENC-1355). Only PENDING rows live here:
    // consumed, degraded, and retracted rows leave the queue and are read
    // back through the port. Held ids stay queued but delivery skips them.
    private val queue = mutableListOf<SteerRow>()
    private val heldIds = mutableSetOf<SteerId>()
    private val queueState = MutableStateFlow<List<QueuedSteer>>(emptyList())
    internal val pendingQueue: StateFlow<List<QueuedSteer>> = queueState.asStateFlow()
    private val pendingTextState = MutableStateFlow<String?>(null)

    // Legacy single-steer text: the first non-held verbatim (ENC-1355). The
    // queue flow supersedes it; feature code still reads it until the UI
    // migration, so it stays as a compatibility shim.
    internal val pendingText: StateFlow<String?> = pendingTextState.asStateFlow()
    private val consumed = mutableListOf<ConsumedSteer>()
    private val handoffs = mutableListOf<DegradedSteerHandoff>()
    private val failures = mutableListOf<SteerHandoffFailure>()
    private val handoffsLock = Any()

    // ENC-1232: rolled-back steers the engine has already folded. Retract stays
    // blocked until a re-consume or the turn-end degrade resolves them, so host
    // state cannot diverge from the engine-side delivery on retry.
    private val foldedAwaitingRetry = mutableSetOf<SteerId>()

    /** Row whose degrade attempt failed last; names the failure record. Null outside a failed drain. */
    internal var degradeAttemptId: SteerId? = null
        private set

    private fun publish() {
        queueState.value = queue.map { row -> QueuedSteer(row = row, held = row.id in heldIds) }
        pendingTextState.value = queue.firstOrNull { row -> row.id !in heldIds }?.verbatim
    }

    private fun removeQueued(id: SteerId) {
        queue.removeAll { row -> row.id == id }
        heldIds.remove(id)
    }

    /**
     * Re-reads one queued row after a lost CAS and syncs the queue entry:
     * a still-pending store row replaces the entry in place, any other
     * phase (or a missing row) drops the entry. Returns the stored row.
     */
    private suspend fun syncQueuedFromStore(id: SteerId): SteerRow? {
        val loaded = steerPort.load(id)
        val index = queue.indexOfFirst { row -> row.id == id }
        if (index >= 0) {
            if (loaded?.phase == SteerPhase.PENDING) {
                queue[index] = loaded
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
        get() = queue.firstOrNull { row -> row.id !in heldIds }

    /** Every pending steer in FIFO order, held rows included. */
    fun pendingRows(): List<SteerRow> = queue.toList()

    fun isHeld(id: SteerId): Boolean = id in heldIds

    /** Holds one queued steer from delivery (ENC-1355 edit flow). False when the id is not queued. */
    fun hold(id: SteerId): Boolean {
        if (queue.none { row -> row.id == id }) return false
        heldIds += id
        publish()
        return true
    }

    /** Releases one held steer back to delivery. True only when it was held. */
    fun release(id: SteerId): Boolean {
        val wasHeld = heldIds.remove(id)
        if (wasHeld) publish()
        return wasHeld
    }

    /** Adopts every stored pending steer for [assistantMessageId] in FIFO order, skipping ids already queued. */
    suspend fun adoptPending(assistantMessageId: MessageId) {
        val stored =
            steerPort.pending().filter { row -> row.assistantMessageId == assistantMessageId }
        var changed = false
        stored.forEach { row ->
            if (queue.none { queued -> queued.id == row.id }) {
                queue += row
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
        queue += row
        publish()
        return SteerSubmitResult.Accepted(row)
    }

    /** Retracts the queued steer [id] wherever it sits (held included). Retracting a held steer clears its hold. */
    suspend fun retract(id: SteerId): SteerPhase? {
        if (id in foldedAwaitingRetry) {
            return steerPort.load(id)?.phase ?: queue.firstOrNull { row -> row.id == id }?.phase
        }
        val current = queue.firstOrNull { row -> row.id == id } ?: steerPort.load(id) ?: return null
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
        val index = queue.indexOfFirst { row -> row.id == id }
        if (index >= 0) {
            queue[index] = queue[index].copy(verbatim = text)
            publish()
        }
        return true
    }

    /** Consumes the first non-held pending steer at a boundary. Held steers stay queued. */
    suspend fun consumeAtBoundary(transcriptOrdinal: Int): ConsumedSteer? {
        val current = queue.firstOrNull { row -> row.id !in heldIds } ?: return null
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
     * A held steer is never consumed, by id included. On success the id
     * leaves the queue wherever it sat. Returns the claimed steer on CAS
     * success and null otherwise (already consumed, held, or not claimable:
     * row missing, wrong assistant message, a phase other than
     * PENDING/CONSUMED, or a CAS lost to a non-consumed reload). An already
     * CONSUMED row records nothing, and the caller appends no segment
     * because it sees null.
     */
    suspend fun consumeById(
        id: SteerId,
        assistantMessageId: MessageId,
        transcriptOrdinal: Int,
    ): ConsumedSteer? {
        val stored = steerPort.load(id) ?: return null
        val unclaimablePhase = stored.phase != SteerPhase.PENDING && stored.phase != SteerPhase.CONSUMED
        if (id in heldIds || stored.assistantMessageId != assistantMessageId || unclaimablePhase) return null
        if (stored.phase == SteerPhase.CONSUMED) {
            if (queue.any { row -> row.id == id }) {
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
        queue.removeAll { row -> row.id == id }
        queue.add(0, pending)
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
     * Degrades every pending steer FIFO (ENC-1355), held rows included: each
     * row claims through [degradeStoredSteer] in queue order and leaves the
     * queue, so the plain messages save in submission order. A row the
     * degrade declines (already consumed, or its plain message already
     * saved) simply leaves the queue. The first failure stops the drain:
     * rows degraded so far stay degraded, the failing row stays at the
     * queue head with its store row DEGRADED and resumable, and rows after
     * it stay PENDING for the next settle or the reconcile sweep. The
     * failure propagates unchanged; the caller records it against
     * [degradeAttemptId].
     */
    suspend fun degradeIfPending(): List<DegradedSteerHandoff> {
        val drained = mutableListOf<DegradedSteerHandoff>()
        while (true) {
            val current = queue.firstOrNull() ?: break
            degradeAttemptId = current.id
            val ready = degradeStoredSteer(steerPort, handoff, current)
            removeQueued(current.id)
            publish()
            if (ready != null) {
                foldedAwaitingRetry.remove(current.id)
                synchronized(handoffsLock) { handoffs += ready }
                drained += ready
            }
        }
        degradeAttemptId = null
        return drained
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
