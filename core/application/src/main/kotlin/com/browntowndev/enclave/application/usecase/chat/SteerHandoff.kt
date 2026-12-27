package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.SteerHandoffPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.util.Clock
import javax.inject.Inject

/** Drops a degraded steer. Tests that do not pass a writer use this. */
object NoopSteerHandoffWriter : SteerHandoffPort {
    override suspend fun savePlainUserMessage(
        chatId: ChatId,
        steerId: SteerId,
        verbatim: String,
    ) = Unit

    override suspend fun plainMessageExists(steerId: SteerId): Boolean = false
}

/** Plain user message keyed by the steer id, so a retry cannot insert a second row. */
class MessagePortSteerHandoffWriter
    @Inject
    constructor(
        private val messagePort: MessagePort,
        private val clock: Clock,
    ) : SteerHandoffPort {
        override suspend fun savePlainUserMessage(
            chatId: ChatId,
            steerId: SteerId,
            verbatim: String,
        ) {
            val id = steerId.toMessageId()
            if (plainMessageExists(steerId)) return
            // After the assistant's terminal createdAt stamp. +1 breaks a same-ms tie.
            val now = clock.currentTimeMillis() + 1
            messagePort.saveMessage(
                Message(
                    id = id,
                    chatId = chatId,
                    content = Content(text = verbatim),
                    role = Role.USER,
                    messageState = MessageState.COMPLETE,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        }

        override suspend fun plainMessageExists(steerId: SteerId): Boolean =
            messagePort.getMessageById(steerId.toMessageId()) != null
    }
