package com.browntowndev.enclave.core.infrastructure.data

import androidx.room.DatabaseConfiguration
import androidx.room.InvalidationTracker
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ArtifactBlockEmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryDao
import com.browntowndev.enclave.core.infrastructure.data.local.CleanupDao
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.FirestoreSyncPlaceholderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemSyncDao
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageCommittedInferencePromptDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileAnalysisRunDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileCorpusDao
import com.browntowndev.enclave.core.infrastructure.data.local.ProfileFindingsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ServerContentHashDao
import com.browntowndev.enclave.core.infrastructure.data.local.ServerContentHashEntity
import com.browntowndev.enclave.core.infrastructure.data.local.SteerSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.UtilityModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageCommandDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageQueryDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageSyncCommandDao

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

    override fun serverContentHashDao(): ServerContentHashDao = fakeServerContentHashDao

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

class FakeServerContentHashDao : ServerContentHashDao {
    /** When true, record/delete writes throw (ENC-1393 sidecar failure tests). */
    var failOnWrite: Boolean = false

    private fun failIfEnabled() {
        if (failOnWrite) throw IllegalStateException("fake server content hash dao write failure")
    }

    private val store = linkedMapOf<Triple<String, String, String>, ServerContentHashEntity>()

    override suspend fun getHash(
        collectionPath: String,
        entityId: String,
        field: String,
    ): String? = store[Triple(collectionPath, entityId, field)]?.contentHashSha3Hex

    override suspend fun getHashes(
        collectionPath: String,
        entityId: String,
    ): List<ServerContentHashEntity> =
        store.values.filter { it.collectionPath == collectionPath && it.entityId == entityId }

    override suspend fun upsert(entity: ServerContentHashEntity) {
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
