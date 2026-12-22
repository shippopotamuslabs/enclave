package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatSummary
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageVisionAnalysis
import com.browntowndev.enclave.domain.model.chat.ResolvedImageTarget
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Port (interface) for message persistence.
 * Implemented by the data layer.
 *
 * Note: This repository handles saving messages to the message table
 * and maintaining the FTS search index. Transaction management is
 * delegated to the use case layer to keep this interface agnostic
 * of transaction lifecycle.
 */
// ENC-943 (TooManyFunctions, 15 functions): Port contract: the method set is the interface surface.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
interface MessagePort {
    /**
     * Saves a message to the database.
     *
     * @param message The message to save
     * @return The ID of the saved message
     */
    suspend fun saveMessage(message: Message): MessageId

    /**
     * Saves a vector embedding for a message.
     *
     * @param messageId The ID of the message
     * @param embedding The vector embedding
     */
    suspend fun saveEmbedding(
        messageId: MessageId,
        embedding: FloatArray,
    )

    /**
     * Searches for message IDs similar to the given vector.
     *
     * @param queryVector The query embedding
     * @param limit The maximum number of results
     * @return List of message IDs
     */
    suspend fun searchSimilarMessages(
        queryVector: FloatArray,
        limit: Int = 50,
    ): List<MessageId>

    /**
     * Retrieves a message by its ID.
     *
     * @param id The message ID
     * @return The message if found, null otherwise
     */
    suspend fun getMessageById(id: MessageId): Message?

    /**
     * Retrieves all messages for a specific chat, ordered by ID ascending.
     *
     * @param chatId The chat ID
     * @return List of messages in chronological order
     */
    suspend fun getMessagesForChat(chatId: ChatId): List<Message>

    suspend fun saveVisionAnalysis(
        userMessageId: MessageId,
        imageUri: String,
        promptText: String,
        analysisText: String,
        modelType: ModelType,
    )

    suspend fun getVisionAnalysesForMessages(userMessageIds: List<MessageId>): Map<MessageId, List<MessageVisionAnalysis>>

    /**
     * Resolves the latest image-bearing user message for a chat.
     *
     * Resolution rules:
     * 1. If [currentUserMessageId] has imageUris, return that message.
     * 2. Otherwise, find the most recent prior user message in the same chat
     *    with non-empty imageUris, ordered by createdAt DESC.
     * 3. Returns null if no image-bearing user message exists.
     *
     * @param chatId The chat to search within.
     * @param currentUserMessageId The current user message ID, preferred if it has an image.
     * @return A [ResolvedImageTarget] or null if no image-bearing message exists.
     */
    suspend fun resolveLatestImageBearingUserMessage(
        chatId: ChatId,
        currentUserMessageId: MessageId,
    ): ResolvedImageTarget?

    /**
     * Searches messages within a specific chat using vector similarity search.
     *
     * @param chatId The chat ID to search within.
     * @param queryVector The query embedding.
     * @param limit The maximum number of results.
     * @return List of matching messages in chronological order.
     */
    suspend fun searchMessagesInChat(
        chatId: ChatId,
        queryVector: FloatArray,
        limit: Int = 10,
    ): List<Message>

    /**
     * Searches messages across all chats using vector similarity search.
     *
     * @param queryVector The query embedding.
     * @param limit The maximum number of results.
     * @return List of matching messages in chronological order, each with its chatId.
     */
    suspend fun searchMessagesAcrossChats(
        queryVector: FloatArray,
        limit: Int = 50,
    ): List<Message>

    /**
     * Retrieves messages surrounding a specific message in its chat.
     * Used for context expansion — when a matched message is found,
     * this returns N messages before and after it for better understanding.
     *
     * @param chatId The chat ID the message belongs to.
     * @param timestamp The created_at timestamp of the anchor message.
     * @param before Number of messages before the anchor to return.
     * @param after Number of messages after the anchor to return.
     * @return List of messages in chronological order around the anchor.
     */
    suspend fun getMessagesAround(
        chatId: ChatId,
        timestamp: Long,
        before: Int,
        after: Int,
    ): List<Message>

    /**
     * Retrieves the rolling summary of a chat.
     * The summary provides the LLM with high-level conversation context
     * for details lost to context window summarization or FIFO eviction.
     */
    suspend fun getChatSummary(chatId: ChatId): ChatSummary?

    /**
     * Saves or updates the summary for a chat.
     *
     * @param summary The summary to save
     */
    suspend fun saveChatSummary(summary: ChatSummary)

    /**
     * Deletes the summary for a chat.
     *
     * @param chatId The chat ID
     */
    suspend fun deleteChatSummary(chatId: ChatId)

    /**
     * Soft-deletes a message (sets deleted=1, pending_sync=1).
     * Used for moderation rollback — not for user-initiated delete UI.
     */
    suspend fun softDeleteMessage(messageId: MessageId)
}
