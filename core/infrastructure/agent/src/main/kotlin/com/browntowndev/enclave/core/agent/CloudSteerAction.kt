package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.emitCloudSteerDiscardSafely
import com.browntowndev.enclave.application.telemetry.emitCloudSteerSuccessSafely
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

private const val TAG = "RustAgentEngineAdapter"

/**
 * Per-loop cloud steer tracking state extracted from [RustAgentActionLoop] so
 * steer feeding, fold consumption, and discard deduplication stay cohesive
 * (ENC-1282).
 */
internal class CloudSteerLoopState(
    private val telemetry: Telemetry,
) {
    private var submittedSteer: CloudSteerSubmit? = null
    private val emittedDiscards: MutableSet<Pair<String, OperationErrorType>> = mutableSetOf()

    var foldedSteer: CloudSteerSubmit? = null

    suspend fun feed(
        engine: FfiAgentEngine,
        session: FfiSession,
        host: AgentLoopHostCallbacks,
    ): CloudSteerSubmit? {
        val feedResult =
            feedPendingCloudSteer(
                engine = engine,
                session = session,
                host = host,
                previouslySubmitted = submittedSteer,
                telemetry = telemetry,
                emittedDiscards = emittedDiscards,
            )
        submittedSteer = feedResult.submittedForClear
        return feedResult.acceptedForFold
    }

    suspend fun consumeFolded(
        host: AgentLoopHostCallbacks,
        action: FfiAgentAction,
        acceptedForFold: CloudSteerSubmit?,
    ): Boolean {
        val consumed =
            consumeFoldedCloudSteer(
                host = host,
                action = action,
                pending = acceptedForFold,
                telemetry = telemetry,
                emittedDiscards = emittedDiscards,
            )
        if (consumed) {
            submittedSteer = null
            foldedSteer = acceptedForFold
        }
        return consumed
    }
}

/**
 * Result of [feedPendingCloudSteer]: separates what remains queued engine-side
 * for future retract clearing ([submittedForClear]) from what may be checked
 * for folding on the current iteration ([acceptedForFold]) so rejected submits
 * never cascade into spurious fold-copy or clear-miss outcomes (ENC-1282).
 */
internal data class CloudSteerFeedResult(
    val submittedForClear: CloudSteerSubmit?,
    val acceptedForFold: CloudSteerSubmit?,
)

// ENC-1282 (LongParameterList, 6 params): cohesive action-loop collaborators for cloud steer feeding.
@Suppress("LongParameterList")
internal suspend fun feedPendingCloudSteer(
    engine: FfiAgentEngine,
    session: FfiSession,
    host: AgentLoopHostCallbacks,
    previouslySubmitted: CloudSteerSubmit?,
    telemetry: Telemetry,
    emittedDiscards: MutableSet<Pair<String, OperationErrorType>>,
): CloudSteerFeedResult {
    val pending = host.pendingCloudSteer()
    // ENC-1226: the engine folds a fed steer only when a CallModel is built.
    // When the next action was ExecuteTools the steer stays queued engine-side
    // while the user can still retract it host-side. Once the host no longer
    // reports that id, clear the engine slot before the nextAction build or
    // the retracted text folds into the following model request. Only a steer
    // this feed previously submitted is tracked, so hosts that never feed a
    // cloud steer (llama/local) never reach the clear.
    var trackedForClear = previouslySubmitted
    if (previouslySubmitted != null && pending?.id != previouslySubmitted.id) {
        val cleared = engine.clearSteer(session = session, steerId = previouslySubmitted.id)
        if (cleared) {
            emitCloudSteerSuccess(telemetry = telemetry)
        } else {
            // ENC-1259 / ENC-1282: the engine no longer queued that id (already folded,
            // consumed, or cleared), so the retract raced the engine slot.
            DebugLog.w(
                TAG,
                "cloud_steer_clear_missed steerId=${previouslySubmitted.id}",
            )
            emitCloudSteerDiscardOnce(
                telemetry = telemetry,
                errorType = OperationErrorType.CLOUD_STEER_CLEAR_MISSED,
                steerId = previouslySubmitted.id,
                emittedDiscards = emittedDiscards,
            )
        }
        trackedForClear = null
    }
    if (pending == null) {
        return CloudSteerFeedResult(submittedForClear = trackedForClear, acceptedForFold = null)
    }
    val result = engine.submitSteer(session = session, steerId = pending.id, verbatim = pending.verbatim)
    val rejectionErrorType = result.toRejectionErrorTypeOrNull()
    if (rejectionErrorType != null) {
        // ENC-1259 / ENC-1282: surface the engine rejection once per (steerId, reason).
        // Only the steer id and result enum are safe here; steer text never enters logs/telemetry.
        DebugLog.w(
            TAG,
            "cloud_steer_submit_rejected steerId=${pending.id} result=$result",
        )
        emitCloudSteerDiscardOnce(
            telemetry = telemetry,
            errorType = rejectionErrorType,
            steerId = pending.id,
            emittedDiscards = emittedDiscards,
        )
        val nextClearTarget =
            if (result == FfiSteerSubmit.REJECTED_ALREADY_PENDING) {
                trackedForClear
            } else {
                null
            }
        return CloudSteerFeedResult(submittedForClear = nextClearTarget, acceptedForFold = null)
    }
    return CloudSteerFeedResult(submittedForClear = pending, acceptedForFold = pending)
}

