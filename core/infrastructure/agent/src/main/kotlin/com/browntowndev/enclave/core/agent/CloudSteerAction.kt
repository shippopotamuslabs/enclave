package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit

internal suspend fun feedPendingCloudSteer(
    engine: FfiAgentEngine,
    session: FfiSession,
    host: AgentLoopHostCallbacks,
    previouslySubmitted: CloudSteerSubmit?,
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
        engine.clearSteer(session = session, steerId = previouslySubmitted.id)
    }
    if (pending != null) {
        engine.submitSteer(session = session, steerId = pending.id, verbatim = pending.verbatim)
    }
    return pending
}

internal suspend fun consumeFoldedCloudSteer(
    host: AgentLoopHostCallbacks,
    action: FfiAgentAction,
    pending: CloudSteerSubmit?,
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
    return false
}
