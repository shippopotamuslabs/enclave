@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (DocumentSnapshot), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemEntity
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemStateDao
import com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemSyncDao
import com.browntowndev.enclave.core.infrastructure.data.local.LiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.LocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.MediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.MemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.UtilityModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRepairer
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers.ChatSyncHandler
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers.StudioMediaSyncHandler
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.repository.testSensitiveSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.StaticSensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Test doubles that apply sync events through real entity handlers so data-source tests can
 * assert decrypted Room writes instead of only dispatcher forwarding.
 */
internal data class ChatHydrationApplierBundle(
    val applier: FirestoreSyncEventApplier,
    val sourceDocuments: SharedFakeSyncSourceDocumentStore,
    val stateStore: FirestoreSyncStateStore,
)

internal fun buildChatHydrationApplier(
    chatDao: ChatDao,
    cryptoManager: CryptoManagerPort,
    loggingPort: LoggingPort = FakeLoggingPort(),
    localEncryption: LocalDataEncryptionService = FakeLocalDataEncryptionService(),
    stateStore: FirestoreSyncStateStore = FirestoreSyncStateStore(),
): ChatHydrationApplierBundle {
    val sourceDocuments = SharedFakeSyncSourceDocumentStore()
    val syncContext =
        buildTestSyncContext(
            chatDao = chatDao,
            cryptoManager = cryptoManager,
            loggingPort = loggingPort,
            localEncryption = localEncryption,
        )
    val chatHandler = ChatSyncHandler(syncContext)
    val applier =
        FirestoreSyncEventApplier(
            sourceDocuments = sourceDocuments,
            localStore = HandlerBackedSyncLocalStore(chatHandler = chatHandler),
            stateStore = stateStore,
        )
    return ChatHydrationApplierBundle(applier, sourceDocuments, stateStore)
}

internal fun buildStudioMediaHydrationApplier(
    libraryItemDao: LibraryItemDao,
    cryptoManager: CryptoManagerPort,
    loggingPort: LoggingPort = FakeLoggingPort(),
    localEncryption: LocalDataEncryptionService = FakeLocalDataEncryptionService(),
): Pair<FirestoreSyncEventApplier, SharedFakeSyncSourceDocumentStore> {
    val sourceDocuments = SharedFakeSyncSourceDocumentStore()
    val syncContext =
        buildTestSyncContext(
            libraryItemDao = libraryItemDao,
            cryptoManager = cryptoManager,
            loggingPort = loggingPort,
            localEncryption = localEncryption,
        )
    val handler = StudioMediaSyncHandler(syncContext)
    val applier =
        FirestoreSyncEventApplier(
            sourceDocuments = sourceDocuments,
            localStore = HandlerBackedSyncLocalStore(studioMediaHandler = handler),
            stateStore = FirestoreSyncStateStore(),
        )
    return applier to sourceDocuments
}

internal class IntegrationApplyingDispatcher(
    private val applier: FirestoreSyncEventApplier,
    val sourceDocuments: SharedFakeSyncSourceDocumentStore,
) : FirestoreSyncEventDispatcher {
    override suspend fun apply(
        userId: String,
        event: FirestoreSyncEvent,
    ): FirestoreSyncEventApplier.ApplyResult = applier.apply(userId, event)
}

internal class SharedFakeSyncSourceDocumentStore : FirestoreSyncSourceDocumentStore {
    private val documents = mutableMapOf<String, Map<String, Any?>>()

    fun put(
        path: String,
        data: Map<String, Any?>,
    ) {
        documents[path] = data
    }

    override suspend fun getDocument(path: String): Map<String, Any?>? = documents[path]
}

