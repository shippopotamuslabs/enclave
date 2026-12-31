package com.browntowndev.enclave.application.usecase.share

import com.browntowndev.enclave.application.usecase.chat.ChatUseCases
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.share.ShareOption
import com.browntowndev.enclave.domain.model.share.SharedChat
import com.browntowndev.enclave.application.port.repository.SharePort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.net.URI
import javax.inject.Inject

open class ShareChatUseCase
    @Inject
    constructor(
        private val shareRepository: SharePort,
        private val chatUseCases: ChatUseCases,
    ) {
        open suspend operator fun invoke(option: ShareOption): Result<SharedChat> =
            try {
                Result.success(shareChat(option))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(ShareFailureException(ShareFailureClassifier.kindFor(e), e))
            }

        open suspend fun getSharedChat(shareReference: String): Result<SharedChat?> =
            try {
                Result.success(shareRepository.getSharedChat(ShareReference.parse(shareReference)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(ShareFailureException(ShareFailureClassifier.kindFor(e), e))
            }

        private suspend fun shareChat(option: ShareOption): SharedChat {
            val chatId =
                when (option) {
                    is ShareOption.SingleTurn -> option.chatId
                    is ShareOption.FullConversation -> option.chatId
                }

            val allMessages = chatUseCases.getChat(chatId).first { it.isNotEmpty() }
            val messagesToShare =
                when (option) {
                    is ShareOption.SingleTurn -> {
                        val assistantIdx = allMessages.indexOfFirst { it.id == option.assistantMessageId }
                        require(assistantIdx >= 0) { "Assistant message not found" }
                        if (assistantIdx > 0 && allMessages[assistantIdx - 1].role == Role.USER) {
                            listOf(allMessages[assistantIdx - 1], allMessages[assistantIdx])
                        } else {
                            listOf(allMessages[assistantIdx])
                        }
                    }
                    is ShareOption.FullConversation -> allMessages
                }

            return shareRepository.shareChat(messagesToShare, chatId)
        }

        private object ShareReference {
            /** Share id only (ENC-1379): a `#key=...` fragment on a legacy link carries no key now and is ignored. */
            fun parse(reference: String): String {
                val trimmed = reference.trim()
                val uri = runCatching { URI(trimmed) }.getOrNull()
                return when {
                    uri?.path?.isNotBlank() == true -> uri.path.trimEnd('/').substringAfterLast("/")
                    else -> trimmed.substringBefore("?").substringBefore("#")
                }
            }
        }
    }
