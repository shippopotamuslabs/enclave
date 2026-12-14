package com.browntowndev.enclave.application.usecase.share

import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.share.SharedChat
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.domain.util.Clock
import java.util.Date
import java.util.UUID
import javax.inject.Inject

open class ImportSharedChatUseCase
    @Inject
    constructor(
        private val chatRepository: ChatPort,
        private val messageRepository: MessagePort,
        private val clock: Clock,
    ) {
        open suspend operator fun invoke(sharedChat: SharedChat): ChatId {
            // The payload sourceChatId is untrusted external input. Importing always
            // creates a new chat and never reads, merges into, or navigates to an
            // existing local chat based on that value.
            val now = clock.currentTimeMillis()
            val newChatId =
                chatRepository.createChat(
                    Chat(
                        id = ChatId(UUID.randomUUID().toString()),
                        name = "Imported Chat",
                        created = Date(now),
                        lastModified = Date(now),
                    ),
                )
            sharedChat.messages.forEach { msg ->
                messageRepository.saveMessage(
                    Message(
                        id = MessageId(UUID.randomUUID().toString()),
                        chatId = newChatId,
                        role = Role.fromApiValue(msg.role),
                        content = Content(text = msg.content),
                        createdAt = msg.timestamp,
                        messageState = MessageState.COMPLETE,
                    ),
                )
            }
            return newChatId
        }
    }
