package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class CloudSyncTriggerTest {
    private lateinit var workManager: WorkManager
    private lateinit var entitlementPort: FakeEntitlementPort
    private lateinit var trigger: CloudSyncTrigger
    private lateinit var telemetryEventPort: FakeTelemetryEventPort
    private var currentUid: String? = "user-1"

    @BeforeEach
    fun setup() {
        currentUid = "user-1"
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Real WorkManager with BOTH executors synchronous (the DownloadWorkScheduler /
        // TestDoubles house pattern): constraint-bearing work stays ENQUEUED under the
        // test driver until constraints are forced met, so unique-work policy
        // resolution is observable as WorkInfo state. A no-op main executor
        // (Executor { }) must NOT be used here: WorkManager posts internal
        // state/constraint delivery on its main-thread executor, and dropping those
        // posts lets enqueued work start (and fail) mid-test, corrupting the states
        // these tests assert on.
        val config =
            Configuration
                .Builder()
                .setTaskExecutor(
                    androidx.work.impl.utils
                        .SynchronousExecutor(),
                ).setExecutor(
                    androidx.work.impl.utils
                        .SynchronousExecutor(),
                ).build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        workManager = WorkManager.getInstance(context)
        entitlementPort = FakeEntitlementPort()
        telemetryEventPort = FakeTelemetryEventPort()
        trigger =
            CloudSyncTrigger(
                workManager,
                FakeLoggingPort(),
                entitlementPort,
                SyncExpectedFailureEmitter(EmitOperationOutcomeUseCase(telemetryEventPort), FakeLoggingPort(), SystemClock(), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)),
                CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            ) { currentUid }
    }

    private fun uniqueWork(name: String): List<WorkInfo> = workManager.getWorkInfosForUniqueWork(name).get()

    @Nested
    @DisplayName("trigger")
    inner class TriggerTests {
        @Test
        @DisplayName("enqueues unique work with correct names")
        fun enqueuesUniqueWorkWithCorrectNames() {
            trigger.trigger()

            val sync = uniqueWork("enclave_sync")
            assertEquals(1, sync.size)
            assertTrue(sync.single().tags.contains(SyncWorker::class.java.name))

            val media = uniqueWork("enclave_media_sync")
            assertEquals(1, media.size)
            assertTrue(media.single().tags.contains(MediaCloudSyncWorker::class.java.name))

            val files = uniqueWork("enclave_file_sync")
            assertEquals(1, files.size)
            assertTrue(files.single().tags.contains(MessageFileCloudSyncWorker::class.java.name))
            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
        }
    }

    @Test
    @DisplayName("triggerMetadata uses APPEND_OR_REPLACE policy")
    fun triggerMetadataUsesAppendOrReplace() {
        trigger.triggerMetadata()
        trigger.triggerMetadata()

        // APPEND_OR_REPLACE appends to the in-flight chain instead of cancelling it:
        // the first request stays ENQUEUED and the second is BLOCKED behind it.
        // (Selected by state, not by index: getWorkInfosForUniqueWork has no
        // ORDER BY — WorkSpecDao's query probes by primary key — so the list order
        // is not insertion order against a real WorkManager.)
        val infos = uniqueWork("enclave_sync")
        assertEquals(2, infos.size)
        assertEquals(
            setOf(WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED),
            infos.map { it.state }.toSet(),
        )
    }

    @Test
    @DisplayName("triggerMedia uses REPLACE policy")
    fun triggerMediaUsesReplace() {
        trigger.triggerMedia()
        val first = uniqueWork("enclave_media_sync").single()
        assertEquals(WorkInfo.State.ENQUEUED, first.state)

        trigger.triggerMedia()

        // REPLACE cancels the previous pending request and enqueues a fresh one.
        // Against a REAL WorkManager the cancelled predecessor is not observable
        // after the second enqueue: EnqueueRunnable deletes the superseded
        // WorkSpec row in the same operation (the FakeWorkManager-era expectation
        // of [CANCELLED, ENQUEUED] cannot occur). REPLACE is therefore asserted in
        // its observable form: exactly one record remains, it is ENQUEUED, and it
        // is a different request than the first (replaced, not kept/coalesced).
        val infos = uniqueWork("enclave_media_sync")
        assertEquals(1, infos.size)
        assertEquals(WorkInfo.State.ENQUEUED, infos.single().state)
        assertTrue(infos.single().id != first.id)
    }

    @Test
    @DisplayName("triggerFiles uses REPLACE policy")
    fun triggerFilesUsesReplace() {
        trigger.triggerFiles()
        val first = uniqueWork("enclave_file_sync").single()
        assertEquals(WorkInfo.State.ENQUEUED, first.state)

        trigger.triggerFiles()

        // See triggerMediaUsesReplace: REPLACE's cancelled predecessor is pruned
        // by the same enqueue, so assert the observable form (one ENQUEUED
        // record with a fresh id).
        val infos = uniqueWork("enclave_file_sync")
        assertEquals(1, infos.size)
        assertEquals(WorkInfo.State.ENQUEUED, infos.single().state)
        assertTrue(infos.single().id != first.id)
    }

    @Nested
    @DisplayName("not entitled")
    inner class NotEntitledTests {
        @BeforeEach
        fun blockSync() {
            entitlementPort.setEntitlementState(EntitlementState.NotEntitled)
        }

        @Test
        @DisplayName("trigger enqueues nothing")
        fun triggerEnqueuesNothing() {
            trigger.trigger()

            assertTrue(uniqueWork("enclave_sync").isEmpty())
            assertTrue(uniqueWork("enclave_media_sync").isEmpty())
            assertTrue(uniqueWork("enclave_media_download").isEmpty())
            assertTrue(uniqueWork("enclave_file_sync").isEmpty())
        }

        @Test
        @DisplayName("each sync trigger enqueues nothing")
        fun eachSyncTriggerEnqueuesNothing() {
            trigger.triggerMetadata()
            trigger.triggerMedia()
            trigger.triggerMediaDownload()
            trigger.triggerFiles()

            assertTrue(uniqueWork("enclave_sync").isEmpty())
            assertTrue(uniqueWork("enclave_media_sync").isEmpty())
            assertTrue(uniqueWork("enclave_media_download").isEmpty())
            assertTrue(uniqueWork("enclave_file_sync").isEmpty())
        }

        @Test
        @DisplayName("purge triggers still enqueue")
        fun purgeTriggersStillEnqueue() {
            trigger.triggerCloudChatsPurge(1_700_000_000_000L)
            trigger.triggerCloudMediaPurge(1_700_000_000_000L)
            trigger.triggerCloudMemoriesPurge(1_700_000_000_000L)
            trigger.triggerCloudArtifactsPurge(1_700_000_000_000L)

            assertEquals(1, uniqueWork("cloud_purge_CHATS").size)
            assertEquals(1, uniqueWork("cloud_purge_MEDIA").size)
            assertEquals(1, uniqueWork("cloud_purge_MEMORIES").size)
            assertEquals(1, uniqueWork("cloud_purge_ARTIFACTS").size)
        }
    }

    @Test
    @DisplayName("skips enqueue when no signed-in user")
    fun skipsEnqueueWhenSignedOut() {
        currentUid = null

        trigger.trigger()
        trigger.triggerCloudChatsPurge(1_700_000_000_000L)

        assertTrue(uniqueWork(CloudSyncTrigger.WORK_SYNC).isEmpty())
        assertTrue(uniqueWork(CloudSyncTrigger.WORK_MEDIA_SYNC).isEmpty())
        assertTrue(uniqueWork(CloudSyncTrigger.WORK_MEDIA_DOWNLOAD).isEmpty())
        assertTrue(uniqueWork(CloudSyncTrigger.WORK_FILE_SYNC).isEmpty())
        assertTrue(uniqueWork("cloud_purge_CHATS").isEmpty())
    }

    @Test
    @DisplayName("not entitled trigger emits one expected enqueue outcome")
    fun notEntitledTriggerEmitsOneOutcome() {
        entitlementPort.setEntitlementState(EntitlementState.NotEntitled)

        trigger.trigger()

        val outcome = telemetryEventPort.emittedOperationOutcomes.single()
        assertEquals(OPERATION_SYNC_ENQUEUE, outcome.operationName)
        assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
        assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
        assertEquals(OperationErrorType.AUTH_NOT_ENTITLED, outcome.errorType)
        assertEquals("subscription_required;work=all", outcome.errorMessage)
    }

    @Test
    @DisplayName("signed-out triggers emit one expected outcome per skipped work")
    fun signedOutTriggersEmitPerSkip() {
        currentUid = null

        trigger.trigger()
        trigger.triggerCloudChatsPurge(1_700_000_000_000L)

        val outcomes = telemetryEventPort.emittedOperationOutcomes
        assertEquals(5, outcomes.size)
        assertTrue(outcomes.all { it.operationName == OPERATION_SYNC_ENQUEUE })
        assertTrue(outcomes.all { it.errorType == OperationErrorType.AUTH_UNAUTHENTICATED })
        assertEquals(
            setOf(
                "no_signed_in_user;work=enclave_sync",
                "no_signed_in_user;work=enclave_media_sync",
                "no_signed_in_user;work=enclave_media_download",
                "no_signed_in_user;work=enclave_file_sync",
                "no_signed_in_user;work=cloud_purge_CHATS",
            ),
            outcomes.map { it.errorMessage }.toSet(),
        )
    }

    @Test
    @DisplayName("cancelled scope emits nothing on signed-out skip")
    fun cancelledScopeEmitsNothing() {
        currentUid = null
        val job = SupervisorJob()
        job.cancel()
        val cancelledTrigger =
            CloudSyncTrigger(
                workManager,
                FakeLoggingPort(),
                entitlementPort,
                SyncExpectedFailureEmitter(EmitOperationOutcomeUseCase(telemetryEventPort), FakeLoggingPort(), SystemClock(), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)),
                CoroutineScope(job),
            ) { currentUid }

        cancelledTrigger.triggerMetadata()

        assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
    }

    @Test
    @DisplayName("cancelAllSyncWork cancels all sync unique work queues")
    fun cancelAllSyncWorkCancelsAllQueues() {
        trigger.trigger()
        trigger.triggerCloudChatsPurge(1_700_000_000_000L)

        trigger.cancelAllSyncWork()

        assertTrue(uniqueWork(CloudSyncTrigger.WORK_SYNC).all { it.state == WorkInfo.State.CANCELLED })
        assertTrue(uniqueWork(CloudSyncTrigger.WORK_MEDIA_SYNC).all { it.state == WorkInfo.State.CANCELLED })
        assertTrue(uniqueWork(CloudSyncTrigger.WORK_MEDIA_DOWNLOAD).all { it.state == WorkInfo.State.CANCELLED })
        assertTrue(uniqueWork(CloudSyncTrigger.WORK_FILE_SYNC).all { it.state == WorkInfo.State.CANCELLED })
        assertTrue(uniqueWork("cloud_purge_CHATS").all { it.state == WorkInfo.State.CANCELLED })
    }
}
