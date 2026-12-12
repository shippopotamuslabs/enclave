package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.MessageId
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/**
 * Thin driving-adapter boundary over [ActiveChatTurnSnapshotPort] (ENC-651):
 * feature delegates depend on this use case rather than the outbound port.
 */
open class ActiveChatTurnSnapshotUseCase
    @Inject
    constructor(
        private val activeChatTurnSnapshotPort: ActiveChatTurnSnapshotPort,
    ) {
        open fun observe(key: ActiveChatTurnKey): Flow<AccumulatedMessages?> = activeChatTurnSnapshotPort.observe(key)

        open suspend fun clear(key: ActiveChatTurnKey) = activeChatTurnSnapshotPort.clear(key)

        open suspend fun attachArtifact(
            key: ActiveChatTurnKey,
            assistantMessageId: MessageId,
            artifact: ArtifactGenerationRequest,
        ) = activeChatTurnSnapshotPort.attachArtifact(key, assistantMessageId, artifact)
    }
