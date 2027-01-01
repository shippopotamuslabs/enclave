package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileEntity
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceEntity
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageCommandDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageDaoPersist
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageQueryDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageSyncCommandDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageWithFiles
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** Parent message row for message-child sync-handler guard tests. */
internal fun testParentMessage(
    id: MessageId,
    chatId: ChatId,
    deleted: Boolean = false,
) = MessageEntity(
    id = id,
    chatId = chatId,
    content = "content",
    role = Role.ASSISTANT,
    messageState = MessageState.COMPLETE,
    deleted = deleted,
)

/**
 * Shared in-memory store behind the fake message sub-DAOs, so writes through
 * [FakeMessageCommandDao] / [FakeMessageSyncCommandDao] are visible to
 * [FakeMessageQueryDao] reads, mirroring the three Room DAOs over one table.
 */
class FakeMessageStore {
    val messagesById = LinkedHashMap<MessageId, MessageEntity>()
    val filesById = LinkedHashMap<String, MessageFileEntity>()
    val webSearchSourcesById = LinkedHashMap<String, WebSearchSourceEntity>()

    val messagesFlow = MutableStateFlow<List<MessageEntity>>(emptyList())

    fun publishMessages() {
        messagesFlow.value = messagesById.values.toList()
    }

    fun putMessage(message: MessageEntity) {
        messagesById[message.id] = message
        publishMessages()
    }

    fun putFile(file: MessageFileEntity) {
        filesById[file.id] = file
    }

    /** Mirrors the Room `@Relation`: every file row for the message, deleted or not. */
    fun withFiles(message: MessageEntity): MessageWithFiles =
        MessageWithFiles(
            message = message,
            files = filesById.values.filter { it.messageId == message.id.value },
        )

    /** `ORDER BY created_at IS NULL, created_at ASC` — nulls last. */
    fun sortedByCreatedAt(messages: List<MessageEntity>): List<MessageEntity> =
        messages.sortedWith(compareBy<MessageEntity> { it.createdAt == null }.thenBy { it.createdAt })
}

class FakeMessageQueryDao(
    private val store: FakeMessageStore = FakeMessageStore(),
) : MessageQueryDao {
    var claimedForSyncResult: List<MessageWithFiles> = emptyList()
    var messageByIdResult: MessageWithFiles? = null

    val messageStore: FakeMessageStore get() = store

    override suspend fun getMessageChatIdById(id: MessageId): ChatId? = store.messagesById[id]?.takeUnless { it.deleted }?.chatId

    override suspend fun getMessageById(id: MessageId): MessageWithFiles? =
        if (store.messagesById.isEmpty()) {
            messageByIdResult
        } else {
            store.messagesById[id]
                ?.takeUnless { it.deleted }
                ?.let { store.withFiles(it) }
        }

    override suspend fun existsByIdIncludingDeleted(id: MessageId): Boolean =
        if (store.messagesById.isEmpty()) {
            messageByIdResult?.message?.id == id
        } else {
            store.messagesById.containsKey(id)
        }

    override fun getMessages(ids: List<MessageId>): Flow<List<MessageWithFiles>> =
        store.messagesFlow.map { messages ->
            if (messages.isEmpty() && store.messagesById.isEmpty()) {
                emptyList()
            } else {
                messages
                    .filter { it.id in ids && !it.deleted }
                    .map { store.withFiles(it) }
            }
        }

    override suspend fun getMessagesForChat(
        chatId: ChatId,
        ids: List<MessageId>,
    ): List<MessageWithFiles> =
        store
            .sortedByCreatedAt(
                store.messagesById.values.filter {
                    it.chatId == chatId && it.id in ids && !it.deleted
                },
            ).map { store.withFiles(it) }

    override fun getAllMessages(): Flow<List<MessageWithFiles>> =
        store.messagesFlow.map { messages ->
            store.sortedByCreatedAt(messages.filter { !it.deleted }).map { store.withFiles(it) }
        }

    override suspend fun getMessagesByChatId(chatId: ChatId): List<MessageWithFiles> =
        store
            .sortedByCreatedAt(
                store.messagesById.values.filter { it.chatId == chatId && !it.deleted },
            ).map { store.withFiles(it) }

    override suspend fun getMessagesBefore(
        chatId: ChatId,
        timestamp: Long,
        limit: Int,
    ): List<MessageWithFiles> =
        store.messagesById.values
            .filter { it.chatId == chatId && it.createdAt != null && it.createdAt < timestamp }
            .sortedByDescending { it.createdAt }
            .take(limit)
            .map { store.withFiles(it) }

    override suspend fun getMessagesAfter(
        chatId: ChatId,
        timestamp: Long,
        limit: Int,
    ): List<MessageWithFiles> =
        store.messagesById.values
            .filter { it.chatId == chatId && it.createdAt != null && it.createdAt > timestamp }
            .sortedBy { it.createdAt }
            .take(limit)
            .map { store.withFiles(it) }

    override fun getMessagesByChatIdFlow(chatId: ChatId): Flow<List<MessageWithFiles>> =
        store.messagesFlow.map { messages ->
            store
                .sortedByCreatedAt(messages.filter { it.chatId == chatId && !it.deleted })
                .map { store.withFiles(it) }
        }

    override suspend fun getMessagesByStates(
        chatId: ChatId,
        states: List<MessageState>,
    ): List<MessageWithFiles> =
        store
            .sortedByCreatedAt(
                store.messagesById.values.filter { it.chatId == chatId && it.messageState in states },
            ).map { store.withFiles(it) }

    override suspend fun getClaimedForSync(): List<MessageWithFiles> =
        if (store.messagesById.isEmpty()) {
            claimedForSyncResult
        } else {
            store.messagesById.values
                .filter { it.pendingSync == 2 }
                .map { store.withFiles(it) }
        }

    override suspend fun getAllIds(): List<MessageId> = store.messagesById.keys.toList()
}