internal fun buildTestSyncContext(
    chatDao: ChatDao = FakeChatDao(),
    libraryItemDao: LibraryItemDao = RecordingEventFeedLibraryItemDao(),
    libraryItemMutationDao: LibraryItemMutationDao = recordingDao<LibraryItemMutationDao>().dao,
    libraryItemSyncDao: LibraryItemSyncDao = recordingDao<LibraryItemSyncDao>().dao,
    libraryFolderDao: LibraryFolderDao = recordingDao<LibraryFolderDao>().dao,
    cryptoManager: CryptoManagerPort,
    loggingPort: LoggingPort,
    localEncryption: LocalDataEncryptionService,
): FirestoreSyncContext {
    val healer = testSensitiveSelfHealer(localEncryption, loggingPort)
    return FirestoreSyncDependencies(
        firestore = fakeFirestore(),
        daos =
            FirestoreSyncDaos.from(
                chatSyncDaos =
                    ChatSyncDaos(
                        chatDao = chatDao,
                        messageDao = FakeMessageDaoBundle(FakeEnclaveDatabase()).messageDao,
                        chatSummaryDao = FakeChatSummaryDao(),
                        messageFileDao = recordingDao<MessageFileDao>().dao,
                        messageVisionAnalysisDao = recordingDao<MessageVisionAnalysisDao>().dao,
                        messageTranscriptSegmentDao = FakeMessageTranscriptSegmentDao(),
                        messageInferenceTelemetryDao = FakeMessageInferenceTelemetryDao(),
                        webSearchSourceDao = recordingDao<WebSearchSourceDao>().dao,
                        embeddingDao = recordingDao<EmbeddingDao>().dao,
                        firestoreSyncPlaceholderDao = FakeFirestoreSyncPlaceholderDao(),
                    ),
                configSyncDaos =
                    ConfigSyncDaos(
                        memoriesDao = recordingDao<MemoriesDao>().dao,
                        ttsProviderDao = recordingDao<TtsProviderDao>().dao,
                        liveVoiceProviderDao = recordingDao<LiveVoiceProviderDao>().dao,
                        mediaProviderDao = recordingDao<MediaProviderDao>().dao,
                        apiModelConfigurationsDao = recordingDao<ApiModelConfigurationsDao>().dao,
                        localModelsDao = recordingDao<LocalModelsDao>().dao,
                        apiCredentialsDao = recordingDao<ApiCredentialsDao>().dao,
                        localModelConfigurationsDao = recordingDao<LocalModelConfigurationsDao>().dao,
                        defaultModelsDao = recordingDao<DefaultModelsDao>().dao,
                        utilityModelsDao = recordingDao<UtilityModelsDao>().dao,
                    ),
                studioSyncDaos =
                    StudioSyncDaos(
                        libraryItemDao = libraryItemDao,
                        libraryItemMutationDao = libraryItemMutationDao,
                        libraryItemSyncDao = libraryItemSyncDao,
                        libraryItemStateDao = recordingDao<LibraryItemStateDao>().dao,
                        libraryFolderDao = libraryFolderDao,
                    ),
            ),
        localEncryption = localEncryption,
        sensitiveSelfHealer = healer,
        firestoreSensitiveFieldRepairer =
            FirestoreSensitiveFieldRepairer(
                StaticSensitiveFieldCatalog(),
                healer,
            ),
        cryptoManager = cryptoManager,
        loggingPort = loggingPort,
        emitter =
            SyncExpectedFailureEmitter(
                EmitOperationOutcomeUseCase(FakeTelemetryEventPort()),
                FakeLoggingPort(),
                SystemClock(),
                CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            ),
        apiKeyManager = testApiKeyManager(),
        embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
        userIdProvider = { "alice" },
        purgeInProgress = AtomicBoolean(false),
    ).toContext()
}

internal class HandlerBackedSyncLocalStore(
    private val chatHandler: ChatSyncHandler? = null,
    private val studioMediaHandler: StudioMediaSyncHandler? = null,
) : FirestoreSyncLocalStore {
    override suspend fun upsert(
        collectionPath: String,
        entityId: String,
        data: Map<String, Any?>,
        eventDeviceId: String?,
    ): UpsertLocalOutcome {
        val snapshot = mockDocumentSnapshot(collectionPath, entityId, data)
        return when (collectionPath) {
            "chats" ->
                chatHandler?.fromFirestore(snapshot)?.let { entity ->
                    chatHandler.upsertLocal(entity, snapshot, overwrite = false)
                } ?: UpsertLocalOutcome.Applied
            "studio_gallery" ->
                studioMediaHandler?.let { handler ->
                    handler.fromFirestore(snapshot)?.let { entity ->
                        handler.upsertLocal(entity, snapshot, overwrite = true)
                    } ?: UpsertLocalOutcome.DecodeFailed("StudioMediaSyncHandler.fromFirestore returned null")
                } ?: UpsertLocalOutcome.Applied
            else -> UpsertLocalOutcome.Applied
        }
    }

    override suspend fun delete(
        collectionPath: String,
        entityId: String,
    ) = Unit

    override suspend fun <T> withTransaction(block: suspend () -> T): T = block()
}

