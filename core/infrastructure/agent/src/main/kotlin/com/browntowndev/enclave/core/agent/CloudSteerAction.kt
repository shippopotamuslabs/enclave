package com.browntowndev.enclave.core.agent

import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.AgentLoopHostCallbacks

internal suspend fun feedPendingCloudSteer(
    engine: FfiAgentEngine,
    session: FfiSession,
    host: AgentLoopHostCallbacks,
) {
    val pending = host.pendingCloudSteer() ?: return
    engine.submitSteer(session, pending.id, pending.verbatim)
}

internal suspend fun consumeFoldedCloudSteer(
    host: AgentLoopHostCallbacks,
    action: FfiAgentAction,
) {
    val call = action as? FfiAgentAction.CallModel ?: return
    val pending = host.pendingCloudSteer() ?: return
    val envelope = SteeringEnvelope.modelFacing(pending.verbatim)
    val copies =
        call.request.sessionMessages.count { message ->
            message.role == FfiAgentRole.USER && message.content == envelope
        }
    if (copies == 1) {
        host.onCloudSteerFolded(pending.id)
    }
}
