package com.browntowndev.enclave.core.infrastructure.data.remote

import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.ChatSyncDaos
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.ConfigSyncDaos
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreCloudPurgeClient
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreListenerCoordinator
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestorePendingSyncEngine
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncAdapterRegistry
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncDaos
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncDependencies
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncEntityReconciler
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncEvent
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncEventApplier
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncEventDispatcher
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncEventFeedClient
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncFeedCallableClient
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncFeedIntegrityRecovery
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncFeedMetaClient
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncHydrationRecovery
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncStateStore
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreVaultClient
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.StudioSyncDaos
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.SyncFeedSequenceGapException
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers.SearchToolSettingsSyncHandler
import com.browntowndev.enclave.core.infrastructure.data.repository.SettingsRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.StaticSensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.sync.SearchToolSettingsSyncQueue
import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.security.VaultMetadata
import com.browntowndev.enclave.domain.model.sync.CloudSyncEventReplayResult
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Firestore ↔ Room sync for opted-in entities.
 *
 * **Event feed:** Live sync is driven by a single ordered listener on
 * `users/{uid}/sync_events`. [syncRemoteChangesFromCloud] pages the feed before the live
 * listener attaches so initial hydration and live delivery share one code path.
 */
@Singleton
class FirestoreDataSource
    @Inject
    constructor(
        dependencies: FirestoreSyncDependenciesFacade,
        @param:ApplicationScope private val externalScope: CoroutineScope,
        private val syncTrigger: CloudSyncTrigger,
    ) : CloudSyncPort {
        private val syncDependencies = dependencies.toSyncDependencies()
        private val syncContext = syncDependencies.toContext()
        private val adapterRegistry = FirestoreSyncAdapterRegistry(syncContext)
        private val syncEventFeedClient = dependencies.syncEventFeedClient
        private val syncEventApplier = dependencies.syncEventApplier
        private val syncStateStore = dependencies.syncStateStore
        private val documentCache = dependencies.documentCache
        private val feedIntegrityRecovery = dependencies.feedIntegrityRecovery
        private val syncMutex = Mutex()
        private val eventApplyMutex = Mutex()
        private val listenerCoordinator =
            FirestoreListenerCoordinator(
                ctx = syncContext,
                syncEventFeedClient = syncEventFeedClient,
                syncEventApplier = syncEventApplier,
                syncStateStore = syncStateStore,
                eventApplyMutex = eventApplyMutex,
                externalScope = externalScope,
                cache = documentCache,
                feedIntegrityRecovery = feedIntegrityRecovery,
            )
        private val pendingSyncEngine =
            FirestorePendingSyncEngine(
                ctx = syncContext,
                adapters = adapterRegistry.adapters,
                syncStateStore = syncStateStore,
            )
        private val vaultClient = FirestoreVaultClient(syncContext)
        private val cloudPurgeClient =
            FirestoreCloudPurgeClient(
                ctx = syncContext,
                listenerCoordinator = listenerCoordinator,
                syncMutex = syncMutex,
                deleteAccountCallable = dependencies.deleteAccountCallable,
            )
        private val hydrationRecovery =
            FirestoreSyncHydrationRecovery(
                chatDao = syncContext.daos.chatDao,
                syncStateStore = syncStateStore,
                loggingPort = syncContext.loggingPort,
            )

        override fun startListening() {
            listenerCoordinator.startListening()
        }

        override fun stopListening() {
            listenerCoordinator.stopListening()
        }

        override suspend fun stopListeningAndAwait() {
            listenerCoordinator.detachAllListeners()
        }

        override suspend fun clearLocalPersistence(): Result<Unit> =
            syncMutex.withLock {
                runCatching {
                    listenerCoordinator.detachAllListeners()
                    val fs = syncContext.firestore
                    fs.terminate().await()
                    fs.clearPersistence().await()
                    Unit
                }
            }

        override suspend fun syncRemoteChangesFromCloud(): Result<CloudSyncEventReplayResult> =
            suspendRunCatching {
                val userId = syncContext.userIdProvider() ?: throw IllegalStateException("Not signed in")
                if (!syncContext.cryptoManager.hasCachedKey()) {
                    throw IllegalStateException("Vault locked")
                }
                replayRemoteChangesPage(userId)
            }

        private suspend fun replayRemoteChangesPage(userId: String): CloudSyncEventReplayResult =
            eventApplyMutex.withLock {
                assertReplayOwner(userId)
                hydrationRecovery.resetStaleCursorIfLocalStoreEmpty(userId)
                feedIntegrityRecovery.ensureFeedBootstrapped(userId)
                feedIntegrityRecovery.recoverIfFeedEpochChanged(userId)
                var retriedAfterRecovery = false
                while (true) {
                    val lastApplied = syncStateStore.lastAppliedSequence(userId)
                    val page = syncEventFeedClient.fetchNextPage(userId, lastApplied)
                    when (
                        val outcome =
                            applyReplayPage(
                                userId = userId,
                                page = page,
                                lastApplied = lastApplied,
                                retriedAfterRecovery = retriedAfterRecovery,
                            )
                    ) {
                        is ReplayPageOutcome.Completed ->
                            completedReplayPageResult(
                                syncStateStore = syncStateStore,
                                userId = userId,
                                lastApplied = lastApplied,
                                retriedAfterRecovery = retriedAfterRecovery,
                                pageIsNotEmpty = page.isNotEmpty(),
                                eventsApplied = outcome.eventsApplied,
                                outcomeLastApplied = outcome.lastAppliedSequence,
                                hasMore = page.size >= PAGE_SIZE_THRESHOLD,
                            )?.let { return@withLock it }
                        ReplayPageOutcome.GapRecovered -> retriedAfterRecovery = true
                    }
                }
                error("replayRemoteChangesPage exhausted without returning a page result")
            }

        private suspend fun assertReplayOwner(userId: String) {
            val activeOwner = syncStateStore.activeOwnerUid()
            if (activeOwner != null && activeOwner != userId) {
                throw IllegalStateException("Remote sync owner mismatch: local sync state belongs to another account")
            }
            if (activeOwner == null) {
                syncStateStore.setActiveOwnerUid(userId)
            }
        }

        private sealed interface ReplayPageOutcome {
            data class Completed(
                val eventsApplied: Int,
                val lastAppliedSequence: Long,
            ) : ReplayPageOutcome

            data object GapRecovered : ReplayPageOutcome
        }

        private suspend fun applyReplayPage(
            userId: String,
            page: List<com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncEvent>,
            lastApplied: Long,
            retriedAfterRecovery: Boolean,
        ): ReplayPageOutcome =
            try {
                documentCache.prefetch(userId, page)
                var applied = 0
                var newLast = lastApplied
                for (event in page) {
                    val appliedEvent =
                        applyReplayEvent(
                            applier = syncEventApplier,
                            feedIntegrityRecovery = feedIntegrityRecovery,
                            userId = userId,
                            event = event,
                            retriedAfterRecovery = retriedAfterRecovery,
                        ) ?: return ReplayPageOutcome.GapRecovered
                    applied += appliedEvent.appliedCount
                    newLast = maxOf(newLast, appliedEvent.lastAppliedSequence)
                }
                syncContext.loggingPort.debug(
                    FirestoreSyncContext.TAG,
                    "syncRemoteChangesFromCloud: replay from sequence > $lastApplied, " +
                        "fetched=${page.size}, applied=$applied, lastApplied=$newLast",
                )
                ReplayPageOutcome.Completed(eventsApplied = applied, lastAppliedSequence = newLast)
            } finally {
                documentCache.clear()
            }

        override suspend fun getRemainingEventsCount(): Result<Long> =
            suspendRunCatching {
                val userId = syncContext.userIdProvider() ?: throw IllegalStateException("Not signed in")
                eventApplyMutex.withLock {
                    hydrationRecovery.resetStaleCursorIfLocalStoreEmpty(userId)
                }
                val lastApplied = syncStateStore.lastAppliedSequence(userId)
                val countQuery =
                    syncContext.firestore
                        .collection("users/$userId/sync_events")
                        .whereGreaterThan("sequence", lastApplied)
                        .count()
                val snapshot = countQuery.get(com.google.firebase.firestore.AggregateSource.SERVER).await()
                snapshot.count
            }

        override suspend fun syncAllLocalDataToCloud(): Result<Unit> =
            syncMutex.withLock {
                val userId = syncContext.userIdProvider() ?: return Result.failure(IllegalStateException("Not signed in"))
                if (!syncContext.cryptoManager.hasCachedKey()) {
                    return Result.failure(IllegalStateException("Vault locked"))
                }
                pendingSyncEngine.syncAllLocalDataToCloud(userId)
            }

        override suspend fun syncEntitiesToCloud(
            chats: List<Chat>,
            messages: List<Message>,
        ): Result<Unit> =
            syncMutex.withLock {
                val userId = syncContext.userIdProvider() ?: return Result.failure(IllegalStateException("Not signed in"))
                if (!syncContext.cryptoManager.hasCachedKey()) {
                    return Result.failure(IllegalStateException("Vault locked"))
                }
                pendingSyncEngine.syncEntitiesToCloud(userId, chats, messages)
            }

        override suspend fun syncPendingChanges(): Result<Unit> =
            syncMutex.withLock {
                val userId = syncContext.userIdProvider() ?: return Result.failure(IllegalStateException("Not signed in"))
                if (!syncContext.cryptoManager.hasCachedKey()) {
                    return Result.failure(IllegalStateException("Vault locked"))
                }
                pendingSyncEngine.syncPendingChanges(userId)
            }

        override suspend fun bootstrapFeatureSettings(): Result<Unit> =
            suspendRunCatching {
                val userId = syncContext.userIdProvider() ?: throw IllegalStateException("Not signed in")
                if (!syncContext.cryptoManager.hasCachedKey()) {
                    throw IllegalStateException("Vault locked")
                }
                val handler =
                    adapterRegistry.adapters
                        .filterIsInstance<SearchToolSettingsSyncHandler>()
                        .singleOrNull()
                        ?: return@suspendRunCatching
                val snapshot =
                    syncContext.firestore
                        .document("users/$userId/search_tool_settings/main")
                        .get()
                        .await()
                if (!snapshot.exists()) return@suspendRunCatching
                val record = handler.fromFirestore(snapshot) ?: return@suspendRunCatching
                handler.upsertLocal(record, snapshot, overwrite = false)
            }

        override fun triggerSync() {
            syncTrigger.trigger()
        }

        override suspend fun updateVaultSalt(salt: String): Result<Unit> = vaultClient.updateVaultSalt(salt)

        override suspend fun getVaultSalt(): Result<String?> = vaultClient.getVaultSalt()

        override suspend fun updateVaultVerificationData(ciphertext: String): Result<Unit> =
            vaultClient.updateVaultVerificationData(ciphertext)

        override suspend fun getVaultVerificationData(): Result<String?> = vaultClient.getVaultVerificationData()

        override suspend fun updateWrappedDek(wrappedDek: String?): Result<Unit> = vaultClient.updateWrappedDek(wrappedDek)

        override suspend fun getWrappedDek(): Result<String?> = vaultClient.getWrappedDek()

        override suspend fun uploadVaultMetadata(metadata: VaultMetadata): Result<Unit> = vaultClient.uploadVaultMetadata(metadata)

        override suspend fun fetchVaultMetadata(): Result<VaultMetadata?> = vaultClient.fetchVaultMetadata()

        override suspend fun deleteUserAccount(): Result<Unit> = cloudPurgeClient.deleteUserAccount()

        override suspend fun deleteAllChatsFromCloud(cutoffMillis: Long): Result<Unit> =
            cloudPurgeClient.deleteAllChatsFromCloud(cutoffMillis)

        override suspend fun deleteAllMediaFromCloud(cutoffMillis: Long): Result<Unit> =
            cloudPurgeClient.deleteAllMediaFromCloud(cutoffMillis)

        override suspend fun deleteAllMemoriesFromCloud(cutoffMillis: Long): Result<Unit> =
            cloudPurgeClient.deleteAllMemoriesFromCloud(cutoffMillis)

        override suspend fun deleteAllArtifactsFromCloud(cutoffMillis: Long): Result<Unit> =
            cloudPurgeClient.deleteAllArtifactsFromCloud(cutoffMillis)

        override fun enqueueEmbeddingRegeneration() {
            syncContext.embeddingCoordinator.enqueueFullRegeneration()
        }

        private companion object {
            const val PAGE_SIZE_THRESHOLD = 200
        }
    }