private fun mockDocumentSnapshot(
    collectionPath: String,
    entityId: String,
    data: Map<String, Any?>,
): DocumentSnapshot {
    val parent = mockk<com.google.firebase.firestore.CollectionReference>(relaxed = true)
    every { parent.id } returns collectionPath
    val reference = mockk<com.google.firebase.firestore.DocumentReference>(relaxed = true)
    every { reference.parent } returns parent
    val snapshot = mockk<DocumentSnapshot>(relaxed = true)
    every { snapshot.id } returns entityId
    every { snapshot.reference } returns reference
    every { snapshot.exists() } returns true
    every { snapshot.data } returns data
    data.forEach { (field, value) ->
        when (value) {
            null -> every { snapshot.getString(field) } returns null
            is String -> every { snapshot.getString(field) } returns value
            is Long -> every { snapshot.getLong(field) } returns value
            is Boolean -> every { snapshot.getBoolean(field) } returns value
            is com.google.firebase.firestore.Blob ->
                every { snapshot.getBlob(field) } returns value
            else -> Unit
        }
    }
    return snapshot
}

internal fun encryptedChatSourcePayload(
    plaintextName: String,
    localEncryption: LocalDataEncryptionService = FakeLocalDataEncryptionService(),
    updatedAt: Long = 1700000001000L,
): Map<String, Any?> {
    val encryptedName =
        localEncryption.encryptString(
            plaintextName,
            byteArrayOf(),
        )
    return mapOf(
        "name" to encryptedName,
        "created_at" to 1700000000000L,
        "last_modified" to 1700000000000L,
        "pinned" to false,
        "updated_at" to updatedAt,
        "deleted" to false,
    )
}

/**
 * The recorded upserts of a [FakeChatDao] — the fake-era replacement for the
 * MockK capture stub. The fake's `getChatById` returns null for unseeded ids,
 * matching the stubbed behavior the capture helper used to install.
 */
internal fun captureChatUpserts(chatDao: ChatDao): MutableList<ChatEntity> {
    require(chatDao is FakeChatDao) {
        "captureChatUpserts requires a FakeChatDao so upserts are recorded, got ${chatDao::class.simpleName}"
    }
    return chatDao.upsertedChats
}

/** Recording in-memory [LibraryItemDao] fake scoped to event-feed hydration tests. */
internal class RecordingEventFeedLibraryItemDao : LibraryItemDao {
    val entities = linkedMapOf<String, LibraryItemEntity>()
    val insertCalls = mutableListOf<LibraryItemEntity>()

    override fun observeItems(segment: String?): Flow<List<LibraryItemEntity>> =
        flowOf(entities.values.filter { !it.deleted && (segment == null || it.segment == segment) })

    override fun observeItemsInFolder(
        segment: String,
        folderId: String?,
    ): Flow<List<LibraryItemEntity>> =
        flowOf(entities.values.filter { it.segment == segment && it.folderId == folderId && !it.deleted })

    override fun observeDocgenItemsByChatId(chatId: ChatId): Flow<List<LibraryItemEntity>> = flowOf(emptyList())

    override fun observeDocgenItemsByMessageId(messageId: MessageId): Flow<List<LibraryItemEntity>> =
        flowOf(entities.values.filter { it.messageId == messageId && it.sourceKind == "DOCGEN" && !it.deleted })

    override suspend fun getItemById(id: String): LibraryItemEntity? = entities[id]?.takeUnless { it.deleted }

    override suspend fun findBySessionAndContentHash(
        sessionId: String,
        contentHash: String,
    ): LibraryItemEntity? =
        entities.values.firstOrNull { it.sessionId == sessionId && it.contentHash == contentHash && !it.deleted }

    override suspend fun insertItem(item: LibraryItemEntity) {
        insertCalls += item
        entities[item.id] = item
    }

    override suspend fun updateItem(item: LibraryItemEntity) {
        entities[item.id] = item
    }

    override suspend fun getAllActiveIdsBySegment(segment: String): List<String> =
        entities.values
            .filter { it.segment == segment && !it.deleted }
            .map { it.id }

    override suspend fun getAllActiveIdsBySegmentAndSource(
        segment: String,
        sourceKind: String,
    ): List<String> =
        entities.values
            .filter { it.segment == segment && it.sourceKind == sourceKind && !it.deleted }
            .map { it.id }
}

/** The recorded inserts of [RecordingEventFeedLibraryItemDao]. */
internal fun captureStudioMediaUpserts(libraryItemDao: LibraryItemDao): MutableList<LibraryItemEntity> {
    require(libraryItemDao is RecordingEventFeedLibraryItemDao) {
        "captureStudioMediaUpserts requires a RecordingEventFeedLibraryItemDao so inserts are recorded, got ${libraryItemDao::class.simpleName}"
    }
    return libraryItemDao.insertCalls
}
