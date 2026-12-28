package com.browntowndev.enclave.core.infrastructure.data.sync

import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.security.StartCloudSyncListeningUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingRegenerationEnqueuePort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.concurrent.Executor

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class InitialSyncWorkerTest {
    private lateinit var context: Context
    private lateinit var workManager: WorkManager
    private val cloudSyncPort = FakeCloudSyncPort()
    private val loggingPort = FakeLoggingPort()
    private val telemetryEventPort = FakeTelemetryEventPort()
    private val enqueuePort = FakeEmbeddingRegenerationEnqueuePort()
    private val resumePendingCalls: Int
        get() = enqueuePort.resumeCount
    private lateinit var startCloudSyncListeningUseCase: StartCloudSyncListeningUseCase
    private lateinit var cloudSyncTrigger: CloudSyncTrigger
    private var currentUid: String? = "user-1"

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        currentUid = "user-1"
        // Holding background executor: triggered work stays ENQUEUED and observable.
        val config =
            Configuration
                .Builder()
                .setTaskExecutor(
                    androidx.work.impl.utils
                        .SynchronousExecutor(),
                ).setExecutor(Executor { })
                .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
        workManager = WorkManager.getInstance(context)
        val entitlementPort = FakeEntitlementPort(EntitlementState.Entitled())
        startCloudSyncListeningUseCase = StartCloudSyncListeningUseCase(cloudSyncPort, entitlementPort)
        cloudSyncTrigger =
            CloudSyncTrigger(workManager, loggingPort, FakeEntitlementPort(EntitlementState.Entitled()), SyncExpectedFailureEmitter(EmitOperationOutcomeUseCase(telemetryEventPort), loggingPort, SystemClock(), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)), CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)) {
                currentUid
            }
    }

    private fun mediaDownloadWorkCount(): Int = workManager.getWorkInfosForUniqueWork("enclave_media_download").get().size

    @Test
    fun `doWork delegates to startCloudSyncListeningUseCase and returns success`() =
        runTest {
            cloudSyncPort.syncAllResult = Result.success(Unit)

            val worker =
                TestListenableWorkerBuilder<InitialSyncWorker>(context)
                    .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user-1"))
                    .setWorkerFactory(InitialSyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            // The real use case ran exactly one upload-first pass.
            assertEquals(1, cloudSyncPort.count("syncAll"))
            assertEquals(1, mediaDownloadWorkCount())
        }

    @Test
    fun `doWork respects input data for uploadLocalFirst`() =
        runTest {
            cloudSyncPort.syncAllResult = Result.success(Unit)

            val worker =
                TestListenableWorkerBuilder<InitialSyncWorker>(context)
                    .setInputData(
                        workDataOf(
                            InitialSyncWorker.KEY_UPLOAD_LOCAL_FIRST to false,
                            CloudSyncTrigger.KEY_ORIGIN_UID to "user-1",
                        ),
                    ).setWorkerFactory(InitialSyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            // uploadLocalFirst = false skips the upload pass entirely.
            assertEquals(0, cloudSyncPort.count("syncAll"))
            assertTrue(cloudSyncPort.count("startListening") == 1)
        }

    @Test
    fun `doWork returns failure when startCloudSyncListeningUseCase fails`() =
        runTest {
            cloudSyncPort.syncAllResult = Result.failure(RuntimeException("Sync error"))

            val worker =
                TestListenableWorkerBuilder<InitialSyncWorker>(context)
                    .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user-1"))
                    .setWorkerFactory(InitialSyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.failure(workDataOf(InitialSyncWorker.KEY_PROGRESS_STATUS to "Sync error")), result)
            assertEquals(0, mediaDownloadWorkCount())
        }

    @Test
    fun `doWork returns success without media download when subscription required`() =
        runTest {
            workerUseCase =
                StartCloudSyncListeningUseCase(
                    cloudSyncPort,
                    FakeEntitlementPort(EntitlementState.NotEntitled),
                )

            val worker =
                TestListenableWorkerBuilder<InitialSyncWorker>(context)
                    .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user-1"))
                    .setWorkerFactory(InitialSyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertEquals(0, cloudSyncPort.count("syncAll"))
            assertEquals(0, mediaDownloadWorkCount())
        }

    @Test
    fun `doWork returns failure when origin UID mismatches current user`() =
        runTest {
            currentUid = "user-2"

            val worker =
                TestListenableWorkerBuilder<InitialSyncWorker>(context)
                    .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user-1"))
                    .setWorkerFactory(InitialSyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(
                ListenableWorker.Result.failure(workDataOf(InitialSyncWorker.KEY_PROGRESS_STATUS to "origin_uid_mismatch")),
                result,
            )
            assertEquals(0, cloudSyncPort.count("syncAll"))
            assertEquals(0, cloudSyncPort.count("startListening"))
        }

    private var workerUseCase: StartCloudSyncListeningUseCase? = null

    @Test
    fun `success emits one SUCCESS initial sync outcome and records no exceptional failure`() =
        runTest {
            cloudSyncPort.syncAllResult = Result.success(Unit)

            val worker =
                TestListenableWorkerBuilder<InitialSyncWorker>(context)
                    .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user-1"))
                    .setWorkerFactory(InitialSyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cloud.sync.initial", outcome.operationName)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `subscription required returns success but emits EXPECTED auth outcome without exceptional record`() =
        runTest {
            workerUseCase =
                StartCloudSyncListeningUseCase(
                    cloudSyncPort,
                    FakeEntitlementPort(EntitlementState.NotEntitled),
                )

            val worker =
                TestListenableWorkerBuilder<InitialSyncWorker>(context)
                    .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user-1"))
                    .setWorkerFactory(InitialSyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cloud.sync.initial", outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.AUTH_NOT_ENTITLED, outcome.errorType)
            assertEquals("subscription_required", outcome.errorMessage)
            assertEquals(false, outcome.isTerminal)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `failed sync emits EXCEPTIONAL outcome and records exceptional failure exactly once`() =
        runTest {
            cloudSyncPort.syncAllResult = Result.failure(RuntimeException("Sync error"))

            val worker =
                TestListenableWorkerBuilder<InitialSyncWorker>(context)
                    .setInputData(workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user-1"))
                    .setWorkerFactory(InitialSyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertTrue(result is ListenableWorker.Result.Failure)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cloud.sync.initial", outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(true, outcome.isTerminal)
            assertEquals(1, loggingPort.exceptionalCalls.size)
            assertEquals("InitialSyncWorker", loggingPort.exceptionalCalls.single().tag)
        }

    @Test
    fun `doWork promotes worker to foreground and resumes pending indexing on success`() =
        runTest {
            cloudSyncPort.syncAllResult = Result.success(Unit)
            val foregroundUpdater = RecordingForegroundUpdater()

            val worker =
                InitialSyncWorker(
                    context,
                    realWorkerParameters(
                        inputData = workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user-1"),
                        foregroundUpdater = foregroundUpdater,
                    ),
                    startCloudSyncListeningUseCase,
                    loggingPort,
                    cloudSyncTrigger,
                    { currentUid },
                    EmitOperationOutcomeUseCase(telemetryEventPort),
                    SystemClock(),
                    enqueuePort,
                )

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertTrue(foregroundUpdater.updates.isNotEmpty())
            assertEquals(1, resumePendingCalls)
        }

    @Test
    fun `doWork still succeeds when post-sync indexing resume fails`() =
        runTest {
            cloudSyncPort.syncAllResult = Result.success(Unit)
            enqueuePort.resumeFailure = IllegalStateException("resume blew up")

            val worker =
                InitialSyncWorker(
                    context,
                    realWorkerParameters(
                        inputData = workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user-1"),
                    ),
                    startCloudSyncListeningUseCase,
                    loggingPort,
                    cloudSyncTrigger,
                    { currentUid },
                    EmitOperationOutcomeUseCase(telemetryEventPort),
                    SystemClock(),
                    enqueuePort,
                )

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertEquals(1, resumePendingCalls)
        }

    @Test
    fun `IOException retries before max attempts and fails once attempt limit reached`() =
        runTest {
            cloudSyncPort.syncAllResult = Result.failure(java.io.IOException("network dropped"))

            val retryingWorker =
                InitialSyncWorker(
                    context,
                    realWorkerParameters(
                        inputData = workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user-1"),
                        runAttemptCount = 2,
                    ),
                    startCloudSyncListeningUseCase,
                    loggingPort,
                    cloudSyncTrigger,
                    { currentUid },
                    EmitOperationOutcomeUseCase(telemetryEventPort),
                    SystemClock(),
                    enqueuePort,
                )
            assertEquals(ListenableWorker.Result.retry(), retryingWorker.doWork())

            val terminalWorker =
                InitialSyncWorker(
                    context,
                    realWorkerParameters(
                        inputData = workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to "user-1"),
                        runAttemptCount = 3,
                    ),
                    startCloudSyncListeningUseCase,
                    loggingPort,
                    cloudSyncTrigger,
                    { currentUid },
                    EmitOperationOutcomeUseCase(telemetryEventPort),
                    SystemClock(),
                    enqueuePort,
                )
            val terminalResult = terminalWorker.doWork()
            assertEquals(
                ListenableWorker.Result.failure(workDataOf(InitialSyncWorker.KEY_PROGRESS_STATUS to "network dropped")),
                terminalResult,
            )
        }

    private inner class InitialSyncWorkerFactory : androidx.work.WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker? =
            InitialSyncWorker(
                appContext,
                workerParameters,
                workerUseCase ?: startCloudSyncListeningUseCase,
                loggingPort,
                cloudSyncTrigger,
                { currentUid },
                EmitOperationOutcomeUseCase(telemetryEventPort),
                SystemClock(),
                enqueuePort,
            )
    }
}
