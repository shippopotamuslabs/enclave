package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.AssistantPlaceholderResult
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatResponseMode
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.SubmitPromptRequest
import com.browntowndev.enclave.domain.model.chat.UserPromptResult
import kotlinx.coroutines.flow.Flow

interface ChatUseCases {
    /**
     * Persists an empty chat on demand.
     */
    val createChatUseCase: CreateChatUseCase

    /**
     * Persists the assistant placeholder after the user message is saved.
     */
    val createAssistantPlaceholderUseCase: CreateAssistantPlaceholderUseCase

    /**
     * Persists user + assistant placeholder, launches title generation for new chats, and triggers cloud sync.
     */
    val submitPromptUseCase: SubmitPromptUseCase

    /**
     * Merges database messages with an optimistic user row for UI projection.
     */
    val mergeDbMessagesWithOptimisticUseCase: MergeDbMessagesWithOptimisticUseCase

    /**
     * Generates a chat response for the given prompt.
     */
    val generateChatResponseUseCase: GenerateChatResponseUseCase

    /**
     * Observes chat-capable local and API presets for the Other-model picker.
     */
    val getChatCapablePresetsUseCase: GetChatCapablePresetsUseCase

    /**
     * Generates and applies an on-device chat title (upgrades the truncated default).
     */
    val generateChatTitleUseCase: GenerateChatTitleUseCase

    /**
     * Gets the chat messages for the given chat ID.
     */
    val getChatUseCase: GetChatUseCase

    /**
     * Listens to local microphone audio and transcribes it on-device.
     */
    val listenToSpeechUseCase: ListenToSpeechUseCase

    /**
     * Merges database messages with in-flight messages.
     */
    val mergeMessagesUseCase: MergeMessagesUseCase

    /**
     * Processes a file attachment.
     */
    val processFileAttachmentUseCase: ProcessFileAttachmentUseCase

    /**
     * Persists user + assistant placeholder, then triggers cloud sync.
     */
    suspend fun submitPrompt(request: SubmitPromptRequest): UserPromptResult = submitPromptUseCase(request)

    /**
     * Persists an empty assistant placeholder row after the user message.
     */
    suspend fun createAssistantPlaceholder(
        chatId: ChatId,
        userMessageCreatedAtMillis: Long,
        assistantMessageId: MessageId,
    ): AssistantPlaceholderResult =
        createAssistantPlaceholderUseCase(
            chatId = chatId,
            userMessageCreatedAtMillis = userMessageCreatedAtMillis,
            assistantMessageId = assistantMessageId,
        )

    /**
     * Generates a chat response for the given prompt using streaming.
     * @param prompt The user's input text
     * @param userMessageId The ID of the user message being sent
     * @param assistantMessageId The ID of the assistant message to populate
     * @param chatId The chat ID for loading conversation history
     * @param responseMode The execution mode (Fast, Thinking, Council, or Other with override)
     * @return Flow of AccumulatedMessages for UI updates
     */
    // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    suspend fun generateChatResponse(
        prompt: String,
        userMessageId: MessageId,
        assistantMessageId: MessageId,
        chatId: ChatId,
        responseMode: ChatResponseMode,
        backgroundInferenceEnabled: Boolean,
    ) = generateChatResponseUseCase(prompt, userMessageId, assistantMessageId, chatId, responseMode, backgroundInferenceEnabled)

    /**
     * Generates an on-device chat title and applies it to the chat.
     * Intended to run asynchronously, in parallel with the inference turn, for newly created chats.
     * Silently keeps the existing (truncated) title on failure or low-quality output.
     * @param chatId The chat whose title should be upgraded
     * @param prompt The first user message text
     */
    suspend fun generateChatTitle(
        chatId: ChatId,
        prompt: String,
    ) = generateChatTitleUseCase(chatId, prompt)

    /**
     * Gets the chat messages for the given chat ID.
     * @param chatId The chat ID to get messages for
     * @return Flow of messages for the chat
     */
    suspend fun getChat(chatId: ChatId): Flow<List<Message>> = getChatUseCase(chatId)
}
