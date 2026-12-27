package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.browntowndev.enclave.application.usecase.sync.SyncPendingChangesUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class SyncWorkerTest {
    private lateinit var context: Context
    private val cloudSyncPort = FakeCloudSyncPort()
    private val loggingPort = FakeLoggingPort()
    private val telemetryEventPort = FakeTelemetryEventPort()
    private var currentUid: String? = "user-1"

    private fun originInput(uid: String = "user-1") = workDataOf(CloudSyncTrigger.KEY_ORIGIN_UID to uid)

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        currentUid = "user-1"
    }

    @Test
    fun `doWork delegates to syncPendingChanges`() =
        runTest {
            cloudSyncPort.syncPendingResult = Result.success(Unit)

            val worker =
                TestListenableWorkerBuilder<SyncWorker>(context)
                    .setInputData(originInput())
                    .setWorkerFactory(SyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertEquals(1, cloudSyncPort.count("syncPending"))
        }

    @Test
    fun `doWork returns failure when origin UID mismatches current user`() =
        runTest {
            currentUid = "user-2"

            val worker =
                TestListenableWorkerBuilder<SyncWorker>(context)
                    .setInputData(originInput("user-1"))
                    .setWorkerFactory(SyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            assertEquals(0, cloudSyncPort.count("syncPending"))
        }

    @Test
    fun `doWork returns failure when origin UID is missing`() =
        runTest {
            val worker =
                TestListenableWorkerBuilder<SyncWorker>(context)
                    .setWorkerFactory(SyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            assertEquals(0, cloudSyncPort.count("syncPending"))
        }

    @Test
    fun `doWork returns retry when syncPendingChanges returns failure`() =
        runTest {
            cloudSyncPort.syncPendingResult = Result.failure(RuntimeException("Vault locked"))

            val worker =
                TestListenableWorkerBuilder<SyncWorker>(context)
                    .setInputData(originInput())
                    .setWorkerFactory(SyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
        }

    @Test
    fun `doWork returns retry when syncPendingChanges throws`() =
        runTest {
            cloudSyncPort.syncPendingThrowable = RuntimeException("Unexpected")

            val worker =
                TestListenableWorkerBuilder<SyncWorker>(context)
                    .setInputData(originInput())
                    .setWorkerFactory(SyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
        }

    @Test
    fun `doWork returns failure when syncPendingChanges fails permission denied`() =
        runTest {
            cloudSyncPort.syncPendingResult =
                Result.failure(
                    FirebaseFirestoreException(
                        "PERMISSION_DENIED: Missing or insufficient permissions.",
                        FirebaseFirestoreException.Code.PERMISSION_DENIED,
                    ),
                )

            val worker =
                TestListenableWorkerBuilder<SyncWorker>(context)
                    .setInputData(originInput())
                    .setWorkerFactory(SyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
        }

    @Test
    fun `doWork returns failure when syncPendingChanges throws permission denied`() =
        runTest {
            cloudSyncPort.syncPendingThrowable =
                FirebaseFirestoreException(
                    "PERMISSION_DENIED: Missing or insufficient permissions.",
                    FirebaseFirestoreException.Code.PERMISSION_DENIED,
                )

            val worker =
                TestListenableWorkerBuilder<SyncWorker>(context)
                    .setInputData(originInput())
                    .setWorkerFactory(SyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
        }

    @Test
    fun `doWork returns failure when permission denied is wrapped`() =
        runTest {
            cloudSyncPort.syncPendingResult =
                Result.failure(
                    RuntimeException(
                        "Sync call failed",
                        FirebaseFirestoreException(
                            "PERMISSION_DENIED: Missing or insufficient permissions.",
                            FirebaseFirestoreException.Code.PERMISSION_DENIED,
                        ),
                    ),
                )

            val worker =
                TestListenableWorkerBuilder<SyncWorker>(context)
                    .setInputData(originInput())
                    .setWorkerFactory(SyncWorkerFactory())
                    .build()

            val result = worker.doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
        }

    private fun buildWorker(input: androidx.work.Data = originInput()): SyncWorker =
        TestListenableWorkerBuilder<SyncWorker>(context)
            .setInputData(input)
            .setWorkerFactory(SyncWorkerFactory())
            .build()

    @Test
    fun `success emits one SUCCESS cloud sync outcome and records no exceptional failure`() =
        runTest {
            cloudSyncPort.syncPendingResult = Result.success(Unit)

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cloud.sync", outcome.operationName)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertEquals(null, outcome.failureClass)
            assertEquals(null, outcome.errorType)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `transient failure emits EXPECTED outcome and records no exceptional failure`() =
        runTest {
            cloudSyncPort.syncPendingResult = Result.failure(RuntimeException("Vault locked"))

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cloud.sync", outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.UNKNOWN, outcome.errorType)
            assertEquals(false, outcome.isTerminal)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `permission denied emits EXCEPTIONAL outcome and records exceptional failure exactly once`() =
        runTest {
            cloudSyncPort.syncPendingResult =
                Result.failure(
                    FirebaseFirestoreException(
                        "PERMISSION_DENIED: Missing or insufficient permissions.",
                        FirebaseFirestoreException.Code.PERMISSION_DENIED,
                    ),
                )

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cloud.sync", outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(OperationErrorType.AUTH_NOT_ENTITLED, outcome.errorType)
            assertEquals(true, outcome.isTerminal)
            assertEquals(1, loggingPort.exceptionalCalls.size)
            assertEquals("SyncWorker", loggingPort.exceptionalCalls.single().tag)
        }

    @Test
    fun `origin UID mismatch emits EXCEPTIONAL auth outcome and records exactly once`() =
        runTest {
            currentUid = "user-2"

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cloud.sync", outcome.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
            assertEquals("origin_uid_mismatch", outcome.errorMessage)
            assertEquals(1, loggingPort.exceptionalCalls.size)
            assertEquals(0, cloudSyncPort.count("syncPending"))
        }

    @Test
    fun `cancellation propagates and emits no outcome or exceptional record`() =
        runTest {
            cloudSyncPort.syncPendingThrowable = CancellationException("cancelled")

            var thrown: CancellationException? = null
            try {
                buildWorker().doWork()
            } catch (e: CancellationException) {
                thrown = e
            }

            assertNotNull(thrown)
            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    private inner class SyncWorkerFactory : androidx.work.WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker? =
            SyncWorker(
                appContext,
                workerParameters,
                SyncPendingChangesUseCase(cloudSyncPort),
                loggingPort,
                { currentUid },
                EmitOperationOutcomeUseCase(telemetryEventPort),
                SystemClock(),
            )
    }
}
