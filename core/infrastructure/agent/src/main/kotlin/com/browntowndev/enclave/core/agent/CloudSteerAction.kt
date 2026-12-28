package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit

private const val TAG = "RustAgentEngineAdapter"

internal suspend fun feedPendingCloudSteer(
    engine: FfiAgentEngine,
    session: FfiSession,
    host: AgentLoopHostCallbacks,
    previouslySubmitted: CloudSteerSubmit?,
    loggingPort: LoggingPort,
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
            // ENC-1259: the engine no longer queued that id (already folded,
            // consumed, or cleared), so the retract raced the engine slot.
            loggingPort.warning(
                TAG,
                "cloud_steer_clear_missed steerId=${previouslySubmitted.id}",
            )
        }
    }
    if (pending != null) {
        val result = engine.submitSteer(session = session, steerId = pending.id, verbatim = pending.verbatim)
        if (result != FfiSteerSubmit.ACCEPTED) {
            // ENC-1259: surface the engine rejection. Only the steer id and
            // result enum are safe here; the steer text never enters the log.
            loggingPort.warning(
                TAG,
                "cloud_steer_submit_rejected steerId=${pending.id} result=$result",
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
    // ENC-1259: copies=0 means the built request never folded the steer (or
    // its content/id mismatched); copies>1 means it folded more than once.
    // Either way the steer stays pending. Only the count is logged, never
    // message content.
    loggingPort.warning(
        TAG,
        "cloud_steer_fold_copy_count_mismatch steerId=${submitted.id} copies=$copies expected=1",
    )
    return false
}
