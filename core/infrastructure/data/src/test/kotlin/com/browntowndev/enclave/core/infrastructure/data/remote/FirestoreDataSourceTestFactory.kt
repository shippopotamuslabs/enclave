@file:Suppress("ForbiddenMockKInTests")
// MockK is used only for Firebase SDK classes (FirebaseFirestore / FirebaseFunctions) as inert constructor dummies inside hand-written fakes of owned collaborators (ENC-28).

package com.browntowndev.enclave.core.infrastructure.data.remote

import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.FakeApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.FakeApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.FakeApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.FakeChatDao
import com.browntowndev.enclave.core.infrastructure.data.FakeChatSummaryDao
import com.browntowndev.enclave.core.infrastructure.data.FakeCloudSyncTrigger
import com.browntowndev.enclave.core.infrastructure.data.FakeDefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.FakeEmbeddingDao
import com.browntowndev.enclave.core.infrastructure.data.FakeEnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.FakeFirestoreSyncPlaceholderDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLibraryFolderDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLibraryItemMutationDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLibraryItemStateDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLibraryItemStore
import com.browntowndev.enclave.core.infrastructure.data.FakeLibraryItemSyncDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLiveVoiceProviderDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLocalModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.FakeLocalModelsDao
import com.browntowndev.enclave.core.infrastructure.data.FakeMediaProviderDao
import com.browntowndev.enclave.core.infrastructure.data.FakeMemoriesDao
import com.browntowndev.enclave.core.infrastructure.data.FakeMessageDaos
import com.browntowndev.enclave.core.infrastructure.data.FakeMessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.FakeMessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.FakeMessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.FakeMessageVisionAnalysisDao
import com.browntowndev.enclave.core.infrastructure.data.FakeTtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.FakeUtilityModelsDao
import com.browntowndev.enclave.core.infrastructure.data.FakeWebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatSummaryDao
import com.browntowndev.enclave.core.infrastructure.data.local.DefaultModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.EmbeddingDao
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
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageFileDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageTranscriptSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageVisionAnalysisDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.UtilityModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.BackfillSyncFeedResult
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.ChatSyncDaos
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.ConfigSyncDaos
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncDaos
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncDocumentCache
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncEntityReconciler
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncEventApplier
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncEventDispatcher
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncEventFeedClient
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncFeedCallableClient
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncFeedIntegrityRecovery
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncFeedMetaClient
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncFeedStatus
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncLocalStore
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncPendingSyncLookup
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncStateStore
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.StudioSyncDaos
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testEmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.repository.SettingsRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.StaticSensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.sync.SearchToolSettingsSyncQueue
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.atomic.AtomicBoolean

/** No-op feed meta client: the feed is never initialized and no event ever arrives. */
internal class FakeFirestoreSyncFeedMetaClient(
    firestore: FirebaseFirestore,
) : FirestoreSyncFeedMetaClient(firestore) {
    var feedStatus: FirestoreSyncFeedStatus? = null
    var awaitSyncEventResult: Boolean = false

    override suspend fun readFeedStatus(userId: String): FirestoreSyncFeedStatus? = feedStatus

    override suspend fun awaitSyncEvent(
        userId: String,
        sequence: Long,
        attempts: Int,
        delayMillis: Long,
    ): Boolean = awaitSyncEventResult
}

/** No-op feed callable client: backfill calls report "nothing to do". */
internal class FakeFirestoreSyncFeedCallableClient :
    FirestoreSyncFeedCallableClient(mockk<FirebaseFunctions>(relaxed = true), FakeLoggingPort()) {
    var backfillResult: BackfillSyncFeedResult? = null
    var markInitializedResult: BackfillSyncFeedResult? = null

    override suspend fun backfillIfNeeded(userId: String): BackfillSyncFeedResult? = backfillResult

    override suspend fun markFeedInitializedIfNeeded(userId: String): BackfillSyncFeedResult? = markInitializedResult
}

