package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.coroutineContext

open class PersistVoiceTurnUseCase
    @Inject
    constructor(
        private val createUserMessageUseCase: CreateUserMessageUseCase,
        private val messageRepository: MessagePort,
        private val chatRepository: ChatPort,
        private val generateChatTitleUseCase: GenerateChatTitleUseCase,
        private val clock: Clock,
    ) {
        open suspend operator fun invoke(
            chatId: ChatId?,
            userText: String,
            assistantText: String,
            webSearchSources: List<WebSearchSource> = emptyList(),
            assistantMessageId: MessageId? = null,
        ): ChatId? {
            val wasNewChat = chatId == null
            val hasUserText = userText.isNotBlank()
            val hasAssistantText = assistantText.isNotBlank()
            if (!hasUserText && !hasAssistantText) {
                return chatId
            }

            if (hasUserText) {
                return persistUserVoiceTurn(
                    chatId = chatId,
                    userText = userText,
                    wasNewChat = wasNewChat,
                    assistant =
                        AssistantVoiceInputs(
                            assistantText = assistantText,
                            hasAssistantText = hasAssistantText,
                            webSearchSources = webSearchSources,
                            assistantMessageId = assistantMessageId,
                        ),
                )
            }

            if (chatId == null) {
                return persistAssistantOnlyNewChat(
                    assistantText = assistantText,
                    webSearchSources = webSearchSources,
                    assistantMessageId = assistantMessageId,
                )
            }

            saveAssistantMessage(
                chatId = chatId,
                assistantText = assistantText,
                createdAtMillis = clock.currentTimeMillis(),
                webSearchSources = webSearchSources,
                assistantMessageId = assistantMessageId,
            )
            return chatId
        }

        /** Assistant-reply inputs for a voice turn that has user text (ENC-1432 grouping). */
        private data class AssistantVoiceInputs(
            val assistantText: String,
            val hasAssistantText: Boolean,
            val webSearchSources: List<WebSearchSource>,
            val assistantMessageId: MessageId?,
        )

        private suspend fun persistUserVoiceTurn(
            chatId: ChatId?,
            userText: String,
            wasNewChat: Boolean,
            assistant: AssistantVoiceInputs,
        ): ChatId {
            val userPromptResult =
                createUserMessageUseCase(
                    Message(
                        id = MessageId(UUID.randomUUID().toString()),
                        role = Role.USER,
                        chatId = chatId,
                        messageState = MessageState.COMPLETE,
                        content = Content(text = userText),
                    ),
                )
            val resolvedChatId = userPromptResult.chatId
            if (wasNewChat && userText.isNotBlank()) {
                val prompt = userText
                CoroutineScope(coroutineContext).launch {
                    generateChatTitleUseCase(resolvedChatId, prompt)
                }
            }
            if (assistant.hasAssistantText) {
                saveAssistantMessage(
                    chatId = resolvedChatId,
                    assistantText = assistant.assistantText,
                    createdAtMillis = userPromptResult.userMessageCreatedAtMillis + ASSISTANT_CREATED_AT_OFFSET_MS,
                    webSearchSources = assistant.webSearchSources,
                    assistantMessageId = assistant.assistantMessageId,
                )
            }
            return resolvedChatId
        }

        private suspend fun persistAssistantOnlyNewChat(
            assistantText: String,
            webSearchSources: List<WebSearchSource>,
            assistantMessageId: MessageId?,
        ): ChatId {
            val userPromptResult =
                createUserMessageUseCase(
                    Message(
                        id = MessageId(UUID.randomUUID().toString()),
                        role = Role.USER,
                        chatId = null,
                        messageState = MessageState.COMPLETE,
                        content = Content(text = assistantText),
                    ),
                )
            saveAssistantMessage(
                chatId = userPromptResult.chatId,
                assistantText = assistantText,
                createdAtMillis = userPromptResult.userMessageCreatedAtMillis + ASSISTANT_CREATED_AT_OFFSET_MS,
                webSearchSources = webSearchSources,
                assistantMessageId = assistantMessageId,
            )
            return userPromptResult.chatId
        }

        private suspend fun saveAssistantMessage(
            chatId: ChatId,
            assistantText: String,
            createdAtMillis: Long,
            webSearchSources: List<WebSearchSource>,
            assistantMessageId: MessageId?,
        ) {
            val resolvedAssistantMessageId =
                assistantMessageId ?: MessageId(UUID.randomUUID().toString())
            val scopedSources =
                webSearchSources.map { source ->
                    source.copy(messageId = resolvedAssistantMessageId)
                }
            messageRepository.saveMessage(
                Message(
                    id = resolvedAssistantMessageId,
                    role = Role.ASSISTANT,
                    chatId = chatId,
                    messageState = MessageState.COMPLETE,
                    modelType = ModelType.LIVE_VOICE,
                    content = Content(text = assistantText),
                    createdAt = createdAtMillis,
                    webSearchSources = scopedSources,
                ),
            )
            if (scopedSources.isNotEmpty()) {
                chatRepository.persistWebSearchSources(
                    messageId = resolvedAssistantMessageId,
                    sources = scopedSources,
                )
            }
        }

        private companion object {
            /** Keeps assistant replies immediately after their user turn in transcript order. */
            const val ASSISTANT_CREATED_AT_OFFSET_MS = 1L
        }
    }
