@file:Suppress("ForbiddenMockKInTests")
// MockK is used only for WorkManager, an AndroidX SDK type whose constructor is internal in work-runtime 2.11, so no hand-writable fake exists (ENC-253).

package com.browntowndev.enclave.core.infrastructure.data

import android.content.Context
import android.content.SharedPreferences
import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.ForegroundUpdater
import androidx.work.ListenableWorker
import androidx.work.ProgressUpdater
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.impl.utils.SerialExecutorImpl
import androidx.work.impl.utils.SynchronousExecutor
import androidx.work.impl.utils.taskexecutor.SerialExecutor
import androidx.work.impl.utils.taskexecutor.TaskExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ArtifactBlockEmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingDao
import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ChatDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryEntity
import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelAssignmentView
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelEntity
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingEntity
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.FirestoreSyncPlaceholderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemSyncDao
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MemoryEmbeddingMatch
import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptKindEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileAnalysisRunDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileAnalysisRunEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusConversationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusMessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.SteerSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventEntity
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderEntity
import com.browntowndev.enclave.core.infrastructure.data.local.UtilityModelEntity
import com.browntowndev.enclave.core.infrastructure.data.local.UtilityModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceEntity
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageCommandDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageDaoPersist
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageQueryDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageSyncCommandDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageWithFiles
import com.browntowndev.enclave.core.infrastructure.data.repository.InMemoryPreferencesDataStore
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.UtilityModelId
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.PipelineStep
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.common.util.concurrent.Futures
import io.mockk.mockk
import java.util.UUID
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Hand-written test doubles for the core/data test source set (ENC-28).
 *
 * These replace MockK relaxed mocks for Enclave-owned DAOs and collaborators:
 * reads return relaxed-style defaults (empty / null / 0) unless a test programs
 * a result, and writes are recorded for state-based assertions.
 */

/** In-memory [SharedPreferences] backed by a plain map. */
class FakeSharedPreferences : SharedPreferences {
    val values = mutableMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()

    override fun getString(
        key: String?,
        defValue: String?,
    ): String? = values[key] as? String ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(
        key: String?,
        defValues: MutableSet<String>?,
    ): MutableSet<String>? = (values[key] as? Set<String>)?.toMutableSet() ?: defValues

    override fun getInt(
        key: String?,
        defValue: Int,
    ): Int = values[key] as? Int ?: defValue

    override fun getLong(
        key: String?,
        defValue: Long,
    ): Long = values[key] as? Long ?: defValue

    override fun getFloat(
        key: String?,
        defValue: Float,
    ): Float = values[key] as? Float ?: defValue

    override fun getBoolean(
        key: String?,
        defValue: Boolean,
    ): Boolean = values[key] as? Boolean ?: defValue

    override fun contains(key: String?): Boolean = values.containsKey(key)

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    inner class Editor : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        private val removals = mutableSetOf<String>()
        private var clearAll = false

        override fun putString(
            key: String?,
            value: String?,
        ): SharedPreferences.Editor = apply { pending[key.orEmpty()] = value }

        override fun putStringSet(
            key: String?,
            values: MutableSet<String>?,
        ): SharedPreferences.Editor = apply { pending[key.orEmpty()] = values }

        override fun putInt(
            key: String?,
            value: Int,
        ): SharedPreferences.Editor = apply { pending[key.orEmpty()] = value }

        override fun putLong(
            key: String?,
            value: Long,
        ): SharedPreferences.Editor = apply { pending[key.orEmpty()] = value }

        override fun putFloat(
            key: String?,
            value: Float,
        ): SharedPreferences.Editor = apply { pending[key.orEmpty()] = value }

        override fun putBoolean(
            key: String?,
            value: Boolean,
        ): SharedPreferences.Editor = apply { pending[key.orEmpty()] = value }

        override fun remove(key: String?): SharedPreferences.Editor = apply { removals += key.orEmpty() }

        override fun clear(): SharedPreferences.Editor = apply { clearAll = true }

        override fun commit(): Boolean {
            applyChanges()
            return true
        }

        override fun apply() = applyChanges()

        private fun applyChanges() {
            if (clearAll) values.clear()
            removals.forEach { values.remove(it) }
            values.putAll(pending)
        }
    }
}

/**
 * [ApiKeyManager] fake: the real manager over in-memory stores, with the
 * sync-claim surface overridden by programmable state + recorded clears.
 */
class FakeApiKeyManager :
    ApiKeyManager(
        prefsProvider = { FakeSharedPreferences() },
        dataStore = InMemoryPreferencesDataStore(),
        syncScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    ) {
    var claimedSyncAliases: Set<String> = emptySet()
    var claimedDeleteAliases: Set<String> = emptySet()
    var pendingOriginUid: String? = null
    var clearAllPendingCallCount = 0
    val storedValues = mutableMapOf<String, String?>()
    val clearClaimedSyncCalls = mutableListOf<Collection<String>>()
    val clearClaimedDeleteCalls = mutableListOf<Collection<String>>()

    override fun get(credentialAlias: String): String? =
        if (credentialAlias in storedValues) {
            storedValues[credentialAlias]
        } else {
            // save() is final on ApiKeyManager and writes only to prefs; fall back to it
            // so save-then-get round-trips through this fake.
            super.get(credentialAlias)
        }

    override suspend fun getClaimedSyncAliases(): Set<String> = claimedSyncAliases

    override suspend fun getClaimedDeleteAliases(): Set<String> = claimedDeleteAliases

    override suspend fun getPendingOriginUid(): String? = pendingOriginUid

    override suspend fun clearAllPending() {
        clearAllPendingCallCount++
        claimedSyncAliases = emptySet()
        claimedDeleteAliases = emptySet()
        pendingOriginUid = null
    }

    override suspend fun clearClaimedSync(aliases: Collection<String>) {
        clearClaimedSyncCalls += aliases
        claimedSyncAliases = claimedSyncAliases - aliases.toSet()
    }

    override suspend fun clearClaimedDelete(aliases: Collection<String>) {
        clearClaimedDeleteCalls += aliases
        claimedDeleteAliases = claimedDeleteAliases - aliases.toSet()
    }
}

/**
 * Real test [WorkManager] backed by [WorkManagerTestInitHelper] (ENC-28).
 *
 * WorkManager's constructor is internal in work-runtime 2.11, so the former
 * hand-written subclass fake cannot exist; tests get the real implementation
 * instead. Returns the already-initialized instance when one is present (so a
 * test that installed a custom [Configuration] keeps it); otherwise installs a
 * synchronous-executor configuration. Enqueued work stays ENQUEUED unless the
 * owning test drives it — filler collaborators never trigger execution.
 */
fun testWorkManager(context: Context): WorkManager {
    runCatching { WorkManager.getInstance(context) }.getOrNull()?.let { return it }
    val config =
        Configuration
            .Builder()
            .setExecutor(SynchronousExecutor())
            .setTaskExecutor(SynchronousExecutor())
            .build()
    WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
    return WorkManager.getInstance(context)
}

/** Real [WorkerParameters] for worker tests, backed by inert executors/updaters. */
fun testWorkerParameters(): WorkerParameters {
    val directExecutor = Executor { it.run() }
    return WorkerParameters(
        UUID.randomUUID(),
        Data.EMPTY,
        emptyList(),
        WorkerParameters.RuntimeExtras(),
        0,
        0,
        directExecutor,
        Dispatchers.Default,
        object : TaskExecutor {
            private val coroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

            override fun getCoroutineScope(): CoroutineScope = coroutineScope

            override fun getMainThreadExecutor(): Executor = directExecutor

            override fun getSerialTaskExecutor(): SerialExecutor = SerialExecutorImpl(directExecutor)
        },
        object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker? = null
        },
        ProgressUpdater { _, _, _ -> Futures.immediateFuture(null) },
        ForegroundUpdater { _, _, _ -> Futures.immediateFuture(null) },
    )
}

/**
 * Inert [WorkManager] placeholder that never opens WorkManager's Room database
 * or loads native SQLite (ENC-253). [CloudSyncTrigger] and
 * [com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationCoordinator]
 * take a [WorkManager] eagerly in their production constructors, so a test
 * double that overrides every enqueue path still needs an instance to pass to
 * `super(...)`. A relaxed MockK mock satisfies that slot without resolving a
 * real WorkManager; it must only be used where every enqueue method is
 * overridden (record-only) or the dispatching scope never runs. Tests that
 * actually enqueue work must pass a real instance from [testWorkManager].
 */
fun inertWorkManager(): WorkManager = mockk(relaxed = true)

/** No-op [CloudSyncTrigger] recording which trigger entry points fired. */
class FakeCloudSyncTrigger(
    workManager: WorkManager = inertWorkManager(),
) : CloudSyncTrigger(workManager, FakeEntitlementPort(), SyncExpectedFailureEmitter(FakeTelemetry(), SystemClock(), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)) {
    var triggerCallCount = 0
    var triggerMetadataCallCount = 0
    var triggerMediaCallCount = 0
    var triggerMediaDownloadCallCount = 0
    var triggerFilesCallCount = 0
    var triggerCloudChatsPurgeCallCount = 0
    var triggerCloudMediaPurgeCallCount = 0
    var triggerCloudMemoriesPurgeCallCount = 0
    var triggerCloudArtifactsPurgeCallCount = 0

    override fun trigger() {
        triggerCallCount++
    }

    override fun triggerMetadata() {
        triggerMetadataCallCount++
    }

    override fun triggerMedia() {
        triggerMediaCallCount++
    }

    override fun triggerMediaDownload() {
        triggerMediaDownloadCallCount++
    }

    override fun triggerFiles() {
        triggerFilesCallCount++
    }

    override fun triggerCloudChatsPurge(cutoffMillis: Long) {
        triggerCloudChatsPurgeCallCount++
    }

    override fun triggerCloudMediaPurge(cutoffMillis: Long) {
        triggerCloudMediaPurgeCallCount++
    }

    override fun triggerCloudMemoriesPurge(cutoffMillis: Long) {
        triggerCloudMemoriesPurgeCallCount++
    }

    override fun triggerCloudArtifactsPurge(cutoffMillis: Long) {
        triggerCloudArtifactsPurgeCallCount++
    }
}

// ---------------------------------------------------------------------------
// DAO fakes (relaxed-style defaults + recorded writes)
// ---------------------------------------------------------------------------

class FakeChatDao : ChatDao() {
    val upsertCalls = mutableListOf<ChatEntity>()
    val markSyncedCalls = mutableListOf<List<ChatId>>()
    var claimedForSyncResult: List<ChatEntity> = emptyList()
    var countActiveChatsResult: Int = 0
    var chatByIdResult: ChatEntity? = null

    val chatsById = LinkedHashMap<ChatId, ChatEntity>()
    private val chatsFlow = MutableStateFlow<List<ChatEntity>>(emptyList())

    private fun publish() {
        chatsFlow.value = chatsById.values.toList()
    }

    private fun put(chat: ChatEntity) {
        chatsById[chat.id] = chat
        publish()
    }