class FakeMessageCommandDao(
    private val store: FakeMessageStore = FakeMessageStore(),
) : MessageCommandDao {
    val upsertCalls = mutableListOf<MessageEntity>()
    val updateCalls = mutableListOf<MessageEntity>()

    val messageStore: FakeMessageStore get() = store

    private fun mutate(
        id: MessageId,
        transform: (MessageEntity) -> MessageEntity,
    ) {
        store.messagesById[id]?.let { store.putMessage(transform(it)) }
    }

    override suspend fun updateMessageContent(
        id: MessageId,
        content: String,
        thinkingDuration: Int?,
        thinkingRaw: String?,
        timestamp: Long,
    ) {
        mutate(id) {
            it.copy(
                content = content,
                thinkingDurationSeconds = thinkingDuration?.toLong(),
                thinkingRaw = thinkingRaw,
                pendingSync = 1,
                updatedAt = timestamp,
            )
        }
    }

    override suspend fun updateMessageState(
        id: MessageId,
        messageState: MessageState,
        timestamp: Long,
    ) {
        mutate(id) { it.copy(messageState = messageState, pendingSync = 1, updatedAt = timestamp) }
    }

    override suspend fun updateMessageStateAndFailureKind(
        id: MessageId,
        messageState: MessageState,
        failureKind: String?,
        failureCorrelationId: String?,
        timestamp: Long,
    ) {
        mutate(id) {
            it.copy(
                messageState = messageState,
                failureKind = failureKind,
                failureCorrelationId = failureCorrelationId,
                pendingSync = 1,
                updatedAt = timestamp,
            )
        }
    }

    override suspend fun updateFailureKind(
        id: MessageId,
        failureKind: String?,
        failureCorrelationId: String?,
        timestamp: Long,
    ) {
        mutate(id) {
            it.copy(
                failureKind = failureKind,
                failureCorrelationId = failureCorrelationId,
                pendingSync = 1,
                updatedAt = timestamp,
            )
        }
    }

    override suspend fun updateMessageCreatedAt(
        id: MessageId,
        timestamp: Long,
        syncTimestamp: Long,
    ) {
        mutate(id) { it.copy(createdAt = timestamp, pendingSync = 1, updatedAt = syncTimestamp) }
    }

    override suspend fun updateMessageContentText(
        id: MessageId,
        content: String,
        timestamp: Long,
    ) {
        mutate(id) { it.copy(content = content, pendingSync = 1, updatedAt = timestamp) }
    }

    override suspend fun updateMessageModelType(
        id: MessageId,
        modelType: ModelType,
        timestamp: Long,
    ) {
        mutate(id) { it.copy(modelType = modelType, pendingSync = 1, updatedAt = timestamp) }
    }

    override suspend fun updateThinkingDuration(
        id: MessageId,
        thinkingDuration: Int,
        timestamp: Long,
    ) {
        mutate(id) {
            it.copy(
                thinkingDurationSeconds = thinkingDuration.toLong(),
                pendingSync = 1,
                updatedAt = timestamp,
            )
        }
    }

    override suspend fun appendMessageContentAtomic(
        id: MessageId,
        suffix: String,
        timestamp: Long,
    ) {
        mutate(id) { it.copy(content = it.content + suffix, pendingSync = 1, updatedAt = timestamp) }
    }

    override suspend fun appendThinkingRawAtomic(
        id: MessageId,
        suffix: String,
        timestamp: Long,
    ) {
        mutate(id) {
            it.copy(
                thinkingRaw = (it.thinkingRaw ?: "") + suffix,
                pendingSync = 1,
                updatedAt = timestamp,
            )
        }
    }

    override suspend fun upsert(messageEntity: MessageEntity): Long {
        upsertCalls += messageEntity
        store.putMessage(messageEntity)
        return 1L
    }

    override suspend fun insertIfAbsent(messageEntity: MessageEntity): Long {
        if (store.messagesById.containsKey(messageEntity.id)) return -1L
        store.putMessage(messageEntity)
        return 1L
    }

    override suspend fun insertFiles(files: List<MessageFileEntity>) {
        files.forEach { store.putFile(it) }
    }

    override suspend fun update(messageEntity: MessageEntity) {
        updateCalls += messageEntity
        if (store.messagesById.containsKey(messageEntity.id)) {
            store.putMessage(messageEntity)
        }
    }

    override suspend fun softDeleteById(
        id: MessageId,
        timestamp: Long,
    ) {
        mutate(id) { it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp) }
    }

    override suspend fun purgeDeleted(ids: List<MessageId>) {
        ids.forEach { id ->
            if (store.messagesById[id]?.deleted == true) store.messagesById.remove(id)
        }
        store.publishMessages()
    }

    override suspend fun updateThinkingStartTime(
        messageId: MessageId,
        startTime: Long,
        timestamp: Long,
    ) {
        mutate(messageId) {
            it.copy(thinkingStartTime = startTime, pendingSync = 1, updatedAt = timestamp)
        }
    }

    override suspend fun updateThinkingEndTime(
        messageId: MessageId,
        endTime: Long,
        timestamp: Long,
    ) {
        mutate(messageId) {
            it.copy(thinkingEndTime = endTime, pendingSync = 1, updatedAt = timestamp)
        }
    }

    override suspend fun updateThinkingRaw(
        messageId: MessageId,
        thinkingRaw: String?,
        timestamp: Long,
    ) {
        mutate(messageId) {
            it.copy(thinkingRaw = thinkingRaw, pendingSync = 1, updatedAt = timestamp)
        }
    }

    override suspend fun updateMessagePipelineStep(
        messageId: MessageId,
        pipelineStep: PipelineStep?,
        timestamp: Long,
    ) {
        mutate(messageId) {
            it.copy(pipelineStep = pipelineStep, pendingSync = 1, updatedAt = timestamp)
        }
    }

    override suspend fun updateMessageMedia(
        id: MessageId,
        mediaUrisJson: String?,
        mediaAssetIdsJson: String?,
        mediaTypesJson: String?,
        media_prompts_json: String?,
        timestamp: Long,
    ) {
        mutate(id) {
            it.copy(
                generatedMediaUrisJson = mediaUrisJson,
                generatedMediaAssetIdsJson = mediaAssetIdsJson,
                generatedMediaTypesJson = mediaTypesJson,
                generatedMediaPromptsJson = media_prompts_json,
                pendingSync = 1,
                updatedAt = timestamp,
            )
        }
    }
}

