// ENC-1232/ENC-1355 (TooManyFunctions): Cohesive TurnSession steer extension surface; rollbackFoldedSteer is the fold-failure counterpart of consumePendingAtBoundary, and the queue operations are their by-id counterparts.; grouping rejected: splitting would scatter the session steer API.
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

    /** The pending steers degraded into plain user messages ready for the next turn, in FIFO order. */
    data class Degraded(
        val handoffs: List<DegradedSteerHandoff>,
    ) : SteerHandoffResult

    /** A fence landed during the degrade: the handoffs are dropped, the plain messages stay for manual send. */
    data class DroppedAfterFence(
        val handoffs: List<DegradedSteerHandoff>,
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
 * even when the degrade fails. Every pending steer drains FIFO (ENC-1355);
 * the drain stops at the first failure, and a failure returns
 * [SteerHandoffResult.Failed] with the cause intact and records it in the
 * steering outcome state for [steerHandoffFailures]; rows drained before
 * the failure stay degraded and handoff-ready through [degradedHandoffs],
 * the claimed row stays DEGRADED for a retry or the reconcile resume
 * sweep. Cancellation propagates unchanged.
 */
internal suspend fun TurnSession.handoffPendingSteerOnTurnEnd(): SteerHandoffResult {
    if (steerView.isFenced) return SteerHandoffResult.NoPending
    try {
        val handoffs = steerView.degradeIfPending()
        if (handoffs.isEmpty()) return SteerHandoffResult.NoPending
        // Fence recheck before commit (mirrors settleTerminalLocked): a fence
        // that landed during the degrade suspends drops every handoff of
        // this batch. The persisted plain messages stay for manual send.
        if (steerView.isFenced) {
            handoffs.forEach { handoff -> steerView.dropHandoff(handoff.id) }
            return SteerHandoffResult.DroppedAfterFence(handoffs)
        }
        return SteerHandoffResult.Degraded(handoffs)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        return steerView.recordDegradeFailure(error)
    }
}

/** Queues one steer behind every steer already pending (ENC-1355). Blank and inactive submits reject. */
suspend fun TurnSession.submitSteer(text: String): SteerSubmitResult =
    steerView.submitSteer(text, key.assistantMessageId, key.chatId)

/** Retracts [id] only while it is pending and this session is unfenced. Otherwise the phase is unchanged. */
suspend fun TurnSession.retractSteer(id: SteerId): SteerPhase? = steerView.retractSteer(id)

/** Retracts the first pending steer in FIFO order. Verbatim only when this call retracts it. Legacy head retract; the queue UI retracts by id. */
suspend fun TurnSession.retractPendingSteer(): String? = steerView.retractPendingSteer()

/** Retracts one queued steer by id. Verbatim only when this call retracts it. */
suspend fun TurnSession.retractQueuedSteer(id: SteerId): String? = steerView.retractQueuedSteer(id)

/** Holds one queued steer from delivery (ENC-1355 edit flow). False when the id is not queued. */
suspend fun TurnSession.holdSteer(id: SteerId): Boolean = steerView.holdSteer(id)

/** Releases one held steer back to delivery. True only when it was held. */
suspend fun TurnSession.releaseSteer(id: SteerId): Boolean = steerView.releaseSteer(id)

/** Rewrites one pending steer's verbatim (ENC-1355). Held steers stay editable; consumed rows refuse. */
suspend fun TurnSession.updateSteerVerbatim(
    id: SteerId,
    text: String,
): Boolean = steerView.updateSteerVerbatim(id, text)

/** First pending steer delivery may take: the oldest queued steer that is not held. */
suspend fun TurnSession.pendingSteer(): SteerRow? = steerView.pendingSteer()

/** Every pending steer in FIFO order, held rows included. */
suspend fun TurnSession.pendingSteers(): List<SteerRow> = steerView.pendingSteers()

/**
 * First non-held pending verbatim. Null when nothing is deliverable.
 * Legacy single-steer observation; the queue UI uses [observeQueue].
 */
fun TurnSession.observePendingSteer(): StateFlow<String?> = steerView.pendingText

/** Pending queue in FIFO order with held flags (ENC-1355). */
fun TurnSession.observeQueue(): StateFlow<List<QueuedSteer>> = steerView.pendingQueue

/** Consumes the first non-held pending steer once. The assistant prefix is not edited. */
suspend fun TurnSession.consumePendingAtBoundary(expectedId: SteerId? = null): ConsumedSteer? =
    steerView.consumeSteer(expectedId, key.assistantMessageId)

/**
 * Rolls a fold-consumed steer back to pending (ENC-1232): its provider call was
 * cancelled or failed before success, so nothing was delivered. The restored
 * steer re-enters at the queue head (ENC-1355). True only when this call
 * performs the rollback; a retry re-consumes or settle degrades plain.
 */
suspend fun TurnSession.rollbackFoldedSteer(id: SteerId): Boolean =
    steerView.rollbackConsumedSteer(id, key.assistantMessageId)

fun TurnSession.consumedSteers(): List<ConsumedSteer> = steerView.consumedSteers

fun TurnSession.degradedHandoffs(): List<DegradedSteerHandoff> = steerView.degradedHandoffs
