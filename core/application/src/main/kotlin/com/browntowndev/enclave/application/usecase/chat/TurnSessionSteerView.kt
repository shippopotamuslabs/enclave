package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ConsumedSteer
import com.browntowndev.enclave.domain.model.chat.DegradedSteerHandoff
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Narrow steer-facing operations over [TurnSession] state (ENC-1223). The
 * session mutex, the phase map, the projector, and the steering slot stay
 * private here: extensions call one operation per steer action and never
 * compose locking, fence checks, and steering calls themselves. The session
 * builds the view from its own state; no constructor parameter grows.
 */
internal class TurnSessionSteerView(
    private val mutex: Mutex,
    private val steering: TurnSteering,
    private val phasesByMessage: ConcurrentHashMap<MessageId, TurnPhase>,
    private val projector: TurnMessageProjector,
    private val fencedProvider: () -> Boolean,
) {
    val isFenced: Boolean
        get() = fencedProvider()

    val pendingText: StateFlow<String?>
        get() = steering.pendingText

    val consumedSteers: List<ConsumedSteer>
        get() = steering.consumedSteers()

    val degradedHandoffs: List<DegradedSteerHandoff>
        get() = steering.degradedHandoffs()

    val handoffFailures: List<SteerHandoffFailure>
        get() = steering.handoffFailures

    suspend fun submitSteer(
        text: String,
        assistantMessageId: MessageId,
        chatId: ChatId,
    ): SteerSubmitResult =
        mutex.withLock {
            steering.submit(
                turnActive = !isFenced && phasesByMessage.values.any { phase -> phase is TurnPhase.Active },
                assistantMessageId = assistantMessageId,
                chatId = chatId,
                text = text,
            )
        }

    suspend fun retractSteer(id: SteerId): SteerPhase? =
        mutex.withLock {
            if (isFenced) null else steering.retract(id)
        }

    /** Retracts the pending steer in one mutex hold. Verbatim only when this call retracts it. */
    suspend fun retractPendingSteer(): String? =
        mutex.withLock {
            if (isFenced) return null
            val pending = steering.pendingRow ?: return null
            val phase = steering.retract(pending.id)
            pending.verbatim.takeIf { phase == SteerPhase.RETRACTED }
        }

    suspend fun pendingSteer(): SteerRow? = mutex.withLock { steering.pendingRow }

    /** Consumes the pending steer once under the session lock. The assistant prefix is not edited. */
    suspend fun consumeSteer(
        expectedId: SteerId?,
        assistantMessageId: MessageId,
    ): ConsumedSteer? =
        mutex.withLock {
            if (isFenced) return null
            val prefix =
                projector
                    .projectAll()
                    .messages[assistantMessageId]
                    ?.transcriptSegments
                    .orEmpty()
            val ordinal = (prefix.maxOfOrNull { segment -> segment.ordinal } ?: SteerRowText.UNPLACED_ORDINAL) + 1
            // ENC-1355: the slot may not hold the folded id (overwritten by a
            // newer submit, never adopted, or the slot CAS lost). Consume the
            // stored row by id instead of missing, so settle cannot degrade a
            // plain copy of a steer the engine already folded. An already
            // consumed id appends no second segment.
            if (expectedId != null && steering.pendingRow?.id != expectedId) {
                return when (val result = steering.consumeById(expectedId, assistantMessageId, ordinal)) {
                    is ConsumeByIdResult.Consumed -> {
                        projector.appendUserSteer(assistantMessageId, result.steer.verbatim)
                        result.steer
                    }
                    ConsumeByIdResult.AlreadyConsumed, ConsumeByIdResult.NotClaimable -> null
                }
            }
            val consumed = steering.consumeAtBoundary(ordinal) ?: return null
            // ENC-1210: commit the consumed steer into the transcript in the same
            // mutex hold, at the next ordinal. The append is what makes a second
            // consume compute a higher ordinal (ENC-1254 duplicate-ordinal fix).
            projector.appendUserSteer(assistantMessageId, consumed.verbatim)
            consumed
        }

    /**
     * Rolls one fold-consumed steer back to pending and drops its transcript segment (ENC-1232).
     * Runs even when fenced: restoring the stored PENDING row lets a replacement
     * session or the reconcile sweep rescue it after this session is gone.
     */
    suspend fun rollbackConsumedSteer(
        id: SteerId,
        assistantMessageId: MessageId,
    ): Boolean =
        mutex.withLock {
            val rolled = steering.rollbackConsumed(id) ?: return false
            rolled.consumedOrdinal?.let { ordinal ->
                projector.removeUserSteer(assistantMessageId, ordinal, rolled.row.verbatim)
            }
            true
        }

    /** Degrades the pending steer. Caller holds the session mutex (the turn-end settle path). */
    suspend fun degradeIfPending(): DegradedSteerHandoff? = steering.degradeIfPending()

    /** Drops one handoff (a fence landed during degrade). The persisted plain message stays. */
    fun dropHandoff(id: SteerId) = steering.dropHandoff(id)

    /** Records one failed turn-end degrade and returns it as the typed partial outcome. */
    fun recordDegradeFailure(error: Exception): SteerHandoffResult.Failed {
        val failure = SteerHandoffFailure(steerId = steering.pendingRow?.id, cause = error)
        steering.recordHandoffFailure(failure)
        return SteerHandoffResult.Failed(failure)
    }
}

/** Every failed turn-end degrade, in order. The settle committed each time; the row stays resumable. */
internal fun TurnSession.steerHandoffFailures(): List<SteerHandoffFailure> = steerView.handoffFailures
