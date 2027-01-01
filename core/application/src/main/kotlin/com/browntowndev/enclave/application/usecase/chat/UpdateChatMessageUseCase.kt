package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import javax.inject.Inject

/** Thin boundary over chat message updates (ENC-651). */
open class UpdateChatMessageUseCase
    @Inject
    constructor(
        private val chatPort: ChatPort,
    ) {
        open suspend fun updateMessageContent(
            messageId: MessageId,
            content: String,
        ) = chatPort.updateMessageContent(messageId, content)

        open suspend fun updateMessageState(
            messageId: MessageId,
            messageState: MessageState,
            failureKind: String?,
            failureCorrelationId: String?,
        ) = chatPort.updateMessageState(messageId, messageState, failureKind, failureCorrelationId)
    }
