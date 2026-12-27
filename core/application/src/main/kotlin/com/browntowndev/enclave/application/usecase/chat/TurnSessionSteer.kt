package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ConsumedSteer
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.DegradedSteerHandoff
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.withLock

/** Outcome of the turn-end steer handoff: the settle payload plus the typed handoff result. */
internal data class SteerHandoffSettlement(
    val payload: List<MessageSnapshot>,
    val handoff: SteerHandoffResult,
)

/** Typed result of the turn-end steer handoff (ENC-1223, failures.md partial success). */
internal sealed interface SteerHandoffResult {
    /** No pending steer degraded: nothing pending, already settled, or this session is fenced. */
    data object NoPending : SteerHandoffResult

    /** The pending steer degraded into a plain user message ready for the next turn. */
    data class Degraded(
        val handoff: DegradedSteerHandoff,
    ) : SteerHandoffResult

    /** A fence landed during the degrade: the handoff is dropped, the plain message stays for manual send. */
    data class DroppedAfterFence(
        val handoff: DegradedSteerHandoff,
    ) : SteerHandoffResult

    /** The degrade failed after the settle committed. The cause stays intact and the row stays pending. */
    data class Failed(
        val failure: SteerHandoffFailure,
    ) : SteerHandoffResult
}

internal suspend fun TurnSession.handoffAfter(payload: List<MessageSnapshot>): SteerHandoffSettlement =
    SteerHandoffSettlement(payload, handoffPendingSteerOnTurnEnd())

/**
 * Turn end only. The caller settles first, so the assistant outcome commits
 * even when the degrade fails. A failure returns [SteerHandoffResult.Failed]
 * with the cause intact and records it for [steerHandoffFailures]; the row
 * stays pending for a retry. Cancellation propagates unchanged.
 */
internal suspend fun TurnSession.handoffPendingSteerOnTurnEnd(): SteerHandoffResult {
    if (steerView.isFenced) return SteerHandoffResult.NoPending
    try {
        val handoff = steerView.steering.degradeIfPending() ?: return SteerHandoffResult.NoPending
        // Fence recheck before commit (mirrors settleTerminalLocked): a fence
        // that landed during the degrade suspends drops the handoff. The
        // persisted plain message stays for manual send.
        if (steerView.isFenced) {
            steerView.steering.dropHandoff(handoff.id)
            return SteerHandoffResult.DroppedAfterFence(handoff)
        }
        return SteerHandoffResult.Degraded(handoff)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        val failure = SteerHandoffFailure(steerId = steerView.steering.pendingRow()?.id, cause = error)
        steerView.recordHandoffFailure(failure)
        return SteerHandoffResult.Failed(failure)
    }
}

/** One pending slot. A second submit is rejected and does not replace the first. */
suspend fun TurnSession.submitSteer(text: String): SteerSubmitResult =
    steerView.mutex.withLock {
        steerView.steering.submit(
            turnActive = !steerView.isFenced && steerView.hasActivePhase(),
            assistantMessageId = key.assistantMessageId,
            chatId = key.chatId,
            text = text,
        )
    }

/** Retracts [id] only while it is pending and this session is unfenced. Otherwise the phase is unchanged. */
suspend fun TurnSession.retractSteer(id: SteerId): SteerPhase? =
    steerView.mutex.withLock {
        if (steerView.isFenced) null else steerView.steering.retract(id)
    }

/** Retracts the pending steer in one mutex hold. Verbatim only when this call retracts it. */
suspend fun TurnSession.retractPendingSteer(): String? =
    steerView.mutex.withLock {
        if (steerView.isFenced) return null
        val pending = steerView.steering.pendingRow() ?: return null
        val phase = steerView.steering.retract(pending.id)
        pending.verbatim.takeIf { phase == SteerPhase.RETRACTED }
    }

suspend fun TurnSession.pendingSteer(): SteerRow? = steerView.mutex.withLock { steerView.steering.pendingRow() }

/** Verbatim while a steer is pending. Null after consume, retract, or degrade. */
fun TurnSession.observePendingSteer(): StateFlow<String?> = steerView.steering.pendingText

/** Consumes the pending steer once. The assistant prefix is not edited. */
suspend fun TurnSession.consumePendingAtBoundary(expectedId: SteerId? = null): ConsumedSteer? =
    steerView.mutex.withLock {
        if (steerView.isFenced) return null
        if (expectedId != null && steerView.steering.pendingRow()?.id != expectedId) return null
        val ordinal = steerView.nextSteerOrdinal(key.assistantMessageId)
        val consumed = steerView.steering.consumeAtBoundary(ordinal) ?: return null
        // ENC-1210: commit the consumed steer into the transcript in the same
        // mutex hold, at the next ordinal. The append is what makes a second
        // consume compute a higher ordinal (ENC-1254 duplicate-ordinal fix).
        steerView.appendUserSteer(key.assistantMessageId, consumed.verbatim)
        consumed
    }

fun TurnSession.consumedSteers(): List<ConsumedSteer> = steerView.steering.consumedSteers()

fun TurnSession.degradedHandoffs(): List<DegradedSteerHandoff> = steerView.steering.degradedHandoffs()