class FakeMessageSyncCommandDao(
    private val store: FakeMessageStore = FakeMessageStore(),
) : MessageSyncCommandDao {
    val markSyncedCalls = mutableListOf<List<MessageId>>()

    val messageStore: FakeMessageStore get() = store

    override suspend fun softDeleteAllActiveByChatId(
        chatId: ChatId,
        timestamp: Long,
    ) {
        store.messagesById.values
            .filter { it.chatId == chatId && !it.deleted }
            .forEach {
                store.putMessage(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
            }
    }

    override suspend fun claimPending() {
        store.messagesById.values
            .filter { it.pendingSync == 1 }
            .forEach { store.putMessage(it.copy(pendingSync = 2)) }
    }

    override suspend fun markSynced(ids: List<MessageId>) {
        markSyncedCalls += ids
        ids.forEach { id ->
            store.messagesById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { store.putMessage(it.copy(pendingSync = 0)) }
        }
    }

    override suspend fun insertWebSearchSources(sources: List<WebSearchSourceEntity>) {
        sources.forEach { store.webSearchSourcesById[it.id] = it }
    }

    override suspend fun updateMessageArtifacts(
        id: MessageId,
        artifactsJson: String?,
        timestamp: Long,
    ) {
        store.messagesById[id]?.let {
            store.putMessage(
                it.copy(artifactsJson = artifactsJson, pendingSync = 1, updatedAt = timestamp),
            )
        }
    }
}

/**
 * A real composite [MessageDao] wired over fake sub-DAOs sharing one
 * [FakeMessageStore], mirroring `MessageDaoTestFactory` but without a Room
 * database. `persistAllMessageData` runs through a [MessageDaoPersist] over
 * [FakeEnclaveDatabase], whose `withTransaction` executes the block directly.
 */
class FakeMessageDaos(
    database: EnclaveDatabase = FakeEnclaveDatabase(),
) {
    val store = FakeMessageStore()
    val query = FakeMessageQueryDao(store)
    val command = FakeMessageCommandDao(store)
    val sync = FakeMessageSyncCommandDao(store)
    val dao: MessageDao =
        MessageDao(
            query = query,
            command = command,
            syncCommand = sync,
            persist = MessageDaoPersist(database, command, sync),
        )
}
