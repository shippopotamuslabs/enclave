package com.browntowndev.enclave.core.infrastructure.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.browntowndev.enclave.core.infrastructure.data.inertWorkManager
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomRepairSink
import com.browntowndev.enclave.core.infrastructure.data.local.messageDao
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepairApplier
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.core.infrastructure.data.sync.SyncExpectedFailureEmitter
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Shared hand-written test doubles for the repository test suite (ENC-28).
 *
 * Replaces the MockK mocks removed from this package: a recording
 * [CloudSyncTrigger] subclass (over the behavior-preserving `open` seam),
 * an in-memory preferences [DataStore], and factories for the real
 * collaborators wired over a real in-memory Room database. The recording
 * trigger overrides every enqueue entry point, so it defaults to an inert
 * [WorkManager] placeholder (see inertWorkManager, ENC-253) and never
 * resolves a real WorkManager — work-runtime 2.11 made its constructor
 * internal, so no subclass fake can exist.
 */

/** Records every trigger call instead of enqueueing WorkManager work. */
class RecordingCloudSyncTrigger(
    workManager: WorkManager = inertWorkManager(),
    userIdProvider: () -> String? = { "test-user" },
) : CloudSyncTrigger(workManager, FakeEntitlementPort(), SyncExpectedFailureEmitter(FakeTelemetry(), SystemClock(), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), userIdProvider = userIdProvider) {
    var triggerCalls = 0
        private set
    var triggerMetadataCalls = 0
        private set
    var triggerMediaCalls = 0
        private set
    var triggerMediaDownloadCalls = 0
        private set
    var triggerFilesCalls = 0
        private set
    var cancelAllSyncWorkCalls = 0
        private set
    var triggerCloudChatsPurgeCalls = 0
        private set
    var triggerCloudMediaPurgeCalls = 0
        private set
    var triggerCloudMemoriesPurgeCalls = 0
        private set
    var triggerCloudArtifactsPurgeCalls = 0
        private set
    val purgeCutoffs = mutableListOf<Long>()

    /** Optional probe run synchronously at artifacts-purge time, after recording. */
    var onCloudArtifactsPurge: (() -> Unit)? = null

    override fun trigger() {
        triggerCalls++
    }

    override fun triggerMetadata() {
        triggerMetadataCalls++
    }

    override fun triggerMedia() {
        triggerMediaCalls++
    }

    override fun triggerMediaDownload() {
        triggerMediaDownloadCalls++
    }

    override fun triggerFiles() {
        triggerFilesCalls++
    }

    override fun cancelAllSyncWork() {
        cancelAllSyncWorkCalls++
    }

    override fun triggerCloudChatsPurge(cutoffMillis: Long) {
        triggerCloudChatsPurgeCalls++
    }

    override fun triggerCloudMediaPurge(cutoffMillis: Long) {
        triggerCloudMediaPurgeCalls++
    }

    override fun triggerCloudMemoriesPurge(cutoffMillis: Long) {
        triggerCloudMemoriesPurgeCalls++
    }

    override fun triggerCloudArtifactsPurge(cutoffMillis: Long) {
        triggerCloudArtifactsPurgeCalls++
        purgeCutoffs += cutoffMillis
        onCloudArtifactsPurge?.invoke()
    }
}

/** Builds a real [WorkInfo] through its public constructor. */
fun testWorkInfo(
    id: java.util.UUID,
    state: WorkInfo.State,
    outputData: androidx.work.Data = androidx.work.Data.EMPTY,
    tags: Set<String> = emptySet(),
    progress: androidx.work.Data = androidx.work.Data.EMPTY,
): WorkInfo =
    WorkInfo(
        id,
        state,
        tags,
        outputData,
        progress,
        0,
        0,
        androidx.work.Constraints
            .Builder()
            .build(),
        0L,
        null,
        0L,
        WorkInfo.STOP_REASON_NOT_STOPPED,
    )

/** In-memory [DataStore] over a [MutableStateFlow]; updateData applies the transform atomically. */
class InMemoryPreferencesDataStore(
    initial: Preferences = emptyPreferences(),
) : DataStore<Preferences> {
    private val state = MutableStateFlow(initial)

    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val updated = transform(state.value)
        state.value = updated
        return updated
    }
}

/**
 * Real [ApiKeyManager] over Robolectric SharedPreferences and the in-memory
 * preferences DataStore, mirroring the construction in ApiKeyManagerTest
 * without a file-backed DataStore.
 */
fun testApiKeyManager(
    context: Context,
    scope: CoroutineScope,
    prefsName: String,
): ApiKeyManager {
    val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return ApiKeyManager({ prefs }, InMemoryPreferencesDataStore(), scope)
}

/**
 * Real [ChatRepositoryImpl] wired over the database's real DAOs, the real
 * read-repair applier, and the fake-backed sensitive self-healer.
 */