    override suspend fun upsert(chatEntity: ChatEntity): Long {
        upsertCalls += chatEntity
        put(chatEntity)
        return 1L
    }

    override suspend fun insertIfAbsent(chatEntity: ChatEntity): Long {
        if (chatsById.containsKey(chatEntity.id)) return -1L
        put(chatEntity)
        return 1L
    }

    override suspend fun update(chatEntity: ChatEntity): Int {
        if (!chatsById.containsKey(chatEntity.id)) return 0
        put(chatEntity)
        return 1
    }

    override suspend fun delete(chatEntity: ChatEntity): Int {
        if (chatsById.remove(chatEntity.id) == null) return 0
        publish()
        return 1
    }

    override fun getAllChats(): Flow<List<ChatEntity>> =
        chatsFlow.map { chats ->
            chats
                .filter { !it.deleted }
                .sortedWith(compareByDescending<ChatEntity> { it.pinned }.thenByDescending { it.lastModified })
        }

    override suspend fun countActiveChats(): Int =
        if (chatsById.isEmpty()) countActiveChatsResult else chatsById.values.count { !it.deleted }

    override suspend fun getChatById(id: ChatId): ChatEntity? =
        if (chatsById.isEmpty()) {
            chatByIdResult
        } else {
            chatsById[id]?.takeUnless { it.deleted }
        }

    override suspend fun existsByIdIncludingDeleted(id: ChatId): Boolean =
        if (chatsById.isEmpty()) {
            chatByIdResult?.id == id
        } else {
            chatsById.containsKey(id)
        }

    override suspend fun getChatsByIds(ids: List<ChatId>): List<ChatEntity> =
        ids.mapNotNull { chatsById[it]?.takeUnless { chat -> chat.deleted } }

    override suspend fun claimPending() {
        chatsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<ChatEntity> =
        if (chatsById.isEmpty()) {
            claimedForSyncResult
        } else {
            chatsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<ChatId>) {
        markSyncedCalls += ids
        ids.forEach { id ->
            chatsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }

    override suspend fun updatePinStatus(
        chatId: ChatId,
        timestamp: Long,
    ): Int {
        val chat = chatsById[chatId] ?: return 0
        put(chat.copy(pinned = !chat.pinned, pendingSync = 1, updatedAt = timestamp))
        return 1
    }

    override suspend fun softDeleteById(
        chatId: ChatId,
        timestamp: Long,
    ): Int {
        val chat = chatsById[chatId] ?: return 0
        put(chat.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        return 1
    }

    override suspend fun purgeDeleted(ids: List<ChatId>): Int {
        var removed = 0
        ids.forEach { id ->
            if (chatsById[id]?.deleted == true) {
                chatsById.remove(id)
                removed++
            }
        }
        if (removed > 0) publish()
        return removed
    }

    override suspend fun deleteOrphanedPlaceholders(): Int = 0

    override suspend fun updateName(
        chatId: ChatId,
        newName: String,
        timestamp: Long,
    ): Int {
        val chat = chatsById[chatId] ?: return 0
        put(chat.copy(name = newName, pendingSync = 1, updatedAt = timestamp))
        return 1
    }

    override fun searchChats(
        query: String,
        messageIds: List<MessageId>,
    ): Flow<List<ChatEntity>> =
        chatsFlow.map { chats ->
            chats.filter { chat ->
                !chat.deleted && chat.name.contains(query, ignoreCase = true)
            }
        }
}

class FakeChatSummaryDao : ChatSummaryDao() {
    var claimedForSyncResult: List<ChatSummaryEntity> = emptyList()
    val markSyncedCalls = mutableListOf<List<Long>>()

    val summariesById = LinkedHashMap<Long, ChatSummaryEntity>()
    private var nextId = 1L
    private val summariesFlow = MutableStateFlow<List<ChatSummaryEntity>>(emptyList())

    private fun publish() {
        summariesFlow.value = summariesById.values.toList()
    }

    private fun put(summary: ChatSummaryEntity): ChatSummaryEntity {
        val stored =
            if (summary.id == 0L) {
                summary.copy(id = nextId++)
            } else {
                if (summary.id >= nextId) nextId = summary.id + 1
                summary
            }
        summariesById[stored.id] = stored
        publish()
        return stored
    }

    override fun getSummaryForChat(chatId: ChatId): Flow<ChatSummaryEntity?> =
        summariesFlow.map { summaries ->
            summaries.firstOrNull { it.chatId == chatId && !it.deleted }
        }

    override suspend fun getSummaryForChatSync(chatId: ChatId): ChatSummaryEntity? =
        summariesById.values.firstOrNull { it.chatId == chatId && !it.deleted }

    override suspend fun insertOrUpdateSummary(summary: ChatSummaryEntity) {
        // REPLACE on the chat_id unique column: drop any prior row for the chat.
        summariesById.values
            .filter { it.chatId == summary.chatId && it.id != summary.id }
            .forEach { summariesById.remove(it.id) }
        put(summary)
    }

    override suspend fun getByIdSync(id: Long): ChatSummaryEntity? = summariesById[id]

    override suspend fun claimPending() {
        summariesById.values
            .filter { it.pendingSync == 1 }
            .forEach { summariesById[it.id] = it.copy(pendingSync = 2) }
        publish()
    }

    override suspend fun getClaimedForSync(): List<ChatSummaryEntity> =
        if (summariesById.isEmpty()) {
            claimedForSyncResult
        } else {
            summariesById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<Long>) {
        markSyncedCalls += ids
        ids.forEach { id ->
            summariesById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { summariesById[id] = it.copy(pendingSync = 0) }
        }
        publish()
    }

    override suspend fun softDeleteById(
        id: Long,
        timestamp: Long,
    ): Int {
        val summary = summariesById[id] ?: return 0
        summariesById[id] = summary.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)
        publish()
        return 1
    }

    override suspend fun deleteSummaryForChat(
        chatId: ChatId,
        timestamp: Long,
    ): Int {
        val targets = summariesById.values.filter { it.chatId == chatId }
        targets.forEach {
            summariesById[it.id] = it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)
        }
        if (targets.isNotEmpty()) publish()
        return targets.size
    }

    override suspend fun getSummaryByChatIdIncludingDeletedSync(chatId: ChatId): ChatSummaryEntity? =
        summariesById.values.firstOrNull { it.chatId == chatId }
}

class FakeFirestoreSyncPlaceholderDao : FirestoreSyncPlaceholderDao() {
    override suspend fun insertChatIfAbsent(chatEntity: ChatEntity): Long = 1L

    override suspend fun insertMessageIfAbsent(messageEntity: MessageEntity): Long = 1L
}

class FakeMessageInferenceTelemetryDao : MessageInferenceTelemetryDao() {
    var claimedForSyncResult: List<MessageInferenceTelemetryEntity> = emptyList()
    val markSyncedCalls = mutableListOf<List<String>>()

    val rowsById = LinkedHashMap<String, MessageInferenceTelemetryEntity>()
    private val rowsFlow = MutableStateFlow<List<MessageInferenceTelemetryEntity>>(emptyList())

    private fun publish() {
        rowsFlow.value = rowsById.values.toList()
    }

    private fun put(row: MessageInferenceTelemetryEntity) {
        rowsById[row.id] = row
        publish()
    }

    override suspend fun insertAll(rows: List<MessageInferenceTelemetryEntity>) {
        rows.forEach(::put)
    }

    override suspend fun upsert(entity: MessageInferenceTelemetryEntity) = put(entity)

    override suspend fun getById(id: String): MessageInferenceTelemetryEntity? = rowsById[id]

    override fun observeByMessageId(messageId: String): Flow<List<MessageInferenceTelemetryEntity>> =
        rowsFlow.map { rows ->
            rows
                .filter { it.messageId == messageId && !it.deleted }
                .sortedBy { it.sequenceIndex }
        }

    override fun observeByChatId(chatId: String): Flow<List<MessageInferenceTelemetryEntity>> =
        rowsFlow.map { rows -> rows.filter { it.chatId == chatId && !it.deleted } }

    override fun observeAll(): Flow<List<MessageInferenceTelemetryEntity>> = rowsFlow.map { rows -> rows.filter { !it.deleted } }