/** No-op entity reconciler: reports zero upserts/tombstones applied. */
internal class FakeFirestoreSyncEntityReconciler(
    firestore: FirebaseFirestore,
    ctx: FirestoreSyncContext,
    loggingPort: LoggingPort,
) : FirestoreSyncEntityReconciler(
        firestore = firestore,
        ctx = ctx,
        adapterLookup = emptyMap(),
        localStore = NoOpFirestoreSyncLocalStore,
        pendingSyncLookup = FirestoreSyncPendingSyncLookup(FakeEnclaveDatabase()),
        loggingPort = loggingPort,
    ) {
    var reconcileResult: ReconcileResult = ReconcileResult(upsertsApplied = 0, tombstonesApplied = 0)
    var reconcileFailure: Throwable? = null
    val reconcileCalls = mutableListOf<String>()

    override suspend fun reconcileFromCloudEntitySources(userId: String): ReconcileResult {
        reconcileCalls += userId
        reconcileFailure?.let { throw it }
        return reconcileResult
    }
}

private object NoOpFirestoreSyncLocalStore : FirestoreSyncLocalStore {
    override suspend fun upsert(
        collectionPath: String,
        entityId: String,
        data: Map<String, Any?>,
        eventDeviceId: String?,
    ): UpsertLocalOutcome = UpsertLocalOutcome.Applied

    override suspend fun delete(
        collectionPath: String,
        entityId: String,
    ) = Unit

    override suspend fun <T> withTransaction(block: suspend () -> T): T = block()
}

/**
 * Document cache that never touches Firestore: prefetch is a no-op and every
 * document lookup misses. This preserves the previous relaxed-mock default,
 * which existed so cache prefetch in applyLiveEvents cannot trigger live
 * Firestore calls (and dangling Tasks.await coroutines) during tests.
 */
internal class FakeFirestoreSyncDocumentCache(
    firestore: FirebaseFirestore,
) : FirestoreSyncDocumentCache(firestore) {
    override suspend fun prefetch(
        userId: String,
        events: List<com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncEvent>,
    ) = Unit

    override suspend fun getDocument(path: String): Map<String, Any?>? = null

    override fun clear() = Unit
}

private fun defaultSettingsDataStore(): androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> =
    androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    ) { java.io.File.createTempFile("settings-", ".preferences_pb") }