fun EnclaveDatabase.chatRepositoryImpl(
    syncTrigger: CloudSyncTrigger,
    transactionProvider: com.browntowndev.enclave.application.port.repository.TransactionProviderPort =
        com.browntowndev.enclave.core.testing.FakeTransactionProvider(),
    activeChatTurnSnapshotPort: com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort =
        com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort(),
    ingestLibraryItem: com.browntowndev.enclave.application.usecase.library.IngestLibraryItemUseCase =
        testIngestLibraryItemUseCase(
            previewPort = com.browntowndev.enclave.core.testing.FakeLibraryPreviewPort(),
        ),
    getAttachedLibraryDocument: com.browntowndev.enclave.application.usecase.library.GetAttachedLibraryDocumentUseCase =
        com.browntowndev.enclave.application.usecase.library.GetAttachedLibraryDocumentUseCase(
            testLibraryItemPort(
                previewPort = com.browntowndev.enclave.core.testing.FakeLibraryPreviewPort(),
            ),
        ),
): ChatRepositoryImpl =
    ChatRepositoryImpl(
        syncTrigger = syncTrigger,
        chatDao = chatDao(),
        messageDao = messageDao(),
        messageTranscriptSegmentDao = messageTranscriptSegmentDao(),
        webSearchSourceDao = webSearchSourceDao(),
        libraryItemDao = libraryItemDao(),
        libraryItemMutationDao = libraryItemMutationDao(),
        transactionProvider = transactionProvider,
        cleanupDao = cleanupDao(),
        messageInferenceTelemetryDao = messageInferenceTelemetryDao(),
        messageFileDao = messageFileDao(),
        healer = testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
        readRepairApplier = realReadRepairApplier(),
        activeChatTurnSnapshotPort = activeChatTurnSnapshotPort,
        ingestLibraryItem = ingestLibraryItem,
        getAttachedLibraryDocument = getAttachedLibraryDocument,
    )

/** Real [SensitiveRoomReadRepairApplier] wired over the database's real DAOs. */
fun EnclaveDatabase.realReadRepairApplier(): SensitiveRoomReadRepairApplier =
    SensitiveRoomReadRepairApplier(
        chatDao = chatDao(),
        messageDao = messageDao(),
        messageFileDao = messageFileDao(),
        chatSummaryDao = chatSummaryDao(),
        memoriesDao = memoriesDao(),
        messageVisionAnalysisDao = messageVisionAnalysisDao(),
        webSearchSourceDao = webSearchSourceDao(),
        messageTranscriptSegmentDao = messageTranscriptSegmentDao(),
        libraryItemDao = libraryItemDao(),
        apiCredentialsDao = apiCredentialsDao(),
        apiModelConfigurationsDao = apiModelConfigurationsDao(),
        localModelConfigurationsDao = localModelConfigurationsDao(),
        ttsProviderDao = ttsProviderDao(),
        mediaProviderDao = mediaProviderDao(),
        libraryFolderDao = libraryFolderDao(),
        database = this,
    )

/** Real Library item port over this database's DAOs (ENC-1093 test wiring). */
fun EnclaveDatabase.testLibraryItemPort(
    previewPort: com.browntowndev.enclave.application.port.repository.LibraryPreviewPort,
    syncTrigger: CloudSyncTrigger = RecordingCloudSyncTrigger(),
    healer: SensitivePersistenceSelfHealer = testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
): LibraryItemRepositoryImpl =
    LibraryItemRepositoryImpl(
        persistence =
            LibraryItemPersistenceDeps(
                libraryItemDao = libraryItemDao(),
                libraryItemMutationDao = libraryItemMutationDao(),
                libraryItemStateDao = libraryItemStateDao(),
                transactionProvider =
                    com.browntowndev.enclave.core.infrastructure.data.repository.RoomTransactionProvider(this),
            ),
        support =
            LibraryItemSupportDeps(
                healer = healer,
                readRepairSink = SensitiveRoomRepairSink { },
                syncTrigger = syncTrigger,
                clock = com.browntowndev.enclave.core.testing.TestClock(10_000L),
                generateLibraryPreview =
                    com.browntowndev.enclave.application.usecase.library.GenerateLibraryPreviewUseCase(previewPort),
                libraryItemStatePort =
                    LibraryItemStateRepositoryImpl(
                        libraryItemStateDao = libraryItemStateDao(),
                        healer = healer,
                        syncTrigger = syncTrigger,
                    ),
            ),
    )

/** Real ingest use case over this database's DAOs with a recording preview port. */
fun EnclaveDatabase.testIngestLibraryItemUseCase(
    previewPort: com.browntowndev.enclave.application.port.repository.LibraryPreviewPort,
    syncTrigger: CloudSyncTrigger = RecordingCloudSyncTrigger(),
    healer: SensitivePersistenceSelfHealer = testSensitiveSelfHealer(FakeLocalDataEncryptionService()),
    itemDao: com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemDao = libraryItemDao(),
    mutationDao: com.browntowndev.enclave.core.infrastructure.data.local.LibraryItemMutationDao = libraryItemMutationDao(),
): com.browntowndev.enclave.application.usecase.library.IngestLibraryItemUseCase {
    val clock = com.browntowndev.enclave.core.testing.TestClock(10_000L)
    val statePort =
        LibraryItemStateRepositoryImpl(
            libraryItemStateDao = libraryItemStateDao(),
            healer = healer,
            syncTrigger = syncTrigger,
        )
    val port =
        LibraryItemRepositoryImpl(
            persistence =
                LibraryItemPersistenceDeps(
                    libraryItemDao = itemDao,
                    libraryItemMutationDao = mutationDao,
                    libraryItemStateDao = libraryItemStateDao(),
                    transactionProvider =
                        com.browntowndev.enclave.core.infrastructure.data.repository.RoomTransactionProvider(this),
                ),
            support =
                LibraryItemSupportDeps(
                    healer = healer,
                    readRepairSink = SensitiveRoomRepairSink { },
                    syncTrigger = syncTrigger,
                    clock = clock,
                    generateLibraryPreview =
                        com.browntowndev.enclave.application.usecase.library.GenerateLibraryPreviewUseCase(previewPort),
                    libraryItemStatePort = statePort,
                ),
        )
    return com.browntowndev.enclave.application.usecase.library.IngestLibraryItemUseCase(
        port,
        clock,
        com.browntowndev.enclave.core.testing.FakeLivingPublishGatePort(),
        statePort,
    )
}
