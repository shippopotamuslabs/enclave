package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey

internal fun shouldAttachStartedArtifact(
    toolNameAtFinish: String,
    capturedKey: ActiveChatTurnKey?,
    capturedStart: PendingStartArtifact?,
    artifactId: String?,
): Boolean =
    toolNameAtFinish == ToolDefinition.START_ARTIFACT.name &&
        capturedKey != null &&
        capturedStart != null &&
        artifactId != null