@Suppress("LongParameterList")
internal fun createTestFirestoreDataSource(
    firestore: FirebaseFirestore,
    chatDao: ChatDao = FakeChatDao(),
    messageDao: MessageDao = FakeMessageDaos().dao,
    messageTranscriptSegmentDao: MessageTranscriptSegmentDao = FakeMessageTranscriptSegmentDao(),
    messageInferenceTelemetryDao: MessageInferenceTelemetryDao = FakeMessageInferenceTelemetryDao(),
    memoriesDao: MemoriesDao = FakeMemoriesDao(),
    webSearchSourceDao: WebSearchSourceDao = FakeWebSearchSourceDao(),
    ttsProviderDao: TtsProviderDao = FakeTtsProviderDao(),
    liveVoiceProviderDao: LiveVoiceProviderDao = FakeLiveVoiceProviderDao(),
    mediaProviderDao: MediaProviderDao = FakeMediaProviderDao(),
    apiModelConfigurationsDao: ApiModelConfigurationsDao = FakeApiModelConfigurationsDao(),
    localModelsDao: LocalModelsDao = FakeLocalModelsDao(),
    apiCredentialsDao: ApiCredentialsDao = FakeApiCredentialsDao(),
    localModelConfigurationsDao: LocalModelConfigurationsDao = FakeLocalModelConfigurationsDao(),
    defaultModelsDao: DefaultModelsDao = FakeDefaultModelsDao(),
    utilityModelsDao: UtilityModelsDao = FakeUtilityModelsDao(),
    libraryItemDao: LibraryItemDao = FakeLibraryItemDao(),
    libraryItemMutationDao: LibraryItemMutationDao =
        FakeLibraryItemMutationDao((libraryItemDao as? FakeLibraryItemDao)?.store ?: FakeLibraryItemStore()),
    libraryItemSyncDao: LibraryItemSyncDao =
        FakeLibraryItemSyncDao((libraryItemDao as? FakeLibraryItemDao)?.store ?: FakeLibraryItemStore()),
    libraryItemStateDao: LibraryItemStateDao = FakeLibraryItemStateDao(),
    libraryFolderDao: LibraryFolderDao = FakeLibraryFolderDao(),
    messageFileDao: MessageFileDao = FakeMessageFileDao(),
    messageVisionAnalysisDao: MessageVisionAnalysisDao = FakeMessageVisionAnalysisDao(),
    chatSummaryDao: ChatSummaryDao = FakeChatSummaryDao(),
    embeddingDao: EmbeddingDao = FakeEmbeddingDao(),
    firestoreSyncPlaceholderDao: FirestoreSyncPlaceholderDao = FakeFirestoreSyncPlaceholderDao(),
    apiKeyManager: ApiKeyManager = FakeApiKeyManager(),
    cryptoManager: CryptoManagerPort = FakeCryptoManagerPort(),
    loggingPort: LoggingPort = FakeLoggingPort(),
    externalScope: CoroutineScope,
    userIdProvider: () -> String? = { "test-user-id" },
    embeddingCoordinator: EmbeddingRegenerationCoordinator = testEmbeddingRegenerationCoordinator(),
    localEncryption: LocalDataEncryptionService = LenientFakeLocalDataEncryptionService(),
    sensitiveSelfHealer: SensitivePersistenceSelfHealer? = null,
    purgeInProgress: AtomicBoolean = AtomicBoolean(false),
    syncEventFeedClient: FirestoreSyncEventFeedClient = FirestoreSyncEventFeedClient(),
    syncEventApplier: FirestoreSyncEventDispatcher = FirestoreSyncEventApplier(),
    syncStateStore: FirestoreSyncStateStore = DeterministicTestSyncStateStore(),
    documentCache: FirestoreSyncDocumentCache = FakeFirestoreSyncDocumentCache(firestore),
    searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue =
        SearchToolSettingsSyncQueue(
            dataStore =
                androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(
                    scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob()),
                ) { java.io.File.createTempFile("search-settings-", ".preferences_pb") },
        ),
    settingsRepository: SettingsRepositoryImpl? = null,
    syncTrigger: CloudSyncTrigger = FakeCloudSyncTrigger(),
    feedIntegrityRecovery: FirestoreSyncFeedIntegrityRecovery? = null,
    deleteAccountCallable: suspend () -> Unit = {},
): FirestoreDataSource {
    val healer = sensitiveSelfHealer ?: SensitivePersistenceSelfHealer(localEncryption, loggingPort)
    val emitter =
        SyncExpectedFailureEmitter(EmitOperationOutcomeUseCase(FakeTelemetryEventPort()), FakeLoggingPort(), SystemClock(), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined))
    val resolvedSettingsRepository =
        settingsRepository
            ?: SettingsRepositoryImpl(
                dataStore = defaultSettingsDataStore(),
                apiKeyManager = apiKeyManager,
                localEncryption = localEncryption,
                loggingPort = loggingPort,
                searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
            )
    val resolvedFeedIntegrityRecovery =
        feedIntegrityRecovery
            ?: FirestoreSyncFeedIntegrityRecovery(
                metaClient = FakeFirestoreSyncFeedMetaClient(firestore),
                callableClient = FakeFirestoreSyncFeedCallableClient(),
                entityReconciler =
                    FakeFirestoreSyncEntityReconciler(
                        firestore = firestore,
                        ctx =
                            FirestoreSyncContext(
                                firestore = firestore,
                                daos =
                                    testFirestoreSyncDaos(
                                        chatDao = chatDao,
                                        messageDao = messageDao,
                                        messageTranscriptSegmentDao = messageTranscriptSegmentDao,
                                        messageInferenceTelemetryDao = messageInferenceTelemetryDao,
                                        memoriesDao = memoriesDao,
                                        webSearchSourceDao = webSearchSourceDao,
                                        ttsProviderDao = ttsProviderDao,
                                        mediaProviderDao = mediaProviderDao,
                                        apiModelConfigurationsDao = apiModelConfigurationsDao,
                                        localModelsDao = localModelsDao,
                                        apiCredentialsDao = apiCredentialsDao,
                                        localModelConfigurationsDao = localModelConfigurationsDao,
                                        defaultModelsDao = defaultModelsDao,
                                        libraryItemDao = libraryItemDao,
                                        libraryItemMutationDao = libraryItemMutationDao,
                                        libraryItemSyncDao = libraryItemSyncDao,
                                        libraryFolderDao = libraryFolderDao,
                                        messageFileDao = messageFileDao,
                                        messageVisionAnalysisDao = messageVisionAnalysisDao,
                                        chatSummaryDao = chatSummaryDao,
                                        embeddingDao = embeddingDao,
                                        firestoreSyncPlaceholderDao = firestoreSyncPlaceholderDao,
                                        utilityModelsDao = utilityModelsDao,
                                    ),
                                localEncryption = localEncryption,
                                sensitiveSelfHealer = healer,
                                firestoreSensitiveFieldRepairer =
                                    FirestoreSensitiveFieldRepairer(StaticSensitiveFieldCatalog(), healer),
                                cryptoManager = cryptoManager,
                                loggingPort = loggingPort,
                                emitter = emitter,
                                apiKeyManager = apiKeyManager,
                                embeddingCoordinator = embeddingCoordinator,
                                userIdProvider = userIdProvider,
                                purgeInProgress = purgeInProgress,
                                searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
                                settingsRepository = resolvedSettingsRepository,
                            ),
                        loggingPort = loggingPort,
                    ),
                syncStateStore = syncStateStore,
                loggingPort = loggingPort,
            )
    val facade =
        FirestoreSyncDependenciesFacade.forTests(
            firestore = firestore,
            chatSyncDaos =
                ChatSyncDaos(
                    chatDao = chatDao,
                    messageDao = messageDao,
                    chatSummaryDao = chatSummaryDao,
                    messageFileDao = messageFileDao,
                    messageVisionAnalysisDao = messageVisionAnalysisDao,
                    messageTranscriptSegmentDao = messageTranscriptSegmentDao,
                    messageInferenceTelemetryDao = messageInferenceTelemetryDao,
                    webSearchSourceDao = webSearchSourceDao,
                    embeddingDao = embeddingDao,
                    firestoreSyncPlaceholderDao = firestoreSyncPlaceholderDao,
                ),
            configSyncDaos =
                ConfigSyncDaos(
                    memoriesDao = memoriesDao,
                    ttsProviderDao = ttsProviderDao,
                    liveVoiceProviderDao = liveVoiceProviderDao,
                    mediaProviderDao = mediaProviderDao,
                    apiModelConfigurationsDao = apiModelConfigurationsDao,
                    localModelsDao = localModelsDao,
                    apiCredentialsDao = apiCredentialsDao,
                    localModelConfigurationsDao = localModelConfigurationsDao,
                    defaultModelsDao = defaultModelsDao,
                    utilityModelsDao = utilityModelsDao,
                ),
            studioSyncDaos =
                StudioSyncDaos(
                    libraryItemDao = libraryItemDao,
                    libraryItemMutationDao = libraryItemMutationDao,
                    libraryItemSyncDao = libraryItemSyncDao,
                    libraryItemStateDao = libraryItemStateDao,
                    libraryFolderDao = libraryFolderDao,
                ),
            apiKeyManager = apiKeyManager,
            cryptoManager = cryptoManager,
            loggingPort = loggingPort,
            emitter = emitter,
            userIdProvider = userIdProvider,
            embeddingCoordinator = embeddingCoordinator,
            localEncryption = localEncryption,
            sensitiveSelfHealer = healer,
            purgeInProgress = purgeInProgress,
            syncEventFeedClient = syncEventFeedClient,
            syncEventApplier = syncEventApplier,
            syncStateStore = syncStateStore,
            documentCache = documentCache,
            searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
            settingsRepository = resolvedSettingsRepository,
            feedIntegrityRecovery = resolvedFeedIntegrityRecovery,
            deleteAccountCallable = deleteAccountCallable,
        )
    return FirestoreDataSource(facade, externalScope, syncTrigger)
}

