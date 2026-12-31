@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface, which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore

import android.content.SharedPreferences
import androidx.room.InvalidationTracker
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.work.WorkManager
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.core.infrastructure.data.inertWorkManager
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
import com.browntowndev.enclave.core.infrastructure.data.local.SteerSegmentDao
import com.browntowndev.enclave.core.infrastructure.data.local.TelemetryEventDao
import com.browntowndev.enclave.core.infrastructure.data.local.TtsProviderDao
import com.browntowndev.enclave.core.infrastructure.data.local.UtilityModelsDao
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageCommandDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageQueryDao
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageSyncCommandDao
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.FirestoreSensitiveFieldRepairer
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeLocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.repository.FakeSharedPreferences
import com.browntowndev.enclave.core.infrastructure.data.repository.SettingsRepositoryImpl
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.LocalDataEncryptionService
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.StaticSensitiveFieldCatalog
import com.browntowndev.enclave.core.infrastructure.data.sync.EmbeddingRegenerationCoordinator
import com.browntowndev.enclave.core.infrastructure.data.sync.SearchToolSettingsSyncQueue
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeUserContentPort
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.functions.FirebaseFunctions
import io.mockk.mockk
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow

/**
 * Hand-written doubles for the Firestore sync test suites (ENC-28): a shared
 * [FirestoreSyncContext] factory wired entirely over fakes, recording fakes for
 * the owned sync collaborators, and the one remaining SDK-boundary stub
 * ([fakeFirestore]) — [FirebaseFirestore] cannot be constructed on the JVM.
 */

/** Relaxed Firebase SDK stub used as inert context filler. The ONLY MockK usage in this package's doubles. */
internal fun fakeFirestore(): FirebaseFirestore = mockk(relaxed = true)

// ---------------------------------------------------------------------------
// WorkManager: no fake exists in work-runtime 2.11 (the WorkManager
// constructor is internal). Filler collaborators default to an inert
// WorkManager placeholder (ENC-253) and their debounce scopes never
// dispatch, so no work is ever enqueued and no real WorkManager (or its
// Room database / native SQLite) is ever resolved from filler contexts.
// Callers that actually enqueue work pass a real testWorkManager instance.
// ---------------------------------------------------------------------------

// ---------------------------------------------------------------------------
// Preferences DataStore + ApiKeyManager + embedding coordinator factories
// ---------------------------------------------------------------------------

/** In-memory [androidx.datastore.core.DataStore] for preferences, backed by a StateFlow. */
internal class FakePreferencesDataStore(
    initial: androidx.datastore.preferences.core.Preferences =
        androidx.datastore.preferences.core
            .emptyPreferences(),
) : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> {
    private val state = kotlinx.coroutines.flow.MutableStateFlow(initial)

    override val data: Flow<androidx.datastore.preferences.core.Preferences> = state

    override suspend fun updateData(
        transform: suspend (t: androidx.datastore.preferences.core.Preferences) ->
        androidx.datastore.preferences.core.Preferences,
    ): androidx.datastore.preferences.core.Preferences {
        val updated = transform(state.value)
        state.value = updated
        return updated
    }
}

/** Real [ApiKeyManager] over an in-memory [SharedPreferences] and [FakePreferencesDataStore]. */
internal fun testApiKeyManager(
    prefs: SharedPreferences = FakeSharedPreferences(),
    dataStore: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> =
        FakePreferencesDataStore(),
    scope: CoroutineScope = CoroutineScope(SupervisorJob()),
): ApiKeyManager = ApiKeyManager({ prefs }, dataStore, scope)

/** Dispatcher that drops every block: filler collaborators' scopes never execute work. */
private object NeverDispatchingDispatcher : CoroutineDispatcher() {
    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) = Unit
}

/**
 * Real [EmbeddingRegenerationCoordinator] over an inert [WorkManager] by
 * default (ENC-253). The production constructor takes a [WorkManager]
 * eagerly, so the real test WorkManager cannot be deferred past `super(...)`
 * without a production change; instead the default is [inertWorkManager],
 * which never opens WorkManager's Room database. Its debounce scope never
 * dispatches, so no WorkManager work is ever enqueued from filler contexts —
 * matching the relaxed mock's no-op behavior in these suites. Tests that
 * actually enqueue regeneration work pass a real `testWorkManager(context)`.
 */
