package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.emitFailureOutcomeSafely
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

private const val TAG = "RustAgentEngineAdapter"
internal const val CLOUD_STEER_FEED_OPERATION = "cloud.steer.feed"

// ENC-1282 (LongParameterList, 6 params): cohesive action-loop collaborators for cloud steer feeding.
@Suppress("LongParameterList")
internal suspend fun feedPendingCloudSteer(
    engine: FfiAgentEngine,
    session: FfiSession,
    host: AgentLoopHostCallbacks,
    previouslySubmitted: CloudSteerSubmit?,
    loggingPort: LoggingPort,
    telemetry: Telemetry,
): CloudSteerSubmit? {
    val pending = host.pendingCloudSteer()
    // ENC-1226: the engine folds a fed steer only when a CallModel is built.
    // When the next action was ExecuteTools the steer stays queued engine-side
    // while the user can still retract it host-side. Once the host no longer
    // reports that id, clear the engine slot before the nextAction build or
    // the retracted text folds into the following model request. Only a steer
    // this feed previously submitted is tracked, so hosts that never feed a
    // cloud steer (llama/local) never reach the clear.
    if (previouslySubmitted != null && pending?.id != previouslySubmitted.id) {
        val cleared = engine.clearSteer(session = session, steerId = previouslySubmitted.id)
        if (!cleared) {
            // ENC-1259 / ENC-1282: the engine no longer queued that id (already folded,
            // consumed, or cleared), so the retract raced the engine slot.
            loggingPort.warning(
                TAG,
                "cloud_steer_clear_missed steerId=${previouslySubmitted.id}",
            )
            emitCloudSteerDiscard(
                telemetry = telemetry,
                errorType = OperationErrorType.CLOUD_STEER_CLEAR_MISSED,
                steerId = previouslySubmitted.id,
                loggingPort = loggingPort,
            )
        }
    }
    if (pending != null) {
        val result = engine.submitSteer(session = session, steerId = pending.id, verbatim = pending.verbatim)
        val rejectionErrorType = result.toRejectionErrorTypeOrNull()
        if (rejectionErrorType != null) {
            // ENC-1259 / ENC-1282: surface the engine rejection. Only the steer id and
            // result enum are safe here; the steer text never enters the log or telemetry.
            loggingPort.warning(
                TAG,
                "cloud_steer_submit_rejected steerId=${pending.id} result=$result",
            )
            emitCloudSteerDiscard(
                telemetry = telemetry,
                errorType = rejectionErrorType,
                steerId = pending.id,
                loggingPort = loggingPort,
            )
        }
    }
    return pending
}

internal suspend fun consumeFoldedCloudSteer(
    host: AgentLoopHostCallbacks,
    action: FfiAgentAction,
    pending: CloudSteerSubmit?,
    loggingPort: LoggingPort,
    telemetry: Telemetry,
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
    if (copies == 1) {
        host.onCloudSteerFolded(submitted.id)
        return true
    }
    // ENC-1259 / ENC-1282: copies=0 means the built request never folded the steer (or
    // its content/id mismatched); copies>1 means it folded more than once.
    // Either way the steer stays pending. Only the count is logged, never
    // message content.
    loggingPort.warning(
        TAG,
        "cloud_steer_fold_copy_count_mismatch steerId=${submitted.id} copies=$copies expected=1",
    )
    emitCloudSteerDiscard(
        telemetry = telemetry,
        errorType = OperationErrorType.CLOUD_STEER_FOLD_COPY_COUNT_MISMATCH,
        steerId = submitted.id,
        loggingPort = loggingPort,
    )
    return false
}

private fun FfiSteerSubmit.toRejectionErrorTypeOrNull(): OperationErrorType? =
    when (this) {
        FfiSteerSubmit.ACCEPTED -> null
        FfiSteerSubmit.REJECTED_BLANK -> OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_BLANK
        FfiSteerSubmit.REJECTED_NOT_ACCEPTING -> OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_NOT_ACCEPTING
        FfiSteerSubmit.REJECTED_ALREADY_PENDING -> OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_ALREADY_PENDING
        FfiSteerSubmit.REJECTED_ALREADY_CONSUMED -> OperationErrorType.CLOUD_STEER_SUBMIT_REJECTED_ALREADY_CONSUMED
    }

private suspend fun emitCloudSteerDiscard(
    telemetry: Telemetry,
    errorType: OperationErrorType,
    steerId: String,
    loggingPort: LoggingPort,
) {
    telemetry.emitFailureOutcomeSafely(
        operationName = CLOUD_STEER_FEED_OPERATION,
        errorType = errorType,
        isTerminal = false,
        timestampMs = System.currentTimeMillis(),
        correlationId = steerId.takeIf { it.isNotBlank() }?.let(::CorrelationId),
        onFailure = { emitFailure ->
            loggingPort.warning(
                TAG,
                "Failed to emit cloud steer outcome (${errorType.code}): ${emitFailure::class.simpleName}",
            )
        },
    )
}