/** Avoids real Firestore meta reads during replay tests (prevents dangling Tasks.await coroutines). */
internal fun testFeedIntegrityRecovery(
    syncStateStore: FirestoreSyncStateStore,
    loggingPort: LoggingPort,
): FirestoreSyncFeedIntegrityRecovery {
    val dummyFirestore = mockk<FirebaseFirestore>(relaxed = true)
    val localEncryption = LenientFakeLocalDataEncryptionService()
    val healer = SensitivePersistenceSelfHealer(localEncryption, loggingPort)
    val ctx =
        FirestoreSyncContext(
            firestore = dummyFirestore,
            daos = testFirestoreSyncDaos(),
            localEncryption = localEncryption,
            sensitiveSelfHealer = healer,
            firestoreSensitiveFieldRepairer = FirestoreSensitiveFieldRepairer(StaticSensitiveFieldCatalog(), healer),
            cryptoManager = FakeCryptoManagerPort(),
            loggingPort = loggingPort,
            emitter =
                SyncExpectedFailureEmitter(
                    EmitOperationOutcomeUseCase(FakeTelemetryEventPort()),
                    FakeLoggingPort(),
                    SystemClock(),
                    CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                ),
            apiKeyManager = FakeApiKeyManager(),
            embeddingCoordinator = testEmbeddingRegenerationCoordinator(),
            userIdProvider = { "test-user-id" },
            purgeInProgress = AtomicBoolean(false),
        )
    return FirestoreSyncFeedIntegrityRecovery(
        metaClient = FakeFirestoreSyncFeedMetaClient(dummyFirestore),
        callableClient = FakeFirestoreSyncFeedCallableClient(),
        entityReconciler = FakeFirestoreSyncEntityReconciler(dummyFirestore, ctx, loggingPort),
        syncStateStore = syncStateStore,
        loggingPort = loggingPort,
    )
}

