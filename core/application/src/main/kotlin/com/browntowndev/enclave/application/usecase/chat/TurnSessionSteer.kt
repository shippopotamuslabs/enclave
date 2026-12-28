// ENC-1232 (TooManyFunctions): Cohesive TurnSession steer extension surface; rollbackFoldedSteer is the fold-failure counterpart of consumePendingAtBoundary.; grouping rejected: splitting would scatter the session steer API.
@file:Suppress("TooManyFunctions")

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

/**
 * Typed diagnostic for a failed steer degrade: the settle committed
 * (turn-end path) or the sweep moved on (reconcile path), and the claimed
 * row stays DEGRADED, resumable by a later degrade attempt or the
 * reconcile sweep. Public so production callers outside this module can
 * log reconcile failures. Co-located with [SteerHandoffResult], which
 * stays internal.
 */
data class SteerHandoffFailure(
    val steerId: SteerId?,
    val cause: Throwable,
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

    /** The degrade failed after the settle committed. The cause stays intact; the row stays resumable. */
    data class Failed(
        val failure: SteerHandoffFailure,
    ) : SteerHandoffResult
}

internal suspend fun TurnSession.handoffAfter(payload: List<MessageSnapshot>): List<MessageSnapshot> {
    handoffPendingSteerOnTurnEnd()
    return payload
}

/**
 * Turn end only. The caller settles first, so the assistant outcome commits
 * even when the degrade fails. A failure returns [SteerHandoffResult.Failed]
 * with the cause intact and records it in the steering outcome state for
 * [steerHandoffFailures]; the claimed row stays DEGRADED for a retry or the
 * reconcile resume sweep. Cancellation propagates unchanged.
 */
internal suspend fun TurnSession.handoffPendingSteerOnTurnEnd(): SteerHandoffResult {
    if (steerView.isFenced) return SteerHandoffResult.NoPending
    try {
        val handoff = steerView.degradeIfPending() ?: return SteerHandoffResult.NoPending
        // Fence recheck before commit (mirrors settleTerminalLocked): a fence
        // that landed during the degrade suspends drops the handoff. The
        // persisted plain message stays for manual send.
        if (steerView.isFenced) {
            steerView.dropHandoff(handoff.id)
            return SteerHandoffResult.DroppedAfterFence(handoff)
        }
        return SteerHandoffResult.Degraded(handoff)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        return steerView.recordDegradeFailure(error)
    }
}

/** One pending slot. A second submit is rejected and does not replace the first. */
suspend fun TurnSession.submitSteer(text: String): SteerSubmitResult =
    steerView.submitSteer(text, key.assistantMessageId, key.chatId)

/** Retracts [id] only while it is pending and this session is unfenced. Otherwise the phase is unchanged. */
suspend fun TurnSession.retractSteer(id: SteerId): SteerPhase? = steerView.retractSteer(id)

/** Retracts the pending steer in one mutex hold. Verbatim only when this call retracts it. */
suspend fun TurnSession.retractPendingSteer(): String? = steerView.retractPendingSteer()

suspend fun TurnSession.pendingSteer(): SteerRow? = steerView.pendingSteer()

/** Verbatim while a steer is pending. Null after consume, retract, or degrade. */
fun TurnSession.observePendingSteer(): StateFlow<String?> = steerView.pendingText

/** Consumes the pending steer once. The assistant prefix is not edited. */
suspend fun TurnSession.consumePendingAtBoundary(expectedId: SteerId? = null): ConsumedSteer? =
    steerView.consumeSteer(expectedId, key.assistantMessageId)

/**
 * Rolls a fold-consumed steer back to pending (ENC-1232): its provider call was
 * cancelled or failed before success, so nothing was delivered. True only when
 * this call performs the rollback; a retry re-consumes or settle degrades plain.
 */
suspend fun TurnSession.rollbackFoldedSteer(id: SteerId): Boolean =
    steerView.rollbackConsumedSteer(id, key.assistantMessageId)

fun TurnSession.consumedSteers(): List<ConsumedSteer> = steerView.consumedSteers

fun TurnSession.degradedHandoffs(): List<DegradedSteerHandoff> = steerView.degradedHandoffs