internal fun testEmbeddingRegenerationCoordinator(workManager: WorkManager = inertWorkManager()): EmbeddingRegenerationCoordinator =
    EmbeddingRegenerationCoordinator(
        workManager,
        CoroutineScope(SupervisorJob() + NeverDispatchingDispatcher),
        com.browntowndev.enclave.core.infrastructure.data.sync
            .InMemoryPreferencesDataStore(),
    )

// ---------------------------------------------------------------------------
// Repairer fake (subclass of the production open seam)
// ---------------------------------------------------------------------------

/**
 * Scripted [FirestoreSensitiveFieldRepairer]: records every call and returns
 * the input unchanged unless a handler is installed — the identity behavior the
 * MockK `answers { thirdArg() }` stubs provided.
 */
internal class FakeFirestoreSensitiveFieldRepairer :
    FirestoreSensitiveFieldRepairer(
        StaticSensitiveFieldCatalog(),
        SensitivePersistenceSelfHealer(FakeLocalDataEncryptionService()),
        FakeUserContentPort(),
    ) {
    data class RepairCall(
        val collectionPath: String,
        val entityId: String,
        val data: Map<String, Any?>,
    )

    val repairInboundCalls = mutableListOf<RepairCall>()
    val encryptOutboundCalls = mutableListOf<RepairCall>()

    var repairInboundHandler: (String, String, Map<String, Any?>) -> Map<String, Any?> =
        { _, _, data -> data }
    var encryptOutboundHandler: suspend (String, String, Map<String, Any?>) -> Map<String, Any?> =
        { _, _, data -> data }
    var hydrateInboundHandler: suspend (String, String, Map<String, Any?>) -> Map<String, Any?> =
        { collectionPath, entityId, data -> repairInboundHandler(collectionPath, entityId, data) }

    override fun repairInbound(
        collectionPath: String,
        entityId: String,
        data: Map<String, Any?>,
    ): Map<String, Any?> {
        repairInboundCalls += RepairCall(collectionPath, entityId, data)
        return repairInboundHandler(collectionPath, entityId, data)
    }

    override suspend fun encryptOutbound(
        collectionPath: String,
        entityId: String,
        data: Map<String, Any?>,
    ): Map<String, Any?> {
        encryptOutboundCalls += RepairCall(collectionPath, entityId, data)
        return encryptOutboundHandler(collectionPath, entityId, data)
    }

    override suspend fun hydrateInbound(
        collectionPath: String,
        entityId: String,
        data: Map<String, Any?>,
    ): Map<String, Any?> {
        repairInboundCalls += RepairCall(collectionPath, entityId, data)
        return hydrateInboundHandler(collectionPath, entityId, data)
    }
}

// ---------------------------------------------------------------------------
// State store fake (subclass of the production open store)
// ---------------------------------------------------------------------------

/**
 * In-memory [FirestoreSyncStateStore] with recorded writes. Defaults mirror the
 * deterministic stores the suites previously defined inline (device-a /
 * mutation-a / fixed clock).
 */
internal class FakeSyncStateStore : FirestoreSyncStateStore() {
    var sequence: Long = 0
    var feedSchemaVersionValue: Long = 0
    val setLastAppliedCalls = mutableListOf<Pair<String, Long>>()
    val setFeedSchemaVersionCalls = mutableListOf<Pair<String, Long>>()

    /** Optional shared ordering log for cross-collaborator sequence assertions. */
    var events: MutableList<String>? = null

    override suspend fun lastAppliedSequence(userId: String): Long {
        events?.add("lastAppliedSequence")
        return sequence
    }

    override suspend fun setLastAppliedSequence(
        userId: String,
        sequence: Long,
    ) {
        events?.add("setLastAppliedSequence")
        setLastAppliedCalls += userId to sequence
        this.sequence = sequence
    }

    override suspend fun feedSchemaVersion(userId: String): Long = feedSchemaVersionValue

    override suspend fun setFeedSchemaVersion(
        userId: String,
        version: Long,
    ) {
        setFeedSchemaVersionCalls += userId to version
        feedSchemaVersionValue = version
    }

    override suspend fun deviceId(): String = "device-a"

    override fun newClientMutationId(): String = "mutation-a"

    override fun currentTimeMillis(): Long = 1700000001000L
}