/**
 * Lenient encryption service used as the default for [createTestFirestoreDataSource]. Any
 * value that already looks like ciphertext (starts with the production envelope prefix or the
 * "cipher-" fixture prefix used in SCN-PENDING-002) is treated as already-encrypted so the
 * pending-sync engine preserves it verbatim. New plaintext values still go through the
 * production envelope so encryption-required call sites see a sensible blob.
 */
internal class LenientFakeLocalDataEncryptionService : LocalDataEncryptionService {
    override fun encryptString(plaintext: String): String = if (isEncrypted(plaintext)) plaintext else "PCENC:v1:aes-gcm:$plaintext"

    override fun decryptString(stored: String): String = stored.removePrefix("PCENC:v1:aes-gcm:")

    override fun isEncrypted(stored: String): Boolean = stored.startsWith("PCENC:v1:aes-gcm:") || stored.startsWith("cipher-")

    override fun encryptString(
        plaintext: String,
        aad: ByteArray,
    ): String = encryptString(plaintext)

    override fun decryptString(
        stored: String,
        aad: ByteArray,
    ): String = decryptString(stored)
}

/**
 * Default sync-state store for tests. Provides deterministic device/mutation/clock values so
 * pending-sync metadata assertions (SCN-PENDING-001/002) are reproducible without requiring
 * every test to thread a custom store.
 */
internal class DeterministicTestSyncStateStore : FirestoreSyncStateStore() {
    private val lastApplied = mutableMapOf<String, Long>()

    override suspend fun lastAppliedSequence(userId: String): Long = lastApplied[userId] ?: 0L

    override suspend fun setLastAppliedSequence(
        userId: String,
        sequence: Long,
    ) {
        lastApplied[userId] = sequence
    }

    override suspend fun deviceId(): String = "device-a"

    override fun newClientMutationId(): String = "mutation-upload-1"

    override fun currentTimeMillis(): Long = 1_700_000_003_000L
}

