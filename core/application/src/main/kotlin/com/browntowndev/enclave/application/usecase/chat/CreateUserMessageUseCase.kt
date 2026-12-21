package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.UserPromptResult
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SharedTextPatterns
import javax.inject.Inject

/**
 * Use case for processing a user prompt by creating a message.
 *
 * This use case demonstrates the transactional pattern: it wraps the repository
 * calls inside a transaction to ensure atomicity. If the message has no
 * associated chat (id == -1), it creates a new chat first and updates the
 * message's chatId before saving.
 *
 * Why wrap a single call in a transaction:
 * - Provides a consistent API for business operations
 * - Makes it easy to add more operations later without changing the pattern
 * - Transaction boundaries are a business logic concern, not a data layer concern
 *
 * @param transactionProvider Provides transaction semantics
 * @param messageRepository Handles message persistence
 * @param chatRepository Handles chat persistence
 */
open class CreateUserMessageUseCase
    @Inject
    constructor(
        private val transactionProvider: TransactionProviderPort,
        private val messageRepository: MessagePort,
        private val createChatUseCase: CreateChatUseCase,
        private val clock: Clock,
    ) {
        /**
         * Processes a prompt by saving the user message to the database.
         * If the message has no associated chat (chatId == null), creates a new chat first.
         * The save operation is wrapped in a transaction to ensure atomicity.
         *
         * @param message The message to save
         * @return [UserPromptResult] containing the user message ID and chat ID
         */
        open suspend operator fun invoke(
            message: Message,
            scheduleCloudSync: Boolean = true,
        ): UserPromptResult =
            transactionProvider.runInTransaction {
                // If message.chatId is null, create a new chat and update message.chatId
                if (message.chatId == null) {
                    val nowMillis = clock.currentTimeMillis()
                    val chatName = generateChatName(message.content.text)
                    val newChatId =
                        createChatUseCase(
                            name = chatName,
                            scheduleCloudSync = scheduleCloudSync,
                            createdAtMillis = nowMillis,
                        )
                    val updatedMessage = message.copy(chatId = newChatId, createdAt = nowMillis)
                    val userMessageId = messageRepository.saveMessage(updatedMessage)
                    UserPromptResult(
                        userMessageId = userMessageId,
                        chatId = newChatId,
                        userMessageCreatedAtMillis = nowMillis,
                    )
                } else {
                    val chatId = checkNotNull(message.chatId)
                    val now = clock.currentTimeMillis()
                    val updatedMessage = message.copy(createdAt = now)
                    val userMessageId = messageRepository.saveMessage(updatedMessage)
                    UserPromptResult(
                        userMessageId = userMessageId,
                        chatId = chatId,
                        userMessageCreatedAtMillis = now,
                    )
                }
            }

        /**
         * Generates a chat name from the message content.
         *
         * | Input | Output |
         * |-------|--------|
         * | Empty content | "New Chat" (default) |
         * | Single word | That word only |
         * | 2-5 words | First N words (N = actual count) |
         * | More than 5 words | First 5 words |
         * | No words (split fails) AND length > 30 | First 30 chars + "..." |
         * | Special characters | Included as-is |
         * | Numbers only | Allowed as chat name |
         *
         * @param content The message content
         * @return The generated chat name
         */
        @Suppress("ReturnCount")
        private fun generateChatName(content: String): String {
            // Empty content returns default name
            if (content.isBlank()) {
                return CreateChatUseCase.DEFAULT_CHAT_NAME
            }

            val words = content.split(SharedTextPatterns.WHITESPACE_REGEX)

            // If we have words, take up to 5
            if (words.isNotEmpty()) {
                val firstFiveWords = words.take(5)
                val result = firstFiveWords.joinToString(" ")

                // If we have more than 5 words, truncate to first 5
                if (words.size > 5) {
                    return result
                }

                // If we got some words but content has no spaces and is > 30 chars
                // (meaning words.size == 1 and content.length > 30), truncate
                if (words.size == 1 && content.length > 30) {
                    return content.take(30) + "..."
                }

                return result
            }

            // Fallback: no words but content exists - truncate if too long
            if (content.length > 30) {
                return content.take(30) + "..."
            }

            return content
        }
    }
