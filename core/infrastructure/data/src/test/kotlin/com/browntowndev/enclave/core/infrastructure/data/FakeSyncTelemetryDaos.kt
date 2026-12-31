package com.browntowndev.enclave.core.infrastructure.data

import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingDao
import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao
import com.browntowndev.enclave.core.infrastructure.data.local.FirestoreSyncPlaceholderDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeFirestoreSyncPlaceholderDao : FirestoreSyncPlaceholderDao() {
    override suspend fun insertChatIfAbsent(chatEntity: ChatEntity): Long = 1L

    override suspend fun insertMessageIfAbsent(messageEntity: MessageEntity): Long = 1L
}

class FakeTelemetryEventDao : TelemetryEventDao() {
    val insertedEvents = mutableListOf<TelemetryEventEntity>()
    val markUploadedCalls = mutableListOf<List<String>>()
    val deleteByIdsCalls = mutableListOf<List<String>>()
    val evictOldestCalls = mutableListOf<Int>()
    var deleteUploadedCallCount = 0
    var countResult: Int? = null
    var insertFailure: Throwable? = null
    val pendingUploadsQueue = ArrayDeque<List<TelemetryEventEntity>>()
    var pendingUploadsResult: List<TelemetryEventEntity> = emptyList()

    override suspend fun insert(event: TelemetryEventEntity) {
        insertFailure?.let { throw it }
        insertedEvents += event
    }

    override suspend fun getPendingUploads(limit: Int): List<TelemetryEventEntity> =
        if (pendingUploadsQueue.isNotEmpty()) pendingUploadsQueue.removeFirst() else pendingUploadsResult

    override suspend fun markUploaded(ids: List<String>) {
        markUploadedCalls += ids
    }

    override suspend fun evictOldest(count: Int) {
        evictOldestCalls += count
    }

    override suspend fun getCount(): Int = countResult ?: insertedEvents.size

    override suspend fun deleteUploaded() {
        deleteUploadedCallCount++
    }

    override suspend fun deleteByIds(ids: List<String>) {
        deleteByIdsCalls += ids
    }
}

class FakeCleanupDao : CleanupDao {
    /** Names of the delete methods invoked, in order. */
    val calls = mutableListOf<String>()

    private fun record(name: String) {
        calls += name
    }

    override suspend fun deleteChats() = record("deleteChats")

    override suspend fun deleteMessageCommittedInferencePrompts() = record("deleteMessageCommittedInferencePrompts")

    override suspend fun deleteMessages() = record("deleteMessages")

    override suspend fun deleteMessageTranscriptSegments() = record("deleteMessageTranscriptSegments")

    override suspend fun deleteMessageInferenceTelemetry() = record("deleteMessageInferenceTelemetry")

    override suspend fun deleteChatSummaries() = record("deleteChatSummaries")

    override suspend fun deleteMessageFiles() = record("deleteMessageFiles")

    override suspend fun deleteLibraryItems() = record("deleteLibraryItems")

    override suspend fun deleteLibraryItemsBySegment(segment: String) = record("deleteLibraryItemsBySegment($segment)")

    override suspend fun deleteLibraryItemsBySourceKind(sourceKind: String) = record("deleteLibraryItemsBySourceKind($sourceKind)")

    override suspend fun deleteLibraryFolders() = record("deleteLibraryFolders")

    override suspend fun deleteLibraryFoldersBySegment(segment: String) = record("deleteLibraryFoldersBySegment($segment)")

    override suspend fun deleteVisionAnalysis() = record("deleteVisionAnalysis")

    override suspend fun deleteMemories() = record("deleteMemories")

    override suspend fun deleteApiCredentials() = record("deleteApiCredentials")

    override suspend fun deleteApiModelConfigurations() = record("deleteApiModelConfigurations")

    override suspend fun deleteAllDefaultModels() = record("deleteAllDefaultModels")

    override suspend fun deleteLocalModelConfigurations() = record("deleteLocalModelConfigurations")

    override suspend fun deleteLocalModels() = record("deleteLocalModels")

    override suspend fun deleteUtilityModels() = record("deleteUtilityModels")

    override suspend fun deleteTtsProviders() = record("deleteTtsProviders")

    override suspend fun deleteLiveVoiceProviders() = record("deleteLiveVoiceProviders")

    override suspend fun deleteMediaProviders() = record("deleteMediaProviders")

    override suspend fun deleteEmbeddings() = record("deleteEmbeddings")

    override suspend fun deleteMemoryEmbeddings(query: androidx.sqlite.db.SupportSQLiteQuery): Long {
        record("deleteMemoryEmbeddings")
        return 0L
    }

    override suspend fun deleteDocumentEmbeddings(query: androidx.sqlite.db.SupportSQLiteQuery): Long {
        record("deleteDocumentEmbeddings")
        return 0L
    }

    override suspend fun deleteArtifactBlockEmbeddings(query: androidx.sqlite.db.SupportSQLiteQuery): Long {
        record("deleteArtifactBlockEmbeddings")
        return 0L
    }

    override suspend fun deleteWebSearchSources() = record("deleteWebSearchSources")

    override suspend fun deleteProfileCorpusMessages() = record("deleteProfileCorpusMessages")

    override suspend fun deleteProfileCorpusConversations() = record("deleteProfileCorpusConversations")

    override suspend fun deleteProfileCorpusFindings() = record("deleteProfileCorpusFindings")

    override suspend fun deleteProfileAnalysisRuns() = record("deleteProfileAnalysisRuns")

    override suspend fun deleteTelemetryEvents() = record("deleteTelemetryEvents")
}

class FakeCacChatBindingDao : CacChatBindingDao() {
    private val store = linkedMapOf<String, CacChatBindingEntity>()
    private val flows = linkedMapOf<String, MutableStateFlow<CacChatBindingEntity?>>()

    private fun flowFor(chatId: String): MutableStateFlow<CacChatBindingEntity?> =
        flows.getOrPut(chatId) { MutableStateFlow(store[chatId]) }

    private fun publish(chatId: String) {
        flowFor(chatId).value = store[chatId]
    }

    override suspend fun upsert(entity: CacChatBindingEntity): Long {
        store[entity.chatId] = entity
        publish(entity.chatId)
        return 1L
    }

    override fun observeByChatId(chatId: String): Flow<CacChatBindingEntity?> = flowFor(chatId)

    override suspend fun getByChatId(chatId: String): CacChatBindingEntity? = store[chatId]

    override suspend fun getAll(): List<CacChatBindingEntity> = store.values.toList()

    override suspend fun getPendingStops(): List<CacChatBindingEntity> = store.values.filter { it.pendingStop }

    override suspend fun markPendingStop(
        chatId: String,
        requestedAt: Long,
        updatedAt: Long,
    ): Int {
        val existing = store[chatId] ?: return 0
        store[chatId] = existing.copy(pendingStop = true, stopRequestedAt = requestedAt, updatedAt = updatedAt)
        publish(chatId)
        return 1
    }

    override suspend fun deleteByChatId(chatId: String): Int {
        val removed = store.remove(chatId) != null
        if (removed) publish(chatId)
        return if (removed) 1 else 0
    }
}