// ---------------------------------------------------------------------------
// Event-feed gateway / dispatcher / local store recording fakes
// ---------------------------------------------------------------------------

internal class FakeListenerRegistration : FirestoreSyncEventListenerRegistration {
    var removeCount = 0
        private set

    override fun remove() {
        removeCount++
    }
}

/** Recording [FirestoreSyncEventQueryGateway] for driving the real feed client. */
internal class FakeFeedQueryGateway : FirestoreSyncEventQueryGateway {
    val fetchCalls = mutableListOf<FirestoreSyncEventFeedClient.QueryShape>()
    val listenCalls = mutableListOf<FirestoreSyncEventFeedClient.QueryShape>()
    val listenerCallbacks = mutableListOf<suspend (List<FirestoreSyncEvent>) -> Unit>()
    val registrations = mutableListOf<FakeListenerRegistration>()

    var fetchResult: List<FirestoreSyncEvent> = emptyList()
    var fetchHandler: ((FirestoreSyncEventFeedClient.QueryShape) -> List<FirestoreSyncEvent>)? = null

    override suspend fun fetchEvents(queryShape: FirestoreSyncEventFeedClient.QueryShape): List<FirestoreSyncEvent> {
        fetchCalls += queryShape
        return fetchHandler?.invoke(queryShape) ?: fetchResult
    }

    override fun listen(
        queryShape: FirestoreSyncEventFeedClient.QueryShape,
        onEvents: suspend (List<FirestoreSyncEvent>) -> Unit,
    ): FirestoreSyncEventListenerRegistration {
        listenCalls += queryShape
        listenerCallbacks += onEvents
        val registration = FakeListenerRegistration()
        registrations += registration
        return registration
    }
}

/** Recording [FirestoreSyncEventDispatcher] with a scriptable result / failure. */
internal class RecordingSyncEventDispatcher : FirestoreSyncEventDispatcher {
    val applyCalls = mutableListOf<Pair<String, FirestoreSyncEvent>>()

    var applyHandler: (FirestoreSyncEvent) -> FirestoreSyncEventApplier.ApplyResult =
        { event -> FirestoreSyncEventApplier.ApplyResult(appliedCount = 1, lastAppliedSequence = event.sequence) }
    var applyThrowable: Throwable? = null

    override suspend fun apply(
        userId: String,
        event: FirestoreSyncEvent,
    ): FirestoreSyncEventApplier.ApplyResult {
        applyCalls += userId to event
        applyThrowable?.let { throw it }
        return applyHandler(event)
    }
}

/** Recording [FirestoreSyncLocalStore]; transactions run the block inline. */
internal class RecordingSyncLocalStore : FirestoreSyncLocalStore {
    data class UpsertCall(
        val collectionPath: String,
        val entityId: String,
        val data: Map<String, Any?>,
        val eventDeviceId: String?,
    )

    val upsertCalls = mutableListOf<UpsertCall>()
    val deleteCalls = mutableListOf<Pair<String, String>>()

    /** When set, upsert throws the produced failure for a (collectionPath, entityId) instead of recording it. */
    var upsertFailure: ((collectionPath: String, entityId: String) -> Throwable?)? = null

    /**
     * When set, upsert returns the produced outcome for a (collectionPath, entityId);
     * a Skipped outcome is not recorded as an upsert call, mirroring a doc that was
     * never written.
     */
    var upsertOutcome: ((collectionPath: String, entityId: String) -> UpsertLocalOutcome)? = null

    override suspend fun upsert(
        collectionPath: String,
        entityId: String,
        data: Map<String, Any?>,
        eventDeviceId: String?,
    ): UpsertLocalOutcome {
        upsertFailure?.invoke(collectionPath, entityId)?.let { throw it }
        val outcome = upsertOutcome?.invoke(collectionPath, entityId) ?: UpsertLocalOutcome.Applied
        if (outcome is UpsertLocalOutcome.Applied) {
            upsertCalls += UpsertCall(collectionPath, entityId, data, eventDeviceId)
        }
        return outcome
    }

    override suspend fun delete(
        collectionPath: String,
        entityId: String,
    ) {
        deleteCalls += collectionPath to entityId
    }

    override suspend fun <T> withTransaction(block: suspend () -> T): T = block()
}

