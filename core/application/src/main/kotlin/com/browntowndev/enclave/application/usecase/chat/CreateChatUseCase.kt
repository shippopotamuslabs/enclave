package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.util.Clock
import java.util.Date
import java.util.UUID
import javax.inject.Inject

/**
 * Persists an empty chat on demand (e.g. when starting a remote coding session
 * from a fresh unsaved chat before the first message is sent).
 */
open class CreateChatUseCase
    @Inject
    constructor(
        private val chatRepository: ChatPort,
        private val clock: Clock,
    ) {
        open suspend operator fun invoke(
            name: String = DEFAULT_CHAT_NAME,
            scheduleCloudSync: Boolean = true,
            createdAtMillis: Long? = null,
        ): ChatId {
            val now = Date(createdAtMillis ?: clock.currentTimeMillis())
            val newChat =
                Chat(
                    id = ChatId(UUID.randomUUID().toString()),
                    name = name.ifBlank { DEFAULT_CHAT_NAME },
                    created = now,
                    lastModified = now,
                    pinned = false,
                )
            return chatRepository.createChat(newChat, scheduleCloudSync)
        }

        companion object {
            const val DEFAULT_CHAT_NAME = "New Chat"
        }
    }
