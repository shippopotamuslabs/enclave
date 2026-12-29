package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import kotlinx.coroutines.flow.Flow

data class ActiveChatTurnKey(
    val chatId: ChatId,
    val assistantMessageId: MessageId,
)

/** Builds the turn key from these options, or null when either turn id is missing. */
fun GenerationOptions.toActiveChatTurnKey(): ActiveChatTurnKey? {
    val resolvedChatId = chatId ?: return null
    val resolvedAssistantMessageId = assistantMessageId ?: return null
    return ActiveChatTurnKey(resolvedChatId, resolvedAssistantMessageId)
}

interface ActiveChatTurnSnapshotPort {
    fun observe(key: ActiveChatTurnKey): Flow<AccumulatedMessages?>

    suspend fun publish(
        key: ActiveChatTurnKey,
        snapshot: AccumulatedMessages,
    )

    suspend fun markWebSearchSourcesExtracted(
        key: ActiveChatTurnKey,
        urls: List<String>,
    )

    suspend fun attachArtifact(
        key: ActiveChatTurnKey,
        assistantMessageId: MessageId,
        artifact: com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest,
    )

    // ENC-943 (LongParameterList, 6 params): Contract surface: parameters are the port/DAO call contract.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    suspend fun attachMedia(
        key: ActiveChatTurnKey,
        assistantMessageId: MessageId,
        mediaUris: List<String>,
        mediaIds: List<String> = emptyList(),
        mediaTypes: List<String> = emptyList(),
        prompts: List<String> = emptyList(),
    )

    suspend fun clear(key: ActiveChatTurnKey)

    /**
     * Clears the entry actually holding [messageId] for [chatId] (council
     * seats share the primary key, so the by-message key may not be the
     * entry key). The default clears the exact-key entry only.
     */
    suspend fun clearForMessage(
        chatId: ChatId,
        messageId: MessageId,
    ) = clear(ActiveChatTurnKey(chatId, messageId))

    suspend fun getSnapshot(key: ActiveChatTurnKey): AccumulatedMessages?

    /** Snapshot whose messages contain [messageId], under any key for [chatId] (council seats share the primary key). */
    suspend fun getSnapshotForMessage(
        chatId: ChatId,
        messageId: MessageId,
    ): AccumulatedMessages? = getSnapshot(ActiveChatTurnKey(chatId, messageId))

    /** Flow of the by-message snapshot; re-emits on publish and clear for any key holding [messageId]. */
    fun observeForMessage(
        chatId: ChatId,
        messageId: MessageId,
    ): Flow<AccumulatedMessages?> = observe(ActiveChatTurnKey(chatId, messageId))
}