/** Recording [FirestoreSyncDocumentCache] subclass: records without touching Firestore. */
internal class RecordingDocumentCache(
    firestore: FirebaseFirestore,
) : FirestoreSyncDocumentCache(firestore) {
    val prefetchCalls = mutableListOf<Pair<String, List<FirestoreSyncEvent>>>()
    var clearCalls = 0
        private set

    override suspend fun prefetch(
        userId: String,
        events: List<FirestoreSyncEvent>,
    ) {
        prefetchCalls += userId to events
    }

    override fun clear() {
        clearCalls++
    }
}

// ---------------------------------------------------------------------------
// Feed-integrity client fakes (subclasses of the production open seams)
// ---------------------------------------------------------------------------

internal class FakeFirestoreSyncFeedMetaClient(
    firestore: FirebaseFirestore,
) : FirestoreSyncFeedMetaClient(firestore) {
    val awaitSyncEventCalls = mutableListOf<Pair<String, Long>>()
    val readFeedStatusCalls = mutableListOf<String>()

    var awaitSyncEventResult: Boolean = true
    var feedStatus: FirestoreSyncFeedStatus? = null

    override suspend fun awaitSyncEvent(
        userId: String,
        sequence: Long,
        attempts: Int,
        delayMillis: Long,
    ): Boolean {
        awaitSyncEventCalls += userId to sequence
        return awaitSyncEventResult
    }

    override suspend fun readFeedStatus(userId: String): FirestoreSyncFeedStatus? {
        readFeedStatusCalls += userId
        return feedStatus
    }
}

internal class FakeFirestoreSyncFeedCallableClient(
    functions: FirebaseFunctions,
) : FirestoreSyncFeedCallableClient(functions) {
    val backfillCalls = mutableListOf<String>()
    val markInitializedCalls = mutableListOf<String>()

    var backfillResult: BackfillSyncFeedResult? = null
    var markInitializedResult: BackfillSyncFeedResult? = null

    override suspend fun backfillIfNeeded(userId: String): BackfillSyncFeedResult? {
        backfillCalls += userId
        return backfillResult
    }

    override suspend fun markFeedInitializedIfNeeded(userId: String): BackfillSyncFeedResult? {
        markInitializedCalls += userId
        return markInitializedResult
    }
}

internal class FakeFirestoreSyncEntityReconciler(
    firestore: FirebaseFirestore = fakeFirestore(),
    ctx: FirestoreSyncContext = testSyncContext(firestore = firestore),
    localStore: FirestoreSyncLocalStore = RecordingSyncLocalStore(),
    pendingSyncLookup: FirestoreSyncPendingSyncLookup = FirestoreSyncPendingSyncLookup(FakeEnclaveDatabase()),
) : FirestoreSyncEntityReconciler(firestore, ctx, emptyMap(), localStore, pendingSyncLookup) {
    val reconcileCalls = mutableListOf<String>()

    var reconcileResult: ReconcileResult = ReconcileResult(upsertsApplied = 0, tombstonesApplied = 0)
    var reconcileFailure: Throwable? = null

    override suspend fun reconcileFromCloudEntitySources(userId: String): ReconcileResult {
        reconcileCalls += userId
        reconcileFailure?.let { throw it }
        return reconcileResult
    }
}

// ---------------------------------------------------------------------------
// Entity adapter fake
// ---------------------------------------------------------------------------

/** Scriptable [EntitySyncAdapter] fake with recorded local writes. */
internal class FakeSyncAdapter<T>(
    override val collectionPath: String,
    var fromFirestoreResult: T? = null,
) : EntitySyncAdapter<T> {
    data class UpsertLocalCall<T>(
        val entity: T,
        val overwrite: Boolean,
    )

    val upsertLocalCalls = mutableListOf<UpsertLocalCall<T>>()
    val deleteLocalCalls = mutableListOf<String>()
    val markSyncedCalls = mutableListOf<List<T>>()
    var claimPendingCalls = 0
        private set

    /** Outcome every [upsertLocal] call reports; set to a Skipped to script a handler-level skip. */
    var upsertLocalOutcome: UpsertLocalOutcome = UpsertLocalOutcome.Applied

    override suspend fun claimPending() {
        claimPendingCalls++
    }

    override suspend fun getClaimedForSync(): List<T> = emptyList()

    override suspend fun markSynced(entities: List<T>) {
        markSyncedCalls += entities
    }

    override suspend fun toFirestore(local: T): Map<String, Any?> = emptyMap()

    override fun fromFirestore(doc: DocumentSnapshot): T? = fromFirestoreResult

    override suspend fun upsertLocal(
        entity: T,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        upsertLocalCalls += UpsertLocalCall(entity, overwrite)
        return upsertLocalOutcome
    }

    override suspend fun deleteLocal(id: String) {
        deleteLocalCalls += id
    }

    override fun getEntityId(entity: T): String = entity.toString()
}

