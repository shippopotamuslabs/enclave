package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import javax.inject.Inject

open class RollbackPromptSubmissionUseCase
    @Inject
    constructor(
        private val messageRepository: MessagePort,
        private val chatRepository: ChatPort,
        private val transactionProvider: TransactionProviderPort,
    ) {
        open suspend operator fun invoke(
            chatId: ChatId,
            userMessageId: MessageId,
            assistantMessageId: MessageId,
            wasNewChat: Boolean,
        ) {
            if (wasNewChat) {
                transactionProvider.runInTransaction {
                    messageRepository.softDeleteMessage(userMessageId)
                    messageRepository.softDeleteMessage(assistantMessageId)
                }
                chatRepository.deleteChat(chatId)
            } else {
                transactionProvider.runInTransaction {
                    messageRepository.softDeleteMessage(userMessageId)
                    messageRepository.softDeleteMessage(assistantMessageId)
                }
            }
        }
    }
