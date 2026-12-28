package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks
import com.browntowndev.enclave.domain.model.inference.CloudSteerSubmit

internal suspend fun feedPendingCloudSteer(
    engine: FfiAgentEngine,
    session: FfiSession,
    host: AgentLoopHostCallbacks,
): CloudSteerSubmit? {
    val pending = host.pendingCloudSteer() ?: return null
    engine.submitSteer(session = session, steerId = pending.id, verbatim = pending.verbatim)
    return pending
}

internal suspend fun consumeFoldedCloudSteer(
    host: AgentLoopHostCallbacks,
    action: FfiAgentAction,
    pending: CloudSteerSubmit?,
) {
    val submitted = pending ?: return
    val call = action as? FfiAgentAction.CallModel ?: return
    val envelope = SteeringEnvelope.modelFacing(submitted.verbatim)
    val copies =
        call.request.sessionMessages.count { message ->
            message.role == FfiAgentRole.USER &&
                message.id == submitted.id &&
                message.content == envelope
        }
    if (copies == 1) {
        host.onCloudSteerFolded(submitted.id)
    }
}