// ---------------------------------------------------------------------------
// Fake EnclaveDatabase — never opened; DAO getters return recording fakes
// ---------------------------------------------------------------------------

/**
 * Hand-written [EnclaveDatabase] subclass whose DAO getters return the
 * recording fakes from this package (and [FakeChatDao] for the abstract
 * ChatDao). The database is never opened: [createOpenHelper] throws if any
 * code path tries, matching the filler role the relaxed mock played.
 */
internal class FakeEnclaveDatabase : EnclaveDatabase() {
    val chatDaoFake = FakeChatDao()
    val messageQueryDaoHandle = recordingDao<MessageQueryDao>()
    val messageCommandDaoHandle = recordingDao<MessageCommandDao>()
    val messageSyncCommandDaoHandle = recordingDao<MessageSyncCommandDao>()

    override fun chatDao(): ChatDao = chatDaoFake

    override fun messageQueryDao(): MessageQueryDao = messageQueryDaoHandle.dao

    override fun messageCommandDao(): MessageCommandDao = messageCommandDaoHandle.dao

    override fun messageSyncCommandDao(): MessageSyncCommandDao = messageSyncCommandDaoHandle.dao

    override fun chatSummaryDao(): ChatSummaryDao = FakeChatSummaryDao()

    override fun localModelsDao(): LocalModelsDao = recordingDao<LocalModelsDao>().dao

    override fun localModelConfigurationsDao(): LocalModelConfigurationsDao = recordingDao<LocalModelConfigurationsDao>().dao

    override fun apiModelConfigurationsDao(): ApiModelConfigurationsDao = recordingDao<ApiModelConfigurationsDao>().dao

    override fun apiCredentialsDao(): ApiCredentialsDao = recordingDao<ApiCredentialsDao>().dao

    override fun defaultModelsDao(): DefaultModelsDao = recordingDao<DefaultModelsDao>().dao

    override fun webSearchSourceDao(): WebSearchSourceDao = recordingDao<WebSearchSourceDao>().dao

    override fun messageVisionAnalysisDao(): MessageVisionAnalysisDao = recordingDao<MessageVisionAnalysisDao>().dao

    override fun embeddingDao(): EmbeddingDao = recordingDao<EmbeddingDao>().dao

    override fun ttsProviderDao(): TtsProviderDao = recordingDao<TtsProviderDao>().dao

    override fun liveVoiceProviderDao(): LiveVoiceProviderDao = recordingDao<LiveVoiceProviderDao>().dao

    override fun memoriesDao(): MemoriesDao = recordingDao<MemoriesDao>().dao

    override fun mediaProviderDao(): MediaProviderDao = recordingDao<MediaProviderDao>().dao

    override fun libraryFolderDao(): LibraryFolderDao = recordingDao<LibraryFolderDao>().dao

    override fun libraryItemDao(): LibraryItemDao = recordingDao<LibraryItemDao>().dao

    override fun libraryItemMutationDao(): LibraryItemMutationDao = recordingDao<LibraryItemMutationDao>().dao

    override fun libraryItemSyncDao(): LibraryItemSyncDao = recordingDao<LibraryItemSyncDao>().dao

    override fun libraryItemStateDao(): LibraryItemStateDao = recordingDao<LibraryItemStateDao>().dao

    override fun artifactBlockEmbeddingDao(): ArtifactBlockEmbeddingDao = recordingDao<ArtifactBlockEmbeddingDao>().dao

    override fun messageFileDao(): MessageFileDao = recordingDao<MessageFileDao>().dao

    override fun messageTranscriptSegmentDao(): MessageTranscriptSegmentDao = FakeMessageTranscriptSegmentDao()

    override fun steerSegmentDao(): SteerSegmentDao = recordingDao<SteerSegmentDao>().dao