/**
 * Hilt-friendly facade that bundles Firestore sync dependencies to keep [FirestoreDataSource]'s
 * constructor within Detekt's parameter limits.
 */
@Singleton
class FirestoreSyncDependenciesFacade
    @Suppress("LongParameterList")
    private constructor(
        private val firestoreProvider: () -> FirebaseFirestore,
        private val chatSyncDaos: ChatSyncDaos,
        private val configSyncDaos: ConfigSyncDaos,
        private val studioSyncDaos: StudioSyncDaos,
        private val apiKeyManager: ApiKeyManager,
        private val cryptoManager: CryptoManagerPort,
        private val loggingPort: LoggingPort,
        private val userIdProvider: () -> String?,
        private val embeddingCoordinator: EmbeddingRegenerationCoordinator,
        private val localEncryption: LocalDataEncryptionService,
        private val sensitiveSelfHealer: SensitivePersistenceSelfHealer,
        private val purgeInProgress: AtomicBoolean,
        private val searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue,
        private val settingsRepository: SettingsRepositoryImpl,
        internal val syncEventFeedClient: FirestoreSyncEventFeedClient,
        internal val syncEventApplier: FirestoreSyncEventDispatcher,
        internal val syncStateStore: FirestoreSyncStateStore,
        internal val documentCache: com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncDocumentCache,
        internal val feedIntegrityRecovery: FirestoreSyncFeedIntegrityRecovery,
        internal val deleteAccountCallable: suspend () -> Unit,
    ) {
        @Inject
        @Suppress("LongParameterList")
        constructor(
            firestoreProvider: javax.inject.Provider<FirebaseFirestore>,
            chatSyncDaos: ChatSyncDaos,
            configSyncDaos: ConfigSyncDaos,
            studioSyncDaos: StudioSyncDaos,
            apiKeyManager: ApiKeyManager,
            cryptoManager: CryptoManagerPort,
            loggingPort: LoggingPort,
            userIdProvider: () -> String?,
            embeddingCoordinator: EmbeddingRegenerationCoordinator,
            localEncryption: LocalDataEncryptionService,
            @ApplicationScope externalScope: CoroutineScope,
            database: com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase,
            preferencesDataStore: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
            searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue,
            settingsRepository: SettingsRepositoryImpl,
            cloudSyncTrigger: com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger,
            firebaseFunctions: FirebaseFunctions,
        ) : this(
            firestoreProvider = { firestoreProvider.get() },
            chatSyncDaos = chatSyncDaos,
            configSyncDaos = configSyncDaos,
            studioSyncDaos = studioSyncDaos,
            apiKeyManager = apiKeyManager,
            cryptoManager = cryptoManager,
            loggingPort = loggingPort,
            userIdProvider = userIdProvider,
            embeddingCoordinator = embeddingCoordinator,
            localEncryption = localEncryption,
            externalScope = externalScope,
            database = database,
            preferencesDataStore = preferencesDataStore,
            sharedStateStore = FirestoreSyncStateStore(preferencesDataStore),
            searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
            settingsRepository = settingsRepository,
            mediaDownloadTrigger = cloudSyncTrigger::triggerMediaDownload,
            firebaseFunctions = firebaseFunctions,
        )

        private constructor(
            firestoreProvider: () -> FirebaseFirestore,
            chatSyncDaos: ChatSyncDaos,
            configSyncDaos: ConfigSyncDaos,
            studioSyncDaos: StudioSyncDaos,
            apiKeyManager: ApiKeyManager,
            cryptoManager: CryptoManagerPort,
            loggingPort: LoggingPort,
            userIdProvider: () -> String?,
            embeddingCoordinator: EmbeddingRegenerationCoordinator,
            localEncryption: LocalDataEncryptionService,
            externalScope: CoroutineScope,
            database: com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase,
            preferencesDataStore: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
            sharedStateStore: FirestoreSyncStateStore,
            searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue,
            settingsRepository: SettingsRepositoryImpl,
            mediaDownloadTrigger: () -> Unit = {},
            cache: com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncDocumentCache =
                com.browntowndev.enclave.core.infrastructure.data.remote.firestore
                    .FirestoreSyncDocumentCache(firestoreProvider),
            firebaseFunctions: FirebaseFunctions,
        ) : this(
            firestoreProvider = firestoreProvider,
            chatSyncDaos = chatSyncDaos,
            configSyncDaos = configSyncDaos,
            studioSyncDaos = studioSyncDaos,
            apiKeyManager = apiKeyManager,
            cryptoManager = cryptoManager,
            loggingPort = loggingPort,
            userIdProvider = userIdProvider,
            embeddingCoordinator = embeddingCoordinator,
            localEncryption = localEncryption,
            sensitiveSelfHealer = SensitivePersistenceSelfHealer(localEncryption, loggingPort),
            purgeInProgress = AtomicBoolean(false),
            searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
            settingsRepository = settingsRepository,
            syncEventFeedClient =
                buildProductionFeedClient(firestoreProvider, externalScope, loggingPort),
            syncEventApplier =
                buildProductionApplier(
                    firestoreProvider = firestoreProvider,
                    chatSyncDaos = chatSyncDaos,
                    configSyncDaos = configSyncDaos,
                    studioSyncDaos = studioSyncDaos,
                    localEncryption = localEncryption,
                    cryptoManager = cryptoManager,
                    loggingPort = loggingPort,
                    apiKeyManager = apiKeyManager,
                    embeddingCoordinator = embeddingCoordinator,
                    userIdProvider = userIdProvider,
                    database = database,
                    stateStore = sharedStateStore,
                    searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
                    settingsRepository = settingsRepository,
                    cache = cache,
                    mediaDownloadTrigger = mediaDownloadTrigger,
                ),
            syncStateStore = sharedStateStore,
            documentCache = cache,
            feedIntegrityRecovery =
                buildProductionIntegrityRecovery(
                    firestoreProvider = firestoreProvider,
                    firebaseFunctions = firebaseFunctions,
                    chatSyncDaos = chatSyncDaos,
                    configSyncDaos = configSyncDaos,
                    studioSyncDaos = studioSyncDaos,
                    localEncryption = localEncryption,
                    cryptoManager = cryptoManager,
                    loggingPort = loggingPort,
                    apiKeyManager = apiKeyManager,
                    embeddingCoordinator = embeddingCoordinator,
                    userIdProvider = userIdProvider,
                    database = database,
                    stateStore = sharedStateStore,
                    searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
                    settingsRepository = settingsRepository,
                    cache = cache,
                    mediaDownloadTrigger = mediaDownloadTrigger,
                ),
            deleteAccountCallable = {
                firebaseFunctions.getHttpsCallable(DELETE_USER_ACCOUNT_CALLABLE).call().await()
            },
        )

        internal fun toSyncDependencies(): FirestoreSyncDependencies =
            FirestoreSyncDependencies(
                firestoreProvider = firestoreProvider,
                daos = FirestoreSyncDaos.from(chatSyncDaos, configSyncDaos, studioSyncDaos),
                localEncryption = localEncryption,
                sensitiveSelfHealer = sensitiveSelfHealer,
                firestoreSensitiveFieldRepairer =
                    FirestoreSensitiveFieldRepairer(
                        StaticSensitiveFieldCatalog(),
                        sensitiveSelfHealer,
                    ),
                cryptoManager = cryptoManager,
                loggingPort = loggingPort,
                apiKeyManager = apiKeyManager,
                embeddingCoordinator = embeddingCoordinator,
                userIdProvider = userIdProvider,
                purgeInProgress = purgeInProgress,
                searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
                settingsRepository = settingsRepository,
            )

        internal companion object {
            private fun buildProductionFeedClient(
                firestoreProvider: () -> FirebaseFirestore,
                externalScope: CoroutineScope,
                loggingPort: LoggingPort,
            ): FirestoreSyncEventFeedClient =
                FirestoreSyncEventFeedClient(
                    gateway =
                        com.browntowndev.enclave.core.infrastructure.data.remote.firestore
                            .FirestoreBackedSyncEventQueryGateway(
                                firestoreProvider = firestoreProvider,
                                externalScope = externalScope,
                                loggingPort = loggingPort,
                            ),
                )

            @Suppress("LongParameterList")
            private fun buildProductionApplier(
                firestoreProvider: () -> FirebaseFirestore,
                chatSyncDaos: ChatSyncDaos,
                configSyncDaos: ConfigSyncDaos,
                studioSyncDaos: StudioSyncDaos,
                localEncryption: LocalDataEncryptionService,
                cryptoManager: CryptoManagerPort,
                loggingPort: LoggingPort,
                apiKeyManager: ApiKeyManager,
                embeddingCoordinator: EmbeddingRegenerationCoordinator,
                userIdProvider: () -> String?,
                database: com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase,
                stateStore: FirestoreSyncStateStore,
                searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue,
                settingsRepository: SettingsRepositoryImpl,
                cache: com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncDocumentCache,
                mediaDownloadTrigger: () -> Unit,
            ): FirestoreSyncEventApplier {
                val healer = SensitivePersistenceSelfHealer(localEncryption, loggingPort)
                val repairer =
                    FirestoreSensitiveFieldRepairer(
                        StaticSensitiveFieldCatalog(),
                        healer,
                    )
                val syncContext =
                    FirestoreSyncDependencies(
                        firestoreProvider = firestoreProvider,
                        daos = FirestoreSyncDaos.from(chatSyncDaos, configSyncDaos, studioSyncDaos),
                        localEncryption = localEncryption,
                        sensitiveSelfHealer = healer,
                        firestoreSensitiveFieldRepairer = repairer,
                        cryptoManager = cryptoManager,
                        loggingPort = loggingPort,
                        apiKeyManager = apiKeyManager,
                        embeddingCoordinator = embeddingCoordinator,
                        userIdProvider = userIdProvider,
                        searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
                        settingsRepository = settingsRepository,
                    ).toContext()
                val registry = FirestoreSyncAdapterRegistry(syncContext)
                val adapterLookup = registry.adapters.associateBy { it.collectionPath }
                val localStore =
                    com.browntowndev.enclave.core.infrastructure.data.remote.firestore
                        .RoomFirestoreSyncLocalStore(
                            database = database,
                            firestoreProvider = firestoreProvider,
                            userIdProvider = userIdProvider,
                            adapterLookup = adapterLookup,
                            repairer = repairer,
                            embeddingCoordinator = embeddingCoordinator,
                            loggingPort = loggingPort,
                            syncStateStore = stateStore,
                            pendingSyncLookup =
                                com.browntowndev.enclave.core.infrastructure.data.remote.firestore
                                    .FirestoreSyncPendingSyncLookup(database),
                            cache = cache,
                            mediaDownloadTrigger = mediaDownloadTrigger,
                        )
                val sourceDocStore =
                    com.browntowndev.enclave.core.infrastructure.data.remote.firestore
                        .FirestoreBackedSyncSourceDocumentStore(firestoreProvider, cache)
                return FirestoreSyncEventApplier(
                    sourceDocuments = sourceDocStore,
                    localStore = localStore,
                    stateStore = stateStore,
                )
            }

            @Suppress("LongParameterList")
            private fun buildProductionIntegrityRecovery(
                firestoreProvider: () -> FirebaseFirestore,
                firebaseFunctions: FirebaseFunctions,
                chatSyncDaos: ChatSyncDaos,
                configSyncDaos: ConfigSyncDaos,
                studioSyncDaos: StudioSyncDaos,
                localEncryption: LocalDataEncryptionService,
                cryptoManager: CryptoManagerPort,
                loggingPort: LoggingPort,
                apiKeyManager: ApiKeyManager,
                embeddingCoordinator: EmbeddingRegenerationCoordinator,
                userIdProvider: () -> String?,
                database: com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase,
                stateStore: FirestoreSyncStateStore,
                searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue,
                settingsRepository: SettingsRepositoryImpl,
                cache: com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncDocumentCache,
                mediaDownloadTrigger: () -> Unit,
            ): FirestoreSyncFeedIntegrityRecovery {
                val healer = SensitivePersistenceSelfHealer(localEncryption, loggingPort)
                val repairer =
                    FirestoreSensitiveFieldRepairer(
                        StaticSensitiveFieldCatalog(),
                        healer,
                    )
                val syncContext =
                    FirestoreSyncDependencies(
                        firestoreProvider = firestoreProvider,
                        daos = FirestoreSyncDaos.from(chatSyncDaos, configSyncDaos, studioSyncDaos),
                        localEncryption = localEncryption,
                        sensitiveSelfHealer = healer,
                        firestoreSensitiveFieldRepairer = repairer,
                        cryptoManager = cryptoManager,
                        loggingPort = loggingPort,
                        apiKeyManager = apiKeyManager,
                        embeddingCoordinator = embeddingCoordinator,
                        userIdProvider = userIdProvider,
                        searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
                        settingsRepository = settingsRepository,
                    ).toContext()
                val adapterLookup =
                    FirestoreSyncAdapterRegistry(syncContext)
                        .adapters
                        .associateBy { it.collectionPath }
                val (localStore, entityReconciler) =
                    buildReconcilerStores(
                        syncContext = syncContext,
                        database = database,
                        firestoreProvider = firestoreProvider,
                        userIdProvider = userIdProvider,
                        adapterLookup = adapterLookup,
                        repairer = repairer,
                        embeddingCoordinator = embeddingCoordinator,
                        loggingPort = loggingPort,
                        stateStore = stateStore,
                        cache = cache,
                        mediaDownloadTrigger = mediaDownloadTrigger,
                    )
                return FirestoreSyncFeedIntegrityRecovery(
                    metaClient = FirestoreSyncFeedMetaClient(firestoreProvider),
                    callableClient = FirestoreSyncFeedCallableClient(firebaseFunctions, loggingPort),
                    entityReconciler = entityReconciler,
                    syncStateStore = stateStore,
                    loggingPort = loggingPort,
                )
            }

            private fun buildReconcilerStores(
                syncContext: FirestoreSyncContext,
                database: com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase,
                firestoreProvider: () -> FirebaseFirestore,
                userIdProvider: () -> String?,
                adapterLookup: Map<String, EntitySyncAdapter<*>>,
                repairer: FirestoreSensitiveFieldRepairer,
                embeddingCoordinator: EmbeddingRegenerationCoordinator,
                loggingPort: LoggingPort,
                stateStore: FirestoreSyncStateStore,
                cache: com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncDocumentCache,
                mediaDownloadTrigger: () -> Unit,
            ): Pair<
                com.browntowndev.enclave.core.infrastructure.data.remote.firestore.RoomFirestoreSyncLocalStore,
                FirestoreSyncEntityReconciler,
            > {
                val localStore =
                    com.browntowndev.enclave.core.infrastructure.data.remote.firestore
                        .RoomFirestoreSyncLocalStore(
                            database = database,
                            firestoreProvider = firestoreProvider,
                            userIdProvider = userIdProvider,
                            adapterLookup = adapterLookup,
                            repairer = repairer,
                            embeddingCoordinator = embeddingCoordinator,
                            loggingPort = loggingPort,
                            syncStateStore = stateStore,
                            pendingSyncLookup =
                                com.browntowndev.enclave.core.infrastructure.data.remote.firestore
                                    .FirestoreSyncPendingSyncLookup(database),
                            cache = cache,
                            mediaDownloadTrigger = mediaDownloadTrigger,
                        )
                val entityReconciler =
                    FirestoreSyncEntityReconciler(
                        firestoreProvider = firestoreProvider,
                        ctx = syncContext,
                        adapterLookup = adapterLookup,
                        localStore = localStore,
                        pendingSyncLookup =
                            com.browntowndev.enclave.core.infrastructure.data.remote.firestore
                                .FirestoreSyncPendingSyncLookup(database),
                        loggingPort = loggingPort,
                    )
                return localStore to entityReconciler
            }

            @Suppress("LongParameterList")
            fun forTests(
                firestore: FirebaseFirestore,
                chatSyncDaos: ChatSyncDaos,
                configSyncDaos: ConfigSyncDaos,
                studioSyncDaos: StudioSyncDaos,
                apiKeyManager: ApiKeyManager,
                cryptoManager: CryptoManagerPort,
                loggingPort: LoggingPort,
                userIdProvider: () -> String?,
                embeddingCoordinator: EmbeddingRegenerationCoordinator,
                localEncryption: LocalDataEncryptionService,
                sensitiveSelfHealer: SensitivePersistenceSelfHealer,
                purgeInProgress: AtomicBoolean,
                searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue,
                settingsRepository: SettingsRepositoryImpl,
                syncEventFeedClient: FirestoreSyncEventFeedClient = FirestoreSyncEventFeedClient(),
                syncEventApplier: FirestoreSyncEventDispatcher = FirestoreSyncEventApplier(),
                syncStateStore: FirestoreSyncStateStore = FirestoreSyncStateStore(),
                documentCache: com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncDocumentCache =
                    com.browntowndev.enclave.core.infrastructure.data.remote.firestore
                        .FirestoreSyncDocumentCache(firestore),
                feedIntegrityRecovery: FirestoreSyncFeedIntegrityRecovery,
                deleteAccountCallable: suspend () -> Unit = {},
            ): FirestoreSyncDependenciesFacade =
                FirestoreSyncDependenciesFacade(
                    firestoreProvider = { firestore },
                    chatSyncDaos = chatSyncDaos,
                    configSyncDaos = configSyncDaos,
                    studioSyncDaos = studioSyncDaos,
                    apiKeyManager = apiKeyManager,
                    cryptoManager = cryptoManager,
                    loggingPort = loggingPort,
                    userIdProvider = userIdProvider,
                    embeddingCoordinator = embeddingCoordinator,
                    localEncryption = localEncryption,
                    sensitiveSelfHealer = sensitiveSelfHealer,
                    purgeInProgress = purgeInProgress,
                    searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
                    settingsRepository = settingsRepository,
                    syncEventFeedClient = syncEventFeedClient,
                    syncEventApplier = syncEventApplier,
                    syncStateStore = syncStateStore,
                    documentCache = documentCache,
                    feedIntegrityRecovery = feedIntegrityRecovery,
                    deleteAccountCallable = deleteAccountCallable,
                )

            private const val DELETE_USER_ACCOUNT_CALLABLE = "deleteUserAccount"
        }
    }