    override suspend fun claimPending() {
        rowsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<MessageInferenceTelemetryEntity> =
        if (rowsById.isEmpty()) {
            claimedForSyncResult
        } else {
            rowsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        markSyncedCalls += ids
        ids.forEach { id ->
            rowsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        rowsById[id]?.let { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun softDeleteAllActiveForMessage(
        messageId: String,
        timestamp: Long,
    ) {
        rowsById.values
            .filter { it.messageId == messageId && !it.deleted }
            .forEach { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }
}

class FakeSteerSegmentDao(
    private val segments: FakeMessageTranscriptSegmentDao,
) : SteerSegmentDao {
    override suspend fun activeSteers(): List<MessageTranscriptSegmentEntity> =
        segments.segmentsById.values.filter { segment ->
            !segment.deleted && segment.kind == MessageTranscriptKindEntity.USER_STEER
        }
}

class FakeMessageTranscriptSegmentDao : MessageTranscriptSegmentDao() {
    var claimedForSyncResult: List<MessageTranscriptSegmentEntity> = emptyList()
    val markSyncedCalls = mutableListOf<List<String>>()

    /** Message-to-chat linkage for the `observeSegmentsForChat` join. */
    val chatIdsByMessageId = mutableMapOf<MessageId, ChatId>()

    val segmentsById = LinkedHashMap<String, MessageTranscriptSegmentEntity>()
    private val segmentsFlow = MutableStateFlow<List<MessageTranscriptSegmentEntity>>(emptyList())

    private fun publish() {
        segmentsFlow.value = segmentsById.values.toList()
    }

    private fun put(segment: MessageTranscriptSegmentEntity) {
        segmentsById[segment.id] = segment
        publish()
    }

    override fun observeSegmentsForChat(chatId: ChatId): Flow<List<MessageTranscriptSegmentEntity>> =
        segmentsFlow.map { segments ->
            segments
                .filter {
                    !it.deleted &&
                        (it.kind != MessageTranscriptKindEntity.USER_STEER || it.ordinal >= 0) &&
                        chatIdsByMessageId[it.messageId] == chatId
                }
                .sortedWith(compareBy<MessageTranscriptSegmentEntity> { it.messageId.value }.thenBy { it.ordinal })
        }

    override suspend fun getById(id: String): MessageTranscriptSegmentEntity? = segmentsById[id]

    override suspend fun softDeleteAllActiveForMessage(
        messageId: MessageId,
        timestamp: Long,
    ) {
        segmentsById.values
            .filter {
                it.messageId == messageId &&
                    !it.deleted &&
                    it.kind != MessageTranscriptKindEntity.USER_STEER
            }
            .forEach { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun insertAll(segments: List<MessageTranscriptSegmentEntity>) {
        segments.forEach(::put)
    }

    override suspend fun upsert(entity: MessageTranscriptSegmentEntity) = put(entity)

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        segmentsById[id]?.let { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun claimPending() {
        segmentsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<MessageTranscriptSegmentEntity> =
        if (segmentsById.isEmpty()) {
            claimedForSyncResult
        } else {
            segmentsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        markSyncedCalls += ids
        ids.forEach { id ->
            segmentsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeLibraryItemStore {
    val itemsById = LinkedHashMap<String, LibraryItemEntity>()
    val insertedItems = mutableListOf<LibraryItemEntity>()
    val updatedItems = mutableListOf<LibraryItemEntity>()
    var claimedForSyncResult: List<LibraryItemEntity> = emptyList()

    /** Message-to-chat linkage for `observeDocgenItemsByChatId` / `softDeleteDocgenByChatId` joins. */
    val chatIdsByMessageId = mutableMapOf<MessageId, ChatId>()

    val itemsFlow = MutableStateFlow<List<LibraryItemEntity>>(emptyList())

    fun publish() {
        itemsFlow.value = itemsById.values.toList()
    }

    fun put(item: LibraryItemEntity) {
        itemsById[item.id] = item
        publish()
    }
}

open class FakeLibraryItemDao(
    val store: FakeLibraryItemStore = FakeLibraryItemStore(),
) : LibraryItemDao {
    override fun observeItems(segment: String?): Flow<List<LibraryItemEntity>> =
        store.itemsFlow.map { stored ->
            stored
                .filter { !it.deleted && (segment == null || it.segment == segment) }
                .sortedByDescending { it.createdAt }
        }

    override fun observeItemsInFolder(
        segment: String,
        folderId: String?,
    ): Flow<List<LibraryItemEntity>> =
        store.itemsFlow.map { stored ->
            stored
                .filter {
                    !it.deleted &&
                        it.segment == segment &&
                        ((folderId == null && it.folderId == null) || it.folderId == folderId)
                }.sortedByDescending { it.createdAt }
        }

    override fun observeDocgenItemsByChatId(chatId: ChatId): Flow<List<LibraryItemEntity>> =
        store.itemsFlow.map { stored ->
            stored
                .filter {
                    (it.sourceKind == "DOCGEN" || it.sourceKind == "CAC") && !it.deleted &&
                        (it.chatId == chatId || store.chatIdsByMessageId[it.messageId] == chatId)
                }.sortedBy { it.createdAt }
        }

    override fun observeDocgenItemsByMessageId(messageId: MessageId): Flow<List<LibraryItemEntity>> =
        store.itemsFlow.map { stored ->
            stored
                .filter { it.messageId == messageId && it.sourceKind == "DOCGEN" && !it.deleted }
                .sortedBy { it.createdAt }
        }

    override suspend fun getItemById(id: String): LibraryItemEntity? = store.itemsById[id]?.takeUnless { it.deleted }

    override suspend fun findBySessionAndContentHash(
        sessionId: String,
        contentHash: String,
    ): LibraryItemEntity? =
        store.itemsById.values.firstOrNull {
            !it.deleted && it.sessionId == sessionId && it.contentHash == contentHash
        }

    override suspend fun insertItem(item: LibraryItemEntity) {
        store.insertedItems += item
        store.put(item)
    }

    override suspend fun updateItem(item: LibraryItemEntity) {
        store.updatedItems += item
        store.put(item)
    }

    override suspend fun getAllActiveIdsBySegment(segment: String): List<String> =
        store.itemsById.values
            .filter { !it.deleted && it.segment == segment }
            .map { it.id }

    override suspend fun getAllActiveIdsBySegmentAndSource(
        segment: String,
        sourceKind: String,
    ): List<String> =
        store.itemsById.values
            .filter { !it.deleted && it.segment == segment && it.sourceKind == sourceKind }
            .map { it.id }
}

class FakeLibraryItemMutationDao(
    val store: FakeLibraryItemStore = FakeLibraryItemStore(),
) : LibraryItemMutationDao {
    override suspend fun updateFolderForItems(
        itemIds: List<String>,
        folderId: String?,
        timestamp: Long,
    ) {
        itemIds.forEach { id ->
            store.itemsById[id]?.let {
                store.put(it.copy(folderId = folderId, pendingSync = 1, updatedAt = timestamp))
            }
        }
    }

    override suspend fun clearFolderForItems(
        folderId: String,
        timestamp: Long,
    ) {
        store.itemsById.values
            .filter { it.folderId == folderId }
            .forEach { store.put(it.copy(folderId = null, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun setPinned(
        itemId: String,
        pinTarget: String,
        pinned: Boolean,
        timestamp: Long,
    ) {
        store.itemsById[itemId]?.let {
            val updated =
                when (pinTarget) {
                    "LIBRARY" -> it.copy(pinnedInLibrary = pinned, pendingSync = 1, updatedAt = timestamp)
                    "HISTORY" -> it.copy(pinnedToHistory = pinned, pendingSync = 1, updatedAt = timestamp)
                    else -> it
                }
            store.put(updated)
        }
    }

    override suspend fun updateLastOpenedAt(
        itemId: String,
        openedAt: Long,
        chatId: ChatId?,
        messageId: MessageId?,
        timestamp: Long,
    ) {
        store.itemsById[itemId]?.takeUnless { it.deleted }?.let {
            store.put(
                if (chatId == null) {
                    it.copy(lastOpenedAt = openedAt)
                } else {
                    it.copy(
                        lastOpenedAt = openedAt,
                        chatId = chatId,
                        messageId = messageId,
                        updatedAt = timestamp,
                    )
                },
            )
        }
    }

    override suspend fun updateTargetFormat(
        itemId: String,
        targetFormat: MimeType,
        mimeType: String,
        timestamp: Long,
    ) {
        store.itemsById[itemId]?.let {
            store.put(
                it.copy(
                    targetFormat = targetFormat,
                    mimeType = mimeType,
                    modifiedAt = timestamp,
                    pendingSync = 1,
                    updatedAt = timestamp,
                ),
            )
        }
    }

    override suspend fun softDeleteByIds(
        itemIds: List<String>,
        timestamp: Long,
    ) {
        itemIds.forEach { id ->
            store.itemsById[id]?.let {
                store.put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
            }
        }
    }

    override suspend fun softDeleteDocgenByMessageId(
        messageId: MessageId,
        timestamp: Long,
    ) {
        store.itemsById.values
            .filter { it.messageId == messageId && it.sourceKind == "DOCGEN" && !it.deleted }
            .forEach { store.put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun softDeleteDocgenByChatId(
        chatId: ChatId,
        timestamp: Long,
    ) {
        store.itemsById.values
            .filter {
                it.sourceKind == "DOCGEN" &&
                    !it.deleted &&
                    (it.chatId == chatId || store.chatIdsByMessageId[it.messageId] == chatId)
            }.forEach { store.put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun softDeleteAllBySourceKind(
        sourceKind: String,
        timestamp: Long,
    ) {
        store.itemsById.values
            .filter { it.sourceKind == sourceKind && !it.deleted }
            .forEach { store.put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        var removed = false
        ids.forEach { id ->
            if (store.itemsById[id]?.deleted == true) {
                store.itemsById.remove(id)
                removed = true
            }
        }
        if (removed) store.publish()
    }
}


/** In-memory [LibraryItemStateDao] fake (ENC-1088) mirroring the Room queries. */
class FakeLibraryItemStateDao : LibraryItemStateDao {
    val statesByItemId: MutableMap<String, LibraryItemStateEntity> = mutableMapOf()

    override suspend fun getStateByItemId(itemId: String): LibraryItemStateEntity? =
        statesByItemId[itemId]?.takeIf { it.deleted == 0 }

    override suspend fun getStateIncludingDeleted(itemId: String): LibraryItemStateEntity? = statesByItemId[itemId]

    override suspend fun claimPendingStates() {
        statesByItemId.values
            .filter { it.pendingSync == 1 }
            .forEach { statesByItemId[it.itemId] = it.copy(syncStatus = "CLAIMED") }
    }

    override suspend fun getClaimedStates(): List<LibraryItemStateEntity> =
        statesByItemId.values.filter { it.syncStatus == "CLAIMED" }

    override suspend fun markStateSynced(
        itemId: String,
        claimedUpdatedAt: Long,
    ) {
        val current = statesByItemId[itemId]
        if (current != null && current.syncStatus == "CLAIMED" && current.updatedAt == claimedUpdatedAt) {
            statesByItemId[itemId] = current.copy(pendingSync = 0, syncStatus = "SYNCED")
        }
    }

    override suspend fun softDeleteStatesForItems(
        itemIds: List<String>,
        timestamp: Long,
    ) {
        itemIds.forEach { itemId ->
            statesByItemId[itemId]?.let {
                statesByItemId[itemId] =
                    it.copy(deleted = 1, pendingSync = 1, syncStatus = "LOCAL_ONLY", updatedAt = timestamp)
            }
        }
    }

    override suspend fun updateStateIfNewer(
        itemId: String,
        stateJson: String?,
        updatedAt: Long,
        deleted: Int,
        pendingSync: Int,
    ): Int {
        val existing = statesByItemId[itemId] ?: return 0
        if (updatedAt < existing.updatedAt) return 0
        statesByItemId[itemId] =
            existing.copy(
                stateJson = stateJson,
                updatedAt = updatedAt,
                pendingSync = pendingSync,
                syncStatus = if (pendingSync == 1) "LOCAL_ONLY" else "SYNCED",
                deleted = deleted,
            )
        return 1
    }

    override suspend fun insertStateIfAbsent(entity: LibraryItemStateEntity): Long {
        if (entity.itemId in statesByItemId) return -1L
        statesByItemId[entity.itemId] = entity
        return 1L
    }

    override suspend fun hardDeleteStatesForItems(itemIds: List<String>) {
        itemIds.forEach { itemId -> statesByItemId.remove(itemId) }
    }
}

class FakeLibraryItemSyncDao(
    val store: FakeLibraryItemStore = FakeLibraryItemStore(),
) : LibraryItemSyncDao {
    override suspend fun claimPendingBySegment(segment: String) {
        store.itemsById.values
            .filter { it.pendingSync == 1 && it.segment == segment }
            .forEach { store.put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSyncBySegment(segment: String): List<LibraryItemEntity> =
        if (store.itemsById.isEmpty()) {
            store.claimedForSyncResult.filter { it.segment == segment }
        } else {
            store.itemsById.values.filter { it.pendingSync == 2 && it.segment == segment }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            store.itemsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { store.put(it.copy(pendingSync = 0)) }
        }
    }

    override suspend fun getAllBySyncStatus(syncStatus: String): List<LibraryItemEntity> =
        store.itemsById.values.filter { it.syncStatus == syncStatus && !it.deleted }

    override suspend fun getUploadedWithPreviewMissingRemote(): List<LibraryItemEntity> =
        store.itemsById.values.filter {
            it.syncStatus == "UPLOADED" && !it.deleted && it.previewUri != null && it.remotePreviewUrl == null
        }

    override suspend fun getAllPendingDeletions(): List<LibraryItemEntity> =
        store.itemsById.values.filter {
            it.deleted && it.syncStatus != "DELETED" && it.syncStatus != "LOCAL_ONLY"
        }

    override suspend fun markCloudDeleted(id: String) {
        store.itemsById[id]?.let { store.put(it.copy(syncStatus = "DELETED")) }
    }

    override suspend fun updateStagingUrl(
        id: String,
        url: String?,
    ) {
        store.itemsById[id]?.let { store.put(it.copy(stagingRemoteUrl = url)) }
    }

    override suspend fun markUploaded(
        id: String,
        remoteUrl: String,
        updatedAt: Long,
        remotePreviewUrl: String?,
    ) {
        store.itemsById[id]?.let {
            store.put(
                it.copy(
                    remoteUrl = remoteUrl,
                    remotePreviewUrl = remotePreviewUrl ?: it.remotePreviewUrl,
                    stagingRemoteUrl = null,
                    syncStatus = "UPLOADED",
                    pendingSync = 1,
                    updatedAt = updatedAt,
                ),
            )
        }
    }

    override suspend fun markPreviewUploaded(
        id: String,
        remotePreviewUrl: String,
        updatedAt: Long,
    ) {
        store.itemsById[id]?.let {
            store.put(it.copy(remotePreviewUrl = remotePreviewUrl, pendingSync = 1, updatedAt = updatedAt))
        }
    }

    override suspend fun updateLocalUri(
        id: String,
        localUri: String,
    ) {
        store.itemsById[id]?.let { store.put(it.copy(localUri = localUri)) }
    }

    override suspend fun updatePreviewUri(
        id: String,
        previewUri: String,
        updatedAt: Long,
    ) {
        store.itemsById[id]?.let { store.put(it.copy(previewUri = previewUri, updatedAt = updatedAt)) }
    }

    override suspend fun updateExtractedText(
        id: String,
        extractedText: String,
        updatedAt: Long,
    ) {
        store.itemsById[id]?.let { store.put(it.copy(extractedText = extractedText, pendingSync = 1, updatedAt = updatedAt)) }
    }

    override suspend fun markUploadFailed(
        id: String,
        updatedAt: Long,
    ) {
        store.itemsById[id]?.let { store.put(it.copy(syncStatus = "FAILED", updatedAt = updatedAt)) }
    }
}

class FakeArtifactBlockEmbeddingDao : ArtifactBlockEmbeddingDao {
    val deleteBlockEmbeddingQueries = mutableListOf<androidx.sqlite.db.SupportSQLiteQuery>()
    val insertBlockEmbeddingQueries = mutableListOf<androidx.sqlite.db.SupportSQLiteQuery>()
    val searchSimilarBlocksQueries = mutableListOf<androidx.sqlite.db.SupportSQLiteQuery>()
    var searchSimilarBlocksResult: List<String> = emptyList()

    override suspend fun deleteBlockEmbedding(query: androidx.sqlite.db.SupportSQLiteQuery): Int {
        deleteBlockEmbeddingQueries += query
        return 0
    }

    override suspend fun insertBlockEmbedding(query: androidx.sqlite.db.SupportSQLiteQuery): Long {
        insertBlockEmbeddingQueries += query
        return 0L
    }

    override suspend fun searchSimilarBlocks(query: androidx.sqlite.db.SupportSQLiteQuery): List<String> {
        searchSimilarBlocksQueries += query
        return searchSimilarBlocksResult
    }
}

class FakeEmbeddingDao : EmbeddingDao {
    val embeddingsByMessageId = LinkedHashMap<String, EmbeddingEntity>()

    override suspend fun searchSimilarMessages(query: androidx.sqlite.db.SupportSQLiteQuery): List<String> = emptyList()

    override suspend fun searchMemoryEmbeddingMatches(query: androidx.sqlite.db.SupportSQLiteQuery): List<MemoryEmbeddingMatch> =
        emptyList()

    override suspend fun insertEmbedding(query: androidx.sqlite.db.SupportSQLiteQuery): Long = 0L

    override suspend fun getEmbeddingMetadata(messageId: String): EmbeddingEntity? = embeddingsByMessageId[messageId]

    override suspend fun insertEmbeddingMetadata(entity: EmbeddingEntity) {
        embeddingsByMessageId[entity.messageId] = entity
    }

    override suspend fun deleteEmbeddingMetadata(messageId: String) {
        embeddingsByMessageId.remove(messageId)
    }
}

class FakeLocalModelConfigurationsDao : LocalModelConfigurationsDao {
    var claimedForSyncResult: List<LocalModelConfigurationEntity> = emptyList()

    val configurationsById = LinkedHashMap<LocalModelConfigurationId, LocalModelConfigurationEntity>()
    private val configurationsFlow = MutableStateFlow<List<LocalModelConfigurationEntity>>(emptyList())

    private fun publish() {
        configurationsFlow.value = configurationsById.values.toList()
    }

    private fun put(entity: LocalModelConfigurationEntity) {
        configurationsById[entity.id] = entity
        publish()
    }

    override suspend fun getAllForAsset(localModelId: LocalModelId): List<LocalModelConfigurationEntity> =
        configurationsById.values.filter { it.localModelId == localModelId && !it.deleted }

    override suspend fun getById(id: LocalModelConfigurationId): LocalModelConfigurationEntity? =
        configurationsById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: LocalModelConfigurationId): Boolean = configurationsById.containsKey(id)

    override suspend fun getByModelIdAndName(
        localModelId: LocalModelId,
        displayName: String,
    ): LocalModelConfigurationEntity? =
        configurationsById.values.firstOrNull {
            it.localModelId == localModelId && it.displayName == displayName && !it.deleted
        }

    override suspend fun upsert(entity: LocalModelConfigurationEntity) = put(entity)

    override suspend fun softDeleteById(
        id: LocalModelConfigurationId,
        timestamp: Long,
    ) {
        configurationsById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<LocalModelConfigurationId>) {
        ids.forEach { id ->
            if (configurationsById[id]?.deleted == true) configurationsById.remove(id)
        }
        publish()
    }

    override suspend fun deleteAllForAsset(
        localModelId: LocalModelId,
        timestamp: Long,
    ) {
        configurationsById.values
            .filter { it.localModelId == localModelId }
            .forEach { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun claimPending() {
        configurationsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<LocalModelConfigurationEntity> =
        if (configurationsById.isEmpty()) {
            claimedForSyncResult
        } else {
            configurationsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<LocalModelConfigurationId>) {
        ids.forEach { id ->
            configurationsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }

    /** Active (non-deleted) configurations, for cross-DAO EXISTS checks in [FakeLocalModelsDao]. */
    fun activeConfigurations(): List<LocalModelConfigurationEntity> = configurationsFlow.value.filter { !it.deleted }
}

class FakeLocalModelsDao : LocalModelsDao {
    var claimedForSyncResult: List<LocalModelEntity> = emptyList()

    /**
     * Configurations backing the EXISTS subqueries in [getAllActive] /
     * [getSoftDeletedModels]. Tests may set this directly or via [linkConfigurations].
     */
    var configurations: List<LocalModelConfigurationEntity> = emptyList()

    fun linkConfigurations(configurationsDao: FakeLocalModelConfigurationsDao) {
        configurations = configurationsDao.activeConfigurations()
    }

    val modelsById = LinkedHashMap<LocalModelId, LocalModelEntity>()
    private val modelsFlow = MutableStateFlow<List<LocalModelEntity>>(emptyList())

    private fun publish() {
        modelsFlow.value = modelsById.values.toList()
    }

    private fun put(entity: LocalModelEntity) {
        modelsById[entity.id] = entity
        publish()
    }

    private fun hasActiveConfiguration(modelId: LocalModelId): Boolean = configurations.any { it.localModelId == modelId && !it.deleted }

    override suspend fun getById(id: LocalModelId): LocalModelEntity? = modelsById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: LocalModelId): Boolean = modelsById.containsKey(id)

    override suspend fun getBySha256(sha256: String): LocalModelEntity? =
        modelsById.values.firstOrNull { it.sha256 == sha256 && !it.deleted }

    override suspend fun getAll(): List<LocalModelEntity> = modelsById.values.filter { !it.deleted }

    override suspend fun getAllActive(): List<LocalModelEntity> = modelsById.values.filter { !it.deleted && hasActiveConfiguration(it.id) }

    override fun observeAllActive(): Flow<List<LocalModelEntity>> =
        modelsFlow.map { models ->
            models.filter { !it.deleted && hasActiveConfiguration(it.id) }
        }

    override suspend fun getSoftDeletedModels(): List<LocalModelEntity> =
        modelsById.values.filter { !it.deleted && !hasActiveConfiguration(it.id) }

    override suspend fun upsert(entity: LocalModelEntity): Long {
        put(entity)
        return 1L
    }

    override suspend fun softDeleteById(
        id: LocalModelId,
        timestamp: Long,
    ) {
        modelsById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<LocalModelId>) {
        ids.forEach { id ->
            if (modelsById[id]?.deleted == true) modelsById.remove(id)
        }
        publish()
    }

    override suspend fun claimPending() {
        modelsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<LocalModelEntity> =
        if (modelsById.isEmpty()) {
            claimedForSyncResult
        } else {
            modelsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<LocalModelId>) {
        ids.forEach { id ->
            modelsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeMemoriesDao : MemoriesDao {
    var claimedForSyncResult: List<MemoriesEntity> = emptyList()

    val memoriesById = LinkedHashMap<String, MemoriesEntity>()
    private val memoriesFlow = MutableStateFlow<List<MemoriesEntity>>(emptyList())

    private fun publish() {
        memoriesFlow.value = memoriesById.values.toList()
    }

    private fun put(memory: MemoriesEntity) {
        memoriesById[memory.id] = memory
        publish()
    }

    override suspend fun insertMemory(memory: MemoriesEntity) = put(memory)

    override suspend fun updateMemory(memory: MemoriesEntity) {
        if (memoriesById.containsKey(memory.id)) put(memory)
    }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        memoriesById[id]?.let { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (memoriesById[id]?.deleted == true) memoriesById.remove(id)
        }
        publish()
    }

    override suspend fun getMemoryById(id: String): MemoriesEntity? = memoriesById[id]?.takeUnless { it.deleted }

    override suspend fun getMemoriesByCategories(categories: List<MemoryCategory>): List<MemoriesEntity> =
        memoriesById.values.filter { !it.deleted && it.category in categories }

    override fun getAllMemoriesFlow(): Flow<List<MemoriesEntity>> =
        memoriesFlow.map { memories ->
            memories.filter { !it.deleted }.sortedByDescending { it.updatedAt }
        }

    override suspend fun searchMemoriesRaw(query: androidx.sqlite.db.SupportSQLiteQuery): List<MemoriesEntity> = emptyList()

    override suspend fun claimPending() {
        memoriesById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<MemoriesEntity> =
        if (memoriesById.isEmpty()) {
            claimedForSyncResult
        } else {
            memoriesById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            memoriesById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }

    override suspend fun getAllIds(): List<String> = memoriesById.values.filter { !it.deleted }.map { it.id }
}

class FakeMessageFileDao : MessageFileDao {
    var claimedForSyncResult: List<MessageFileEntity> = emptyList()

    /** Message-to-chat linkage for the `softDeleteByChatId` subquery. */
    val chatIdsByMessageId = mutableMapOf<MessageId, ChatId>()

    val filesById = LinkedHashMap<String, MessageFileEntity>()

    private fun put(file: MessageFileEntity) {
        filesById[file.id] = file
    }

    override suspend fun insert(entity: MessageFileEntity) = put(entity)

    override suspend fun getById(id: String): MessageFileEntity? = filesById[id]?.takeUnless { it.deleted }

    override suspend fun getByIdIncludingDeleted(id: String): MessageFileEntity? = filesById[id]

    override suspend fun getByMessageId(messageId: MessageId): List<MessageFileEntity> =
        filesById.values.filter { it.messageId == messageId.value && !it.deleted }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        filesById[id]?.let {
            put(
                it.copy(deleted = true, syncStatus = "PENDING_UPLOAD", updatedAt = timestamp),
            )
        }
    }

    override suspend fun getPendingUploads(): List<MessageFileEntity> =
        filesById.values.filter { it.syncStatus == "PENDING_UPLOAD" && !it.deleted }

    override suspend fun getPendingDeletions(): List<MessageFileEntity> =
        filesById.values.filter { it.deleted && it.syncStatus != "DELETED" }

    override suspend fun markCloudDeleted(
        id: String,
        timestamp: Long,
    ) {
        filesById[id]?.let { put(it.copy(syncStatus = "DELETED", updatedAt = timestamp)) }
    }

    override suspend fun updateStatus(
        id: String,
        status: String,
        timestamp: Long,
    ) {
        filesById[id]?.let { put(it.copy(syncStatus = status, updatedAt = timestamp)) }
    }

    override suspend fun updateStagingUrl(
        id: String,
        url: String?,
    ) {
        filesById[id]?.let { put(it.copy(stagingRemoteUrl = url)) }
    }

    override suspend fun markUploaded(
        id: String,
        remoteUrl: String,
        timestamp: Long,
    ) {
        filesById[id]?.let {
            put(
                it.copy(
                    syncStatus = "UPLOADED",
                    remoteUrl = remoteUrl,
                    stagingRemoteUrl = null,
                    pendingSync = 1,
                    updatedAt = timestamp,
                ),
            )
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (filesById[id]?.deleted == true) filesById.remove(id)
        }
    }

    override suspend fun softDeleteByMessageId(
        messageId: MessageId,
        timestamp: Long,
    ) {
        filesById.values
            .filter { it.messageId == messageId.value && !it.deleted }
            .forEach {
                put(it.copy(deleted = true, syncStatus = "PENDING_UPLOAD", updatedAt = timestamp))
            }
    }

    override suspend fun softDeleteByChatId(
        chatId: ChatId,
        timestamp: Long,
    ) {
        filesById.values
            .filter {
                !it.deleted && chatIdsByMessageId[MessageId(it.messageId)] == chatId
            }.forEach {
                put(it.copy(deleted = true, syncStatus = "PENDING_UPLOAD", updatedAt = timestamp))
            }
    }

    override suspend fun claimPending() {
        filesById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<MessageFileEntity> =
        if (filesById.isEmpty()) {
            claimedForSyncResult
        } else {
            filesById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            filesById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeMessageVisionAnalysisDao : MessageVisionAnalysisDao {
    var claimedForSyncResult: List<MessageVisionAnalysisEntity> = emptyList()

    val analysesById = LinkedHashMap<String, MessageVisionAnalysisEntity>()

    private fun put(entity: MessageVisionAnalysisEntity) {
        analysesById[entity.id] = entity
    }

    override suspend fun upsert(entity: MessageVisionAnalysisEntity) = put(entity)

    override suspend fun getById(id: String): MessageVisionAnalysisEntity? = analysesById[id]?.takeUnless { it.deleted }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        analysesById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (analysesById[id]?.deleted == true) analysesById.remove(id)
        }
    }

    override suspend fun getByUserMessageIds(userMessageIds: List<MessageId>): List<MessageVisionAnalysisEntity> =
        analysesById.values
            .filter { !it.deleted && it.userMessageId in userMessageIds }
            .sortedBy { it.createdAt }

    override suspend fun claimPending() {
        analysesById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<MessageVisionAnalysisEntity> =
        if (analysesById.isEmpty()) {
            claimedForSyncResult
        } else {
            analysesById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            analysesById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeLibraryFolderDao : LibraryFolderDao {
    var claimedForSyncResult: List<LibraryFolderEntity> = emptyList()

    val foldersById = LinkedHashMap<String, LibraryFolderEntity>()
    private val foldersFlow = MutableStateFlow<List<LibraryFolderEntity>>(emptyList())

    private fun publish() {
        foldersFlow.value = foldersById.values.toList()
    }

    private fun put(folder: LibraryFolderEntity) {
        foldersById[folder.id] = folder
        publish()
    }

    override fun observeFolders(segment: String?): Flow<List<LibraryFolderEntity>> =
        foldersFlow.map { folders ->
            folders.filter { !it.deleted && (segment == null || it.segment == segment) }.sortedBy { it.name }
        }

    override suspend fun getFolderById(id: String): LibraryFolderEntity? = foldersById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: String): Boolean = foldersById.containsKey(id)

    override suspend fun upsertFolder(
        id: String,
        name: String,
        segment: String,
        createdAt: Long,
        updatedAt: Long,
        pendingSync: Int,
        deleted: Boolean,
    ) {
        val existing = foldersById[id]
        val next =
            existing?.copy(
                name = name,
                segment = segment,
                updatedAt = updatedAt,
                pendingSync = pendingSync,
                deleted = deleted,
            ) ?: LibraryFolderEntity(
                id = id,
                name = name,
                segment = segment,
                createdAt = createdAt,
                updatedAt = updatedAt,
                pendingSync = pendingSync,
                deleted = deleted,
            )
        put(next)
    }

    override suspend fun updateFolderName(
        id: String,
        name: String,
        timestamp: Long,
    ): Int {
        val existing = foldersById[id]?.takeUnless { it.deleted } ?: return 0
        put(existing.copy(name = name, pendingSync = 1, updatedAt = timestamp))
        return 1
    }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        foldersById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (foldersById[id]?.deleted == true) foldersById.remove(id)
        }
        publish()
    }

    override suspend fun claimPendingAll() {
        foldersById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSyncAll(): List<LibraryFolderEntity> =
        if (foldersById.isEmpty()) {
            claimedForSyncResult
        } else {
            foldersById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            foldersById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeTtsProviderDao : TtsProviderDao {
    var claimedForSyncResult: List<TtsProviderEntity> = emptyList()

    val providersById = LinkedHashMap<String, TtsProviderEntity>()
    private val providersFlow = MutableStateFlow<List<TtsProviderEntity>>(emptyList())

    private fun publish() {
        providersFlow.value = providersById.values.toList()
    }

    private fun put(entity: TtsProviderEntity) {
        providersById[entity.id] = entity
        publish()
    }

    override fun getTtsProviders(): Flow<List<TtsProviderEntity>> = providersFlow.map { providers -> providers.filter { !it.deleted } }

    override suspend fun getTtsProvidersSync(): List<TtsProviderEntity> = providersById.values.filter { !it.deleted }

    override suspend fun getTtsProvider(id: String): TtsProviderEntity? = providersById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: String): Boolean = providersById.containsKey(id)

    override suspend fun upsertTtsProvider(entity: TtsProviderEntity) = put(entity)

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        providersById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (providersById[id]?.deleted == true) providersById.remove(id)
        }
        publish()
    }

    override suspend fun claimPending() {
        providersById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<TtsProviderEntity> =
        if (providersById.isEmpty()) {
            claimedForSyncResult
        } else {
            providersById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            providersById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeLiveVoiceProviderDao : LiveVoiceProviderDao {
    var claimedForSyncResult: List<LiveVoiceProviderEntity> = emptyList()

    val providersById = LinkedHashMap<String, LiveVoiceProviderEntity>()
    private val providersFlow = MutableStateFlow<List<LiveVoiceProviderEntity>>(emptyList())

    private fun publish() {
        providersFlow.value = providersById.values.toList()
    }

    private fun put(entity: LiveVoiceProviderEntity) {
        providersById[entity.id] = entity
        publish()
    }

    override fun getLiveVoiceProviders(): Flow<List<LiveVoiceProviderEntity>> =
        providersFlow.map { providers -> providers.filter { !it.deleted } }

    override suspend fun getLiveVoiceProvidersSync(): List<LiveVoiceProviderEntity> = providersById.values.filter { !it.deleted }

    override suspend fun getLiveVoiceProvider(id: String): LiveVoiceProviderEntity? = providersById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: String): Boolean = providersById.containsKey(id)

    override suspend fun upsertLiveVoiceProvider(entity: LiveVoiceProviderEntity) = put(entity)

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        providersById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (providersById[id]?.deleted == true) providersById.remove(id)
        }
        publish()
    }

    override suspend fun claimPending() {
        providersById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<LiveVoiceProviderEntity> =
        if (providersById.isEmpty()) {
            claimedForSyncResult
        } else {
            providersById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            providersById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeUtilityModelsDao : UtilityModelsDao {
    var claimedForSyncResult: List<UtilityModelEntity> = emptyList()

    val modelsById = LinkedHashMap<UtilityModelId, UtilityModelEntity>()
    private val modelsFlow = MutableStateFlow<List<UtilityModelEntity>>(emptyList())

    private fun publish() {
        modelsFlow.value = modelsById.values.toList()
    }

    private fun put(entity: UtilityModelEntity) {
        modelsById[entity.id] = entity
        publish()
    }

    override suspend fun getById(id: UtilityModelId): UtilityModelEntity? = modelsById[id]?.takeUnless { it.deleted }

    override suspend fun getByUtilityType(utilityType: UtilityType): UtilityModelEntity? =
        modelsById.values.firstOrNull { it.utilityType == utilityType && !it.deleted }

    override suspend fun getBySha256(sha256: String): UtilityModelEntity? =
        modelsById.values.firstOrNull { it.sha256 == sha256 && !it.deleted }

    override suspend fun getAll(): List<UtilityModelEntity> = modelsById.values.filter { !it.deleted }

    override fun observeAllActive(): Flow<List<UtilityModelEntity>> = modelsFlow.map { models -> models.filter { !it.deleted } }

    override suspend fun upsert(entity: UtilityModelEntity): Long {
        put(entity)
        return 1L
    }

    override suspend fun softDeleteById(
        id: UtilityModelId,
        timestamp: Long,
    ) {
        modelsById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun claimPending() {
        modelsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<UtilityModelEntity> =
        if (modelsById.isEmpty()) {
            claimedForSyncResult
        } else {
            modelsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<UtilityModelId>) {
        ids.forEach { id ->
            modelsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeWebSearchSourceDao : WebSearchSourceDao {
    var claimedForSyncResult: List<WebSearchSourceEntity> = emptyList()

    /** Message-to-chat linkage for the `getByChatIdFlow` join. */
    val chatIdsByMessageId = mutableMapOf<MessageId, ChatId>()

    val sourcesById = LinkedHashMap<String, WebSearchSourceEntity>()
    private val sourcesFlow = MutableStateFlow<List<WebSearchSourceEntity>>(emptyList())

    private fun publish() {
        sourcesFlow.value = sourcesById.values.toList()
    }

    private fun put(entity: WebSearchSourceEntity) {
        sourcesById[entity.id] = entity
        publish()
    }

    override suspend fun insertAll(sources: List<WebSearchSourceEntity>) {
        sources.forEach(::put)
    }

    override suspend fun upsert(entity: WebSearchSourceEntity) = put(entity)

    override suspend fun getById(id: String): WebSearchSourceEntity? = sourcesById[id]?.takeUnless { it.deleted }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        sourcesById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (sourcesById[id]?.deleted == true) sourcesById.remove(id)
        }
        publish()
    }

    override suspend fun getByMessageId(messageId: MessageId): List<WebSearchSourceEntity> =
        sourcesById.values.filter { it.messageId == messageId && !it.deleted }

    override fun getByChatIdFlow(chatId: ChatId): Flow<List<WebSearchSourceEntity>> =
        sourcesFlow.map { sources ->
            sources.filter { !it.deleted && chatIdsByMessageId[it.messageId] == chatId }
        }

    override suspend fun markExtracted(
        url: String,
        timestamp: Long,
    ) {
        sourcesById.values
            .filter { it.url == url }
            .forEach { put(it.copy(extracted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun claimPending() {
        sourcesById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<WebSearchSourceEntity> =
        if (sourcesById.isEmpty()) {
            claimedForSyncResult
        } else {
            sourcesById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            sourcesById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeApiCredentialsDao : ApiCredentialsDao {
    var claimedForSyncResult: List<com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity> = emptyList()
    val markSyncedCalls = mutableListOf<List<ApiCredentialsId>>()

    val credentialsById = LinkedHashMap<ApiCredentialsId, com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity>()
    private val credentialsFlow =
        MutableStateFlow<List<com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity>>(emptyList())

    private fun publish() {
        credentialsFlow.value = credentialsById.values.toList()
    }

    private fun put(entity: com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity) {
        credentialsById[entity.id] = entity
        publish()
    }

    private fun activeSorted() =
        credentialsById.values
            .filter { !it.deleted }
            .sortedByDescending { it.updatedAt }

    override fun observeAll(): Flow<List<com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity>> =
        credentialsFlow.map { activeSorted() }

    override suspend fun getAll(): List<com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity> = activeSorted()

    override suspend fun getById(id: ApiCredentialsId): com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity? =
        credentialsById[id]?.takeUnless { it.deleted }

    override suspend fun getByIdIncludingDeleted(
        id: ApiCredentialsId,
    ): com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity? = credentialsById[id]

    override suspend fun getByCredentialAlias(
        credentialAlias: String,
    ): com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity? =
        credentialsById.values.firstOrNull { it.credentialAlias == credentialAlias && !it.deleted }

    override suspend fun getAllCredentialAliases(): List<String> = credentialsById.values.map { it.credentialAlias }

    override suspend fun releaseDeletedIdentityLocks(credentialAlias: String) {
        credentialsById.values
            .filter { entity -> entity.deleted && entity.credentialAlias == credentialAlias }
            .forEach { entity ->
                put(
                    entity.copy(
                        credentialAlias = "deleted-${entity.id.value}-${entity.credentialAlias}",
                    ),
                )
            }
    }

    override suspend fun insert(entity: com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity): Long {
        put(entity)
        return 1L
    }

    override suspend fun update(entity: com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity) {
        if (credentialsById.containsKey(entity.id)) put(entity)
    }

    override suspend fun upsert(entity: com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity): Long {
        put(entity)
        return 1L
    }

    override suspend fun softDeleteById(
        id: ApiCredentialsId,
        timestamp: Long,
    ) {
        credentialsById[id]?.let { entity ->
            put(
                entity.copy(
                    deleted = true,
                    pendingSync = 1,
                    updatedAt = timestamp,
                    credentialAlias = "deleted-${entity.id.value}-${entity.credentialAlias}",
                ),
            )
        }
    }

    override suspend fun purgeDeleted(ids: List<ApiCredentialsId>) {
        ids.forEach { id ->
            if (credentialsById[id]?.deleted == true) credentialsById.remove(id)
        }
        publish()
    }

    override suspend fun claimPending() {
        credentialsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity> =
        if (credentialsById.isEmpty()) {
            claimedForSyncResult
        } else {
            credentialsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<ApiCredentialsId>) {
        markSyncedCalls += ids
        ids.forEach { id ->
            credentialsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeApiModelConfigurationsDao : ApiModelConfigurationsDao {
    var claimedForSyncResult: List<com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity> = emptyList()

    val configurationsById =
        LinkedHashMap<ApiModelConfigurationId, com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity>()
    private val configurationsFlow =
        MutableStateFlow<List<com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity>>(emptyList())

    private fun publish() {
        configurationsFlow.value = configurationsById.values.toList()
    }

    private fun put(entity: com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity) {
        configurationsById[entity.id] = entity
        publish()
    }

    override fun observeAll(): Flow<List<com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity>> =
        configurationsFlow.map { configurations -> configurations.filter { !it.deleted } }

    override suspend fun getAllForCredentials(
        credentialsId: ApiCredentialsId,
    ): List<com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity> =
        configurationsById.values.filter { it.apiCredentialsId == credentialsId && !it.deleted }

    override suspend fun getById(
        id: ApiModelConfigurationId,
    ): com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity? =
        configurationsById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: ApiModelConfigurationId): Boolean = configurationsById.containsKey(id)

    override suspend fun upsert(entity: com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity) = put(entity)

    override suspend fun softDeleteById(
        id: ApiModelConfigurationId,
        timestamp: Long,
    ) {
        configurationsById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<ApiModelConfigurationId>) {
        ids.forEach { id ->
            if (configurationsById[id]?.deleted == true) configurationsById.remove(id)
        }
        publish()
    }

    override suspend fun deleteAllForCredentials(
        credentialsId: ApiCredentialsId,
        timestamp: Long,
    ) {
        configurationsById.values
            .filter { it.apiCredentialsId == credentialsId }
            .forEach { put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp)) }
    }

    override suspend fun claimPending() {
        configurationsById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity> =
        if (configurationsById.isEmpty()) {
            claimedForSyncResult
        } else {
            configurationsById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<ApiModelConfigurationId>) {
        ids.forEach { id ->
            configurationsById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeDefaultModelsDao : DefaultModelsDao {
    var claimedForSyncResult: List<DefaultModelEntity> = emptyList()

    val defaultsByModelType = LinkedHashMap<ModelType, DefaultModelEntity>()
    private val defaultsFlow = MutableStateFlow<List<DefaultModelEntity>>(emptyList())

    private fun publish() {
        defaultsFlow.value = defaultsByModelType.values.toList()
    }

    private fun put(entity: DefaultModelEntity) {
        defaultsByModelType[entity.modelType] = entity
        publish()
    }

    override suspend fun getDefault(modelType: ModelType): DefaultModelEntity? = defaultsByModelType[modelType]?.takeUnless { it.deleted }

    override fun observeAll(): Flow<List<DefaultModelEntity>> = defaultsFlow.map { defaults -> defaults.filter { !it.deleted } }

    override fun observeAllWithDetails(): Flow<List<DefaultModelAssignmentView>> =
        defaultsFlow.map { defaults ->
            // Joined display fields stay null: the LEFT JOIN targets are other DAOs'
            // tables, which this fake does not own. Tests asserting joined names
            // belong on a real database (see DefaultModelRepositoryImplTest).
            defaults
                .filter { !it.deleted }
                .map { entity ->
                    DefaultModelAssignmentView(
                        modelType = entity.modelType,
                        localConfigId = entity.localConfigId,
                        apiConfigId = entity.apiConfigId,
                        localPresetName = null,
                        apiPresetName = null,
                        apiModelId = null,
                        localAssetName = null,
                        apiAssetName = null,
                        apiCredentialsId = null,
                        apiProviderName = null,
                        ttsProviderId = entity.ttsProviderId,
                        ttsAssetName = null,
                        ttsProviderName = null,
                        ttsVoiceName = null,
                        mediaProviderId = entity.mediaProviderId,
                        mediaAssetName = null,
                        mediaProviderName = null,
                        mediaModelName = null,
                        mediaCapability = null,
                        liveVoiceProviderId = entity.liveVoiceProviderId,
                        source = entity.source,
                        providedModelId = entity.providedModelId,
                    )
                }
        }

    override suspend fun getAll(): List<DefaultModelEntity> = defaultsByModelType.values.filter { !it.deleted }

    override suspend fun upsert(entity: DefaultModelEntity) = put(entity)

    override suspend fun softDeleteById(
        modelType: ModelType,
        timestamp: Long,
    ) {
        defaultsByModelType[modelType]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(modelTypes: List<ModelType>) {
        modelTypes.forEach { modelType ->
            if (defaultsByModelType[modelType]?.deleted == true) {
                defaultsByModelType.remove(modelType)
            }
        }
        publish()
    }

    override suspend fun claimPending() {
        defaultsByModelType.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<DefaultModelEntity> =
        if (defaultsByModelType.isEmpty()) {
            claimedForSyncResult
        } else {
            defaultsByModelType.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(modelTypes: List<ModelType>) {
        modelTypes.forEach { modelType ->
            defaultsByModelType[modelType]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

class FakeMediaProviderDao : MediaProviderDao {
    var observeAllResult: Flow<List<MediaProviderEntity>> = flowOf(emptyList())
    val upsertCalls = mutableListOf<MediaProviderEntity>()
    var claimedForSyncResult: List<MediaProviderEntity> = emptyList()

    val providersById = LinkedHashMap<String, MediaProviderEntity>()
    private val providersFlow = MutableStateFlow<List<MediaProviderEntity>>(emptyList())

    private fun publish() {
        providersFlow.value = providersById.values.toList()
    }

    private fun put(entity: MediaProviderEntity) {
        providersById[entity.id] = entity
        publish()
    }

    override suspend fun getMediaProvider(id: String): MediaProviderEntity? = providersById[id]?.takeUnless { it.deleted }

    override suspend fun existsByIdIncludingDeleted(id: String): Boolean = providersById.containsKey(id)

    override fun observeAllMediaProviders(): Flow<List<MediaProviderEntity>> =
        if (providersById.isEmpty()) {
            observeAllResult
        } else {
            providersFlow.map { providers ->
                providers
                    .filter { !it.deleted }
                    .sortedByDescending { it.updatedAt }
            }
        }

    override suspend fun upsert(entity: MediaProviderEntity) {
        upsertCalls += entity
        put(entity)
    }

    override suspend fun softDeleteById(
        id: String,
        timestamp: Long,
    ) {
        providersById[id]?.let {
            put(it.copy(deleted = true, pendingSync = 1, updatedAt = timestamp))
        }
    }

    override suspend fun purgeDeleted(ids: List<String>) {
        ids.forEach { id ->
            if (providersById[id]?.deleted == true) providersById.remove(id)
        }
        publish()
    }

    override suspend fun claimPending() {
        providersById.values
            .filter { it.pendingSync == 1 }
            .forEach { put(it.copy(pendingSync = 2)) }
    }

    override suspend fun getClaimedForSync(): List<MediaProviderEntity> =
        if (providersById.isEmpty()) {
            claimedForSyncResult
        } else {
            providersById.values.filter { it.pendingSync == 2 }
        }

    override suspend fun markSynced(ids: List<String>) {
        ids.forEach { id ->
            providersById[id]
                ?.takeIf { it.pendingSync == 2 }
                ?.let { put(it.copy(pendingSync = 0)) }
        }
    }
}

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
        timestamp: Long,
    ) {
        mutate(id) {
            it.copy(messageState = messageState, failureKind = failureKind, pendingSync = 1, updatedAt = timestamp)
        }
    }

    override suspend fun updateFailureKind(
        id: MessageId,
        failureKind: String?,
        timestamp: Long,
    ) {
        mutate(id) { it.copy(failureKind = failureKind, pendingSync = 1, updatedAt = timestamp) }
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

class FakeProfileCorpusDao : ProfileCorpusDao {
    var selectedConversationsResult: List<ProfileCorpusConversationEntity> = emptyList()
    val messagesForConversation = mutableMapOf<String, List<ProfileCorpusMessageEntity>>()
    val messagesPageResults = mutableMapOf<Triple<String, Int, Int>, List<ProfileCorpusMessageEntity>>()
    var searchSelectedResult: List<ProfileCorpusConversationEntity> = emptyList()
    val deleteMessagesForRunCalls = mutableListOf<String>()
    val deleteConversationsForRunCalls = mutableListOf<String>()

    val conversationsById = LinkedHashMap<String, ProfileCorpusConversationEntity>()
    val corpusMessagesById = LinkedHashMap<String, ProfileCorpusMessageEntity>()

    override suspend fun insertConversation(entity: ProfileCorpusConversationEntity) {
        conversationsById[entity.id] = entity
    }

    override suspend fun insertConversations(entities: List<ProfileCorpusConversationEntity>) {
        entities.forEach { conversationsById[it.id] = it }
    }

    override suspend fun insertMessages(entities: List<ProfileCorpusMessageEntity>) {
        entities.forEach { corpusMessagesById[it.id] = it }
    }

    override suspend fun getConversationsForRun(runId: String): List<ProfileCorpusConversationEntity> =
        conversationsById.values
            .filter { it.corpusRunId == runId }
            .sortedByDescending { it.createdAtMs }

    override suspend fun getSelectedConversations(runId: String): List<ProfileCorpusConversationEntity> =
        if (selectedConversationsResult.isNotEmpty()) {
            selectedConversationsResult
        } else {
            conversationsById.values
                .filter { it.corpusRunId == runId && it.selectedForAnalysis }
                .sortedWith(
                    compareByDescending<ProfileCorpusConversationEntity> { it.signalScore }
                        .thenByDescending { it.createdAtMs },
                )
        }

    override suspend fun getConversationById(id: String): ProfileCorpusConversationEntity? = conversationsById[id]

    override suspend fun getMessageById(id: String): ProfileCorpusMessageEntity? = corpusMessagesById[id]

    override suspend fun getMessagesForConversation(conversationId: String): List<ProfileCorpusMessageEntity> =
        if (messagesForConversation.containsKey(conversationId)) {
            messagesForConversation[conversationId] ?: emptyList()
        } else {
            corpusMessagesById.values
                .filter { it.conversationId == conversationId }
                .sortedBy { it.orderIndex }
        }

    override suspend fun getUserMessagesForRun(runId: String): List<ProfileCorpusMessageEntity> =
        corpusMessagesById.values
            .filter { it.corpusRunId == runId && it.role == "USER" }
            .sortedBy { it.orderIndex }

    override suspend fun getConversationCount(runId: String): Int = conversationsById.values.count { it.corpusRunId == runId }

    override suspend fun getTotalSelectedUserTokens(runId: String): Int? {
        val selected =
            conversationsById.values.filter { it.corpusRunId == runId && it.selectedForAnalysis }
        return if (selected.isEmpty()) null else selected.sumOf { it.userTokenCount }
    }

    override suspend fun updateConversation(entity: ProfileCorpusConversationEntity) {
        if (conversationsById.containsKey(entity.id)) {
            conversationsById[entity.id] = entity
        }
    }

    override suspend fun updateSignalScore(
        id: String,
        score: Float,
    ) {
        conversationsById[id]?.let { conversationsById[id] = it.copy(signalScore = score) }
    }

    override suspend fun updateClusterId(
        id: String,
        clusterId: Int,
    ) {
        conversationsById[id]?.let { conversationsById[id] = it.copy(clusterId = clusterId) }
    }

    override suspend fun updateSelected(
        id: String,
        selected: Boolean,
    ) {
        conversationsById[id]?.let { conversationsById[id] = it.copy(selectedForAnalysis = selected) }
    }

    override suspend fun deleteConversationsForRun(runId: String) {
        deleteConversationsForRunCalls += runId
        conversationsById.values
            .filter { it.corpusRunId == runId }
            .forEach { conversationsById.remove(it.id) }
    }

    override suspend fun deleteMessagesForRun(runId: String) {
        deleteMessagesForRunCalls += runId
        corpusMessagesById.values
            .filter { it.corpusRunId == runId }
            .forEach { corpusMessagesById.remove(it.id) }
    }

    override suspend fun searchSelectedConversations(
        runId: String,
        query: String,
        limit: Int,
    ): List<ProfileCorpusConversationEntity> {
        if (searchSelectedResult.isNotEmpty()) return searchSelectedResult
        val needle = query.trim('%')
        return conversationsById.values
            .filter { conversation ->
                conversation.corpusRunId == runId &&
                    conversation.selectedForAnalysis &&
                    (
                        conversation.title.contains(needle, ignoreCase = true) ||
                            corpusMessagesById.values.any { message ->
                                message.conversationId == conversation.id &&
                                    message.role == "USER" &&
                                    message.content.contains(needle, ignoreCase = true)
                            }
                    )
            }.sortedByDescending { it.signalScore }
            .take(limit)
    }

    override suspend fun getMessagesPage(
        conversationId: String,
        pageSize: Int,
        offset: Int,
    ): List<ProfileCorpusMessageEntity> =
        if (messagesPageResults.containsKey(Triple(conversationId, pageSize, offset))) {
            messagesPageResults[Triple(conversationId, pageSize, offset)] ?: emptyList()
        } else {
            corpusMessagesById.values
                .filter { it.conversationId == conversationId }
                .sortedBy { it.orderIndex }
                .drop(offset)
                .take(pageSize)
        }
}

class FakeProfileFindingsDao : ProfileFindingsDao {
    val insertCalls = mutableListOf<ProfileFindingsEntity>()
    var getAllResult: List<ProfileFindingsEntity> = emptyList()
    val getByCategoryResults = mutableMapOf<String, List<ProfileFindingsEntity>>()
    val getByCategoryCalls = mutableListOf<Pair<String, String>>()
    val deleteAllCalls = mutableListOf<String>()

    val findingsById = LinkedHashMap<String, ProfileFindingsEntity>()

    override suspend fun insert(entity: ProfileFindingsEntity): Long {
        insertCalls += entity
        findingsById[entity.id] = entity
        return 1L
    }

    override suspend fun getById(id: String): ProfileFindingsEntity? = findingsById[id]

    override suspend fun getAll(runId: String): List<ProfileFindingsEntity> =
        if (getAllResult.isNotEmpty()) {
            getAllResult
        } else {
            findingsById.values
                .filter { it.corpusRunId == runId }
                .sortedBy { it.createdAtMs }
        }

    override suspend fun getByCategory(
        runId: String,
        category: String,
    ): List<ProfileFindingsEntity> {
        getByCategoryCalls += runId to category
        // Programmed stub results win over stored rows (existing tests seed this way).
        getByCategoryResults[category]?.let { return it }
        return findingsById.values
            .filter { it.corpusRunId == runId && it.category == category }
            .sortedBy { it.createdAtMs }
    }

    override suspend fun deleteAll(runId: String) {
        deleteAllCalls += runId
        findingsById.values
            .filter { it.corpusRunId == runId }
            .forEach { findingsById.remove(it.id) }
    }
}

class FakeProfileAnalysisRunDao : ProfileAnalysisRunDao {
    var byRunIdResult: ProfileAnalysisRunEntity? = null
    val upsertCalls = mutableListOf<ProfileAnalysisRunEntity>()
    val deleteCalls = mutableListOf<String>()

    override suspend fun upsert(entity: ProfileAnalysisRunEntity) {
        upsertCalls += entity
    }

    override suspend fun getByRunId(runId: String): ProfileAnalysisRunEntity? = byRunIdResult

    override suspend fun delete(runId: String) {
        deleteCalls += runId
    }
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

class FakeMessageCommittedInferencePromptDao : MessageCommittedInferencePromptDao {
    val promptsByMessageId = LinkedHashMap<MessageId, MessageCommittedInferencePromptEntity>()

    override suspend fun insertOrUpdate(entity: MessageCommittedInferencePromptEntity) {
        promptsByMessageId[entity.messageId] = entity
    }

    override suspend fun getByMessageId(messageId: MessageId): MessageCommittedInferencePromptEntity? = promptsByMessageId[messageId]

    override suspend fun getByMessageIds(messageIds: List<MessageId>): List<MessageCommittedInferencePromptEntity> =
        messageIds.mapNotNull { promptsByMessageId[it] }

    override suspend fun deleteByMessageId(messageId: MessageId) {
        promptsByMessageId.remove(messageId)
    }
}

class FakeServerContentHashDao : com.browntowndev.enclave.core.infrastructure.data.local.ServerContentHashDao {
    /** When true, record/delete writes throw (ENC-1393 sidecar failure tests). */
    var failOnWrite: Boolean = false

    private fun failIfEnabled() {
        if (failOnWrite) throw IllegalStateException("fake server content hash dao write failure")
    }

    private val store =
        linkedMapOf<Triple<String, String, String>, com.browntowndev.enclave.core.infrastructure.data.local.ServerContentHashEntity>()

    override suspend fun getHash(
        collectionPath: String,
        entityId: String,
        field: String,
    ): String? = store[Triple(collectionPath, entityId, field)]?.contentHashSha3Hex

    override suspend fun getHashes(
        collectionPath: String,
        entityId: String,
    ): List<com.browntowndev.enclave.core.infrastructure.data.local.ServerContentHashEntity> =
        store.values.filter { it.collectionPath == collectionPath && it.entityId == entityId }

    override suspend fun upsert(entity: com.browntowndev.enclave.core.infrastructure.data.local.ServerContentHashEntity) {
        failIfEnabled()
        store[Triple(entity.collectionPath, entity.entityId, entity.field)] = entity
    }

    override suspend fun deleteByTarget(
        collectionPath: String,
        entityId: String,
        field: String,
    ): Int {
        failIfEnabled()
        return if (store.remove(Triple(collectionPath, entityId, field)) != null) 1 else 0
    }

    override suspend fun deleteByEntity(
        collectionPath: String,
        entityId: String,
    ): Int {
        failIfEnabled()
        val keys = store.keys.filter { it.first == collectionPath && it.second == entityId }
        keys.forEach { store.remove(it) }
        return keys.size
    }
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

/**
 * [EnclaveDatabase] subclass returning the hand-written DAO fakes, sharing one
 * [FakeMessageStore] across the message sub-DAOs. There is no SQLite backing:
 * the open helper is a fake whose `SupportSQLiteDatabase` proxy only tracks
 * transaction state, so `withTransaction {}` executes its block directly.
 * Real queries through the open helper throw.
 */
class FakeEnclaveDatabase : EnclaveDatabase() {
    val messageStore = FakeMessageStore()

    val libraryItemStore = FakeLibraryItemStore()

    private val fakeChatDao = FakeChatDao()
    private val fakeMessageQueryDao = FakeMessageQueryDao(messageStore)
    private val fakeMessageCommandDao = FakeMessageCommandDao(messageStore)
    private val fakeMessageSyncCommandDao = FakeMessageSyncCommandDao(messageStore)
    private val fakeChatSummaryDao = FakeChatSummaryDao()
    private val fakeLocalModelsDao = FakeLocalModelsDao()
    private val fakeLocalModelConfigurationsDao = FakeLocalModelConfigurationsDao()
    private val fakeApiModelConfigurationsDao = FakeApiModelConfigurationsDao()
    private val fakeApiCredentialsDao = FakeApiCredentialsDao()
    private val fakeDefaultModelsDao = FakeDefaultModelsDao()
    private val fakeWebSearchSourceDao = FakeWebSearchSourceDao()
    private val fakeMessageVisionAnalysisDao = FakeMessageVisionAnalysisDao()
    private val fakeEmbeddingDao = FakeEmbeddingDao()
    private val fakeTtsProviderDao = FakeTtsProviderDao()
    private val fakeLiveVoiceProviderDao = FakeLiveVoiceProviderDao()
    private val fakeMemoriesDao = FakeMemoriesDao()
    private val fakeMediaProviderDao = FakeMediaProviderDao()
    private val fakeLibraryFolderDao = FakeLibraryFolderDao()
    private val fakeLibraryItemDao = FakeLibraryItemDao(libraryItemStore)
    private val fakeLibraryItemMutationDao = FakeLibraryItemMutationDao(libraryItemStore)
    private val fakeLibraryItemSyncDao = FakeLibraryItemSyncDao(libraryItemStore)
    private val fakeLibraryItemStateDao = FakeLibraryItemStateDao()
    private val fakeArtifactBlockEmbeddingDao = FakeArtifactBlockEmbeddingDao()
    private val fakeMessageFileDao = FakeMessageFileDao()
    private val fakeMessageTranscriptSegmentDao = FakeMessageTranscriptSegmentDao()
    private val fakeSteerSegmentDao = FakeSteerSegmentDao(fakeMessageTranscriptSegmentDao)
    private val fakeCleanupDao = FakeCleanupDao()
    private val fakeUtilityModelsDao = FakeUtilityModelsDao()
    private val fakeMessageInferenceTelemetryDao = FakeMessageInferenceTelemetryDao()
    private val fakeFirestoreSyncPlaceholderDao = FakeFirestoreSyncPlaceholderDao()
    private val fakeMessageCommittedInferencePromptDao = FakeMessageCommittedInferencePromptDao()
    private val fakeTelemetryEventDao = FakeTelemetryEventDao()
    private val fakeProfileCorpusDao = FakeProfileCorpusDao()
    private val fakeProfileFindingsDao = FakeProfileFindingsDao()
    private val fakeProfileAnalysisRunDao = FakeProfileAnalysisRunDao()
    private val fakeCacChatBindingDao = FakeCacChatBindingDao()

    override fun chatDao(): ChatDao = fakeChatDao

    override fun messageQueryDao(): MessageQueryDao = fakeMessageQueryDao

    override fun messageCommandDao(): MessageCommandDao = fakeMessageCommandDao

    override fun messageSyncCommandDao(): MessageSyncCommandDao = fakeMessageSyncCommandDao

    override fun chatSummaryDao(): ChatSummaryDao = fakeChatSummaryDao

    override fun localModelsDao(): LocalModelsDao = fakeLocalModelsDao

    override fun localModelConfigurationsDao(): LocalModelConfigurationsDao = fakeLocalModelConfigurationsDao

    override fun apiModelConfigurationsDao(): ApiModelConfigurationsDao = fakeApiModelConfigurationsDao

    override fun apiCredentialsDao(): ApiCredentialsDao = fakeApiCredentialsDao

    override fun defaultModelsDao(): DefaultModelsDao = fakeDefaultModelsDao

    override fun webSearchSourceDao(): WebSearchSourceDao = fakeWebSearchSourceDao

    override fun messageVisionAnalysisDao(): MessageVisionAnalysisDao = fakeMessageVisionAnalysisDao

    override fun embeddingDao(): EmbeddingDao = fakeEmbeddingDao

    override fun ttsProviderDao(): TtsProviderDao = fakeTtsProviderDao

    override fun liveVoiceProviderDao(): LiveVoiceProviderDao = fakeLiveVoiceProviderDao

    override fun memoriesDao(): MemoriesDao = fakeMemoriesDao

    override fun mediaProviderDao(): MediaProviderDao = fakeMediaProviderDao

    override fun libraryFolderDao(): LibraryFolderDao = fakeLibraryFolderDao

    override fun libraryItemDao(): LibraryItemDao = fakeLibraryItemDao

    override fun libraryItemMutationDao(): LibraryItemMutationDao = fakeLibraryItemMutationDao

    override fun libraryItemSyncDao(): LibraryItemSyncDao = fakeLibraryItemSyncDao

    override fun libraryItemStateDao(): LibraryItemStateDao = fakeLibraryItemStateDao

    override fun artifactBlockEmbeddingDao(): ArtifactBlockEmbeddingDao = fakeArtifactBlockEmbeddingDao

    override fun messageFileDao(): MessageFileDao = fakeMessageFileDao

    override fun messageTranscriptSegmentDao(): MessageTranscriptSegmentDao = fakeMessageTranscriptSegmentDao

    override fun steerSegmentDao(): SteerSegmentDao = fakeSteerSegmentDao

    override fun cleanupDao(): CleanupDao = fakeCleanupDao

    override fun utilityModelsDao(): UtilityModelsDao = fakeUtilityModelsDao

    override fun messageInferenceTelemetryDao(): MessageInferenceTelemetryDao = fakeMessageInferenceTelemetryDao

    override fun firestoreSyncPlaceholderDao(): FirestoreSyncPlaceholderDao = fakeFirestoreSyncPlaceholderDao

    override fun messageCommittedInferencePromptDao(): MessageCommittedInferencePromptDao = fakeMessageCommittedInferencePromptDao

    override fun telemetryEventDao(): TelemetryEventDao = fakeTelemetryEventDao

    override fun profileCorpusDao(): ProfileCorpusDao = fakeProfileCorpusDao

    override fun profileFindingsDao(): ProfileFindingsDao = fakeProfileFindingsDao

    override fun profileAnalysisRunDao(): ProfileAnalysisRunDao = fakeProfileAnalysisRunDao

    override fun cacChatBindingDao(): CacChatBindingDao = fakeCacChatBindingDao

    val fakeServerContentHashDao = FakeServerContentHashDao()

    override fun serverContentHashDao(): com.browntowndev.enclave.core.infrastructure.data.local.ServerContentHashDao =
        fakeServerContentHashDao

    private val fakeOpenHelper = FakeSupportSQLiteOpenHelper()
    private val fakeInvalidationTracker = InvalidationTracker(this)

    override val openHelper: SupportSQLiteOpenHelper get() = fakeOpenHelper

    override val invalidationTracker: InvalidationTracker get() = fakeInvalidationTracker

    override val transactionExecutor: java.util.concurrent.Executor =
        java.util.concurrent.Executor { it.run() }

    @Suppress("DEPRECATION")
    override fun beginTransaction() = Unit

    @Suppress("DEPRECATION")
    override fun endTransaction() = Unit

    @Suppress("DEPRECATION")
    override fun setTransactionSuccessful() = Unit

    override fun createInvalidationTracker(): InvalidationTracker = fakeInvalidationTracker

    override fun createOpenHelper(config: DatabaseConfiguration): SupportSQLiteOpenHelper = FakeSupportSQLiteOpenHelper()

    override fun clearAllTables() = Unit
}

/** [SupportSQLiteOpenHelper] whose writable database only tracks transaction state. */
private class FakeSupportSQLiteOpenHelper : SupportSQLiteOpenHelper {
    private val fakeDatabase: androidx.sqlite.db.SupportSQLiteDatabase = fakeSupportSQLiteDatabase()

    override val writableDatabase: androidx.sqlite.db.SupportSQLiteDatabase get() = fakeDatabase

    override val readableDatabase: androidx.sqlite.db.SupportSQLiteDatabase get() = fakeDatabase

    override fun close() = Unit

    override fun setWriteAheadLoggingEnabled(enabled: Boolean) = Unit

    override val databaseName: String? get() = "fake-enclave-database"
}

/**
 * Proxy [androidx.sqlite.db.SupportSQLiteDatabase] supporting the transaction
 * calls `RoomDatabase.withTransaction` makes; any real query throws.
 */
private fun fakeSupportSQLiteDatabase(): androidx.sqlite.db.SupportSQLiteDatabase {
    var inTransaction = false
    val handler =
        java.lang.reflect.InvocationHandler { proxy, method, _ ->
            when (method.name) {
                "beginTransaction" -> {
                    inTransaction = true
                    null
                }
                "endTransaction" -> {
                    inTransaction = false
                    null
                }
                "setTransactionSuccessful" -> null
                "inTransaction" -> inTransaction
                "isOpen" -> true
                "isReadOnly" -> false
                "close" -> null
                "execSQL" -> null
                "query" ->
                    throw UnsupportedOperationException(
                        "FakeEnclaveDatabase has no SQLite backing for query",
                    )
                "equals" -> proxy === method
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "FakeSupportSQLiteDatabase"
                else ->
                    when (method.returnType) {
                        java.lang.Boolean.TYPE -> false
                        java.lang.Integer.TYPE -> 0
                        java.lang.Long.TYPE -> 0L
                        java.lang.Double.TYPE -> 0.0
                        java.lang.Float.TYPE -> 0f
                        else -> null
                    }
            }
        }
    return java.lang.reflect.Proxy.newProxyInstance(
        androidx.sqlite.db.SupportSQLiteDatabase::class.java.classLoader,
        arrayOf(androidx.sqlite.db.SupportSQLiteDatabase::class.java),
        handler,
    ) as androidx.sqlite.db.SupportSQLiteDatabase
}