    override fun cleanupDao(): CleanupDao = recordingDao<CleanupDao>().dao

    override fun utilityModelsDao(): UtilityModelsDao = recordingDao<UtilityModelsDao>().dao

    override fun messageInferenceTelemetryDao(): MessageInferenceTelemetryDao = FakeMessageInferenceTelemetryDao()

    override fun firestoreSyncPlaceholderDao(): FirestoreSyncPlaceholderDao = FakeFirestoreSyncPlaceholderDao()

    override fun messageCommittedInferencePromptDao(): MessageCommittedInferencePromptDao =
        recordingDao<MessageCommittedInferencePromptDao>().dao

    override fun telemetryEventDao(): TelemetryEventDao = FakeTelemetryEventDao()

    override fun profileCorpusDao(): ProfileCorpusDao = recordingDao<ProfileCorpusDao>().dao

    override fun profileFindingsDao(): ProfileFindingsDao = recordingDao<ProfileFindingsDao>().dao

    override fun profileAnalysisRunDao(): ProfileAnalysisRunDao = recordingDao<ProfileAnalysisRunDao>().dao

    override fun cacChatBindingDao(): CacChatBindingDao = recordingDao<CacChatBindingDao>().dao

    override fun serverContentHashDao(): com.browntowndev.enclave.core.infrastructure.data.local.ServerContentHashDao =
        recordingDao<com.browntowndev.enclave.core.infrastructure.data.local.ServerContentHashDao>().dao

    protected override fun createOpenHelper(config: androidx.room.DatabaseConfiguration): SupportSQLiteOpenHelper =
        throw UnsupportedOperationException("FakeEnclaveDatabase is never opened")

    protected override fun createInvalidationTracker(): InvalidationTracker = InvalidationTracker(this)

    override fun clearAllTables() = Unit
}

// ---------------------------------------------------------------------------
// Shared FirestoreSyncContext factory
// ---------------------------------------------------------------------------

/**
 * A real [FirestoreSyncContext] wired over fakes — the shared replacement for
 * the per-test `createContext()` MockK filler blocks in this package.
 */
/** Fake persisted owner; [uid] null (unset) unless a test needs a named owner. */
internal fun fakeLocalDataOwner(uid: String? = null): LocalDataOwner =
    LocalDataOwner(FakeSettingsPort(SettingsData(localDataOwnerUid = uid)))

internal fun testSyncContext(
    firestore: FirebaseFirestore = fakeFirestore(),
    daos: FirestoreSyncDaos = testFirestoreSyncDaos(),
    localEncryption: LocalDataEncryptionService = FakeLocalDataEncryptionService(),
    emitter: SyncExpectedFailureEmitter =
        SyncExpectedFailureEmitter(FakeTelemetry(), SystemClock(), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)),
    cryptoManager: CryptoManagerPort = FakeCryptoManagerPort(),
    repairer: FirestoreSensitiveFieldRepairer = FakeFirestoreSensitiveFieldRepairer(),
    apiKeyManager: ApiKeyManager = testApiKeyManager(),
    embeddingCoordinator: EmbeddingRegenerationCoordinator = testEmbeddingRegenerationCoordinator(),
    userId: String? = "user-1",
    userIdProviderOverride: (() -> String?)? = null,
    purgeInProgress: AtomicBoolean = AtomicBoolean(false),
    searchToolSettingsSyncQueue: SearchToolSettingsSyncQueue? = null,
    settingsRepository: SettingsRepositoryImpl? = null,
    localDataOwner: LocalDataOwner = fakeLocalDataOwner(),
): FirestoreSyncContext =
    FirestoreSyncContext(
        firestore = firestore,
        daos = daos,
        localEncryption = localEncryption,
        sensitiveSelfHealer = SensitivePersistenceSelfHealer(localEncryption),
        firestoreSensitiveFieldRepairer = repairer,
        cryptoManager = cryptoManager,
        emitter = emitter,
        apiKeyManager = apiKeyManager,
        embeddingCoordinator = embeddingCoordinator,
        userIdProvider = userIdProviderOverride ?: { userId },
        purgeInProgress = purgeInProgress,
        searchToolSettingsSyncQueue = searchToolSettingsSyncQueue,
        settingsRepository = settingsRepository,
        localDataOwner = localDataOwner,
    )