internal fun testFirestoreSyncDaos(
    chatDao: ChatDao = FakeChatDao(),
    messageDao: MessageDao = FakeMessageDaos().dao,
    messageTranscriptSegmentDao: MessageTranscriptSegmentDao = FakeMessageTranscriptSegmentDao(),
    messageInferenceTelemetryDao: MessageInferenceTelemetryDao = FakeMessageInferenceTelemetryDao(),
    memoriesDao: MemoriesDao = FakeMemoriesDao(),
    webSearchSourceDao: WebSearchSourceDao = FakeWebSearchSourceDao(),
    ttsProviderDao: TtsProviderDao = FakeTtsProviderDao(),
    liveVoiceProviderDao: LiveVoiceProviderDao = FakeLiveVoiceProviderDao(),
    mediaProviderDao: MediaProviderDao = FakeMediaProviderDao(),
    apiModelConfigurationsDao: ApiModelConfigurationsDao = FakeApiModelConfigurationsDao(),
    localModelsDao: LocalModelsDao = FakeLocalModelsDao(),
    apiCredentialsDao: ApiCredentialsDao = FakeApiCredentialsDao(),
    localModelConfigurationsDao: LocalModelConfigurationsDao = FakeLocalModelConfigurationsDao(),
    defaultModelsDao: DefaultModelsDao = FakeDefaultModelsDao(),
    libraryItemDao: LibraryItemDao = FakeLibraryItemDao(),
    libraryItemMutationDao: LibraryItemMutationDao =
        FakeLibraryItemMutationDao((libraryItemDao as? FakeLibraryItemDao)?.store ?: FakeLibraryItemStore()),
    libraryItemSyncDao: LibraryItemSyncDao =
        FakeLibraryItemSyncDao((libraryItemDao as? FakeLibraryItemDao)?.store ?: FakeLibraryItemStore()),
    libraryItemStateDao: LibraryItemStateDao = FakeLibraryItemStateDao(),
    libraryFolderDao: LibraryFolderDao = FakeLibraryFolderDao(),
    messageFileDao: MessageFileDao = FakeMessageFileDao(),
    messageVisionAnalysisDao: MessageVisionAnalysisDao = FakeMessageVisionAnalysisDao(),
    chatSummaryDao: ChatSummaryDao = FakeChatSummaryDao(),
    embeddingDao: EmbeddingDao = FakeEmbeddingDao(),
    firestoreSyncPlaceholderDao: FirestoreSyncPlaceholderDao = FakeFirestoreSyncPlaceholderDao(),
    utilityModelsDao: UtilityModelsDao = FakeUtilityModelsDao(),
): FirestoreSyncDaos =
    FirestoreSyncDaos.from(
        chatSyncDaos =
            ChatSyncDaos(
                chatDao = chatDao,
                messageDao = messageDao,
                chatSummaryDao = chatSummaryDao,
                messageFileDao = messageFileDao,
                messageVisionAnalysisDao = messageVisionAnalysisDao,
                messageTranscriptSegmentDao = messageTranscriptSegmentDao,
                messageInferenceTelemetryDao = messageInferenceTelemetryDao,
                webSearchSourceDao = webSearchSourceDao,
                embeddingDao = embeddingDao,
                firestoreSyncPlaceholderDao = firestoreSyncPlaceholderDao,
            ),
        configSyncDaos =
            ConfigSyncDaos(
                memoriesDao = memoriesDao,
                ttsProviderDao = ttsProviderDao,
                liveVoiceProviderDao = liveVoiceProviderDao,
                mediaProviderDao = mediaProviderDao,
                apiModelConfigurationsDao = apiModelConfigurationsDao,
                localModelsDao = localModelsDao,
                apiCredentialsDao = apiCredentialsDao,
                localModelConfigurationsDao = localModelConfigurationsDao,
                defaultModelsDao = defaultModelsDao,
                utilityModelsDao = utilityModelsDao,
            ),
        studioSyncDaos =
            StudioSyncDaos(
                libraryItemDao = libraryItemDao,
                libraryItemMutationDao = libraryItemMutationDao,
                libraryItemSyncDao = libraryItemSyncDao,
                libraryItemStateDao = libraryItemStateDao,
                libraryFolderDao = libraryFolderDao,
            ),
    )