internal suspend fun consumeFoldedCloudSteer(
    host: AgentLoopHostCallbacks,
    action: FfiAgentAction,
    pending: CloudSteerSubmit?,
    telemetry: Telemetry,
    emittedDiscards: MutableSet<Pair<String, OperationErrorType>>,
): Boolean {
    val submitted = pending ?: return false
    val call = action as? FfiAgentAction.CallModel ?: return false
    val envelope = SteeringEnvelope.modelFacing(submitted.verbatim)
    val copies =
        call.request.sessionMessages.count { message ->
            message.role == FfiAgentRole.USER &&
                message.id == submitted.id &&
                message.content == envelope
        }
    if (copies == 0) {
        // ENC-1259 / ENC-1282: copies=0 means the built request never folded the steer (or
        // its content/id mismatched), so the steer stays pending. Only the count
        // is logged, never message content.
        DebugLog.w(
            TAG,
            "cloud_steer_fold_copy_count_mismatch steerId=${submitted.id} copies=$copies expected=1",
        )
        emitCloudSteerDiscardOnce(
            telemetry = telemetry,
            errorType = OperationErrorType.CLOUD_STEER_FOLD_COPY_COUNT_MISMATCH,
            steerId = submitted.id,
            emittedDiscards = emittedDiscards,
        )
        return false
    }
    if (copies > 1) {
        // ENC-1355: the engine folded the steer more than once (the double-fold
        // itself is engine-side, FFI, out of scope here). Keep the mismatch
        // diagnostic honest, but consume host-side once below: leaving the
        // steer pending would degrade a plain copy at settle and replay the
        // same text in a follow-up turn. Only the count is logged, never
        // message content.
        DebugLog.w(
            TAG,
            "cloud_steer_fold_copy_count_mismatch steerId=${submitted.id} copies=$copies expected=1",
        )
        emitCloudSteerDiscardOnce(
            telemetry = telemetry,
            errorType = OperationErrorType.CLOUD_STEER_FOLD_COPY_COUNT_MISMATCH,
            steerId = submitted.id,
            emittedDiscards = emittedDiscards,
        )
    }
    host.onCloudSteerFolded(submitted.id)
    emitCloudSteerSuccess(telemetry = telemetry)
    return true
}

private fun FfiSteerSubmit.toRejectionErrorTypeOrNull(): OperationErrorType? =
    when (this) {
        FfiSteerSubmit.ACCEPTED -> null
        FfiSteerSubmit.REJECTED_BLANK -> OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_BLANK
        FfiSteerSubmit.REJECTED_NOT_ACCEPTING -> OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_NOT_ACCEPTING
        FfiSteerSubmit.REJECTED_ALREADY_PENDING -> OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_ALREADY_PENDING
        FfiSteerSubmit.REJECTED_ALREADY_CONSUMED -> OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_ALREADY_CONSUMED
    }

private suspend fun emitCloudSteerDiscardOnce(
    telemetry: Telemetry,
    errorType: OperationErrorType,
    steerId: String,
    emittedDiscards: MutableSet<Pair<String, OperationErrorType>>,
) {
    if (!emittedDiscards.add(steerId to errorType)) return
    telemetry.emitCloudSteerDiscardSafely(
        errorType = errorType,
        timestampMs = System.currentTimeMillis(),
        onFailure = { emitFailure ->
            DebugLog.w(
                TAG,
                "Failed to emit cloud steer outcome (${errorType.code}): ${emitFailure::class.simpleName}",
            )
        },
    )
}

private suspend fun emitCloudSteerSuccess(telemetry: Telemetry) {
    telemetry.emitCloudSteerSuccessSafely(
        timestampMs = System.currentTimeMillis(),
        onFailure = { emitFailure ->
            DebugLog.w(
                TAG,
                "Failed to emit cloud steer success outcome: ${emitFailure::class.simpleName}",
            )
        },
    )
}