/**
 * Applies one replay event for [FirestoreDataSource.applyReplayPage] (kept
 * file-level so the enclosing class stays under TooManyFunctions). Returns
 * the apply result, or null when a sequence gap was recovered — the caller
 * then stops the page without persisting the in-flight progress, exactly as
 * the inline catch did. A gap after recovery is rethrown to the caller.
 */
private suspend fun applyReplayEvent(
    applier: FirestoreSyncEventDispatcher,
    feedIntegrityRecovery: FirestoreSyncFeedIntegrityRecovery,
    userId: String,
    event: FirestoreSyncEvent,
    retriedAfterRecovery: Boolean,
): FirestoreSyncEventApplier.ApplyResult? =
    try {
        applier.apply(userId, event)
    } catch (gap: SyncFeedSequenceGapException) {
        if (retriedAfterRecovery) throw gap
        feedIntegrityRecovery.recoverFromSequenceGap(userId, gap.expectedSequence)
        null
    }

/**
 * Caller-side completion for a replay page, restoring main's post-recovery
 * guard exactly: a page that applied nothing after a gap recovery loops
 * again WITHOUT persisting, so the recovered feed is re-read from the same
 * cursor (null signals the caller to loop). Otherwise the advanced cursor
 * is persisted here — applyReplayPage no longer persists — and the result
 * is built as before.
 */
private suspend fun completedReplayPageResult(
    syncStateStore: FirestoreSyncStateStore,
    userId: String,
    lastApplied: Long,
    retriedAfterRecovery: Boolean,
    pageIsNotEmpty: Boolean,
    eventsApplied: Int,
    outcomeLastApplied: Long,
    hasMore: Boolean,
): CloudSyncEventReplayResult? {
    if (retriedAfterRecovery && eventsApplied == 0 && pageIsNotEmpty) return null
    if (outcomeLastApplied > lastApplied) {
        syncStateStore.setLastAppliedSequence(userId, outcomeLastApplied)
    }
    return CloudSyncEventReplayResult(
        eventsApplied = eventsApplied,
        lastAppliedSequence = outcomeLastApplied,
        hasMore = hasMore,
    )
}
