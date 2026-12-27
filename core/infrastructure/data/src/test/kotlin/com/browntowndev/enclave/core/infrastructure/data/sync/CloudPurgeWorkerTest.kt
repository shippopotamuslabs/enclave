package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.browntowndev.enclave.application.usecase.sync.PurgeCloudDataUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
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

/**
 * Operation-outcome emission tests for [CloudPurgeWorker] (ENC-842; the
 * worker had no test harness before this ticket).
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class CloudPurgeWorkerTest {
    private lateinit var context: Context
    private val cloudSyncPort = FakeCloudSyncPort()
    private val loggingPort = FakeLoggingPort()
    private val telemetryEventPort = FakeTelemetryEventPort()
    private var currentUid: String? = "user-1"

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        currentUid = "user-1"
    }

    private fun purgeInput(
        type: String? = CloudPurgeWorker.TYPE_CHATS,
        cutoffMillis: Long? = 123L,
        originUid: String? = "user-1",
    ): Data {
        val builder = androidx.work.Data.Builder()
        if (originUid != null) builder.putString(CloudSyncTrigger.KEY_ORIGIN_UID, originUid)
        if (type != null) builder.putString(CloudPurgeWorker.KEY_PURGE_TYPE, type)
        if (cutoffMillis != null) builder.putLong(CloudPurgeWorker.KEY_PURGE_CUTOFF_MILLIS, cutoffMillis)
        return builder.build()
    }

    private fun buildWorker(input: Data = purgeInput()): CloudPurgeWorker =
        TestListenableWorkerBuilder<CloudPurgeWorker>(context)
            .setInputData(input)
            .setWorkerFactory(CloudPurgeWorkerFactory())
            .build()

    @Test
    fun `success emits one SUCCESS cloud purge outcome and records no exceptional failure`() =
        runTest {
            cloudSyncPort.deleteAllChatsResult = Result.success(Unit)

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cloud.purge", outcome.operationName)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertEquals(null, outcome.failureClass)
            assertEquals(null, outcome.errorType)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
            assertEquals(1, cloudSyncPort.count("deleteAllChats"))
        }

    @Test
    fun `failed purge emits EXPECTED outcome and records no exceptional failure`() =
        runTest {
            cloudSyncPort.deleteAllChatsResult = Result.failure(RuntimeException("network down"))

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cloud.purge", outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.UNKNOWN, outcome.errorType)
            assertEquals(false, outcome.isTerminal)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `unknown purge type emits EXCEPTIONAL validation outcome and records exactly once`() =
        runTest {
            val result = buildWorker(purgeInput(type = "BOGUS")).doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cloud.purge", outcome.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
            assertEquals("unknown_purge_type", outcome.errorMessage)
            assertEquals(true, outcome.isTerminal)
            assertEquals(1, loggingPort.exceptionalCalls.size)
            assertEquals("CloudPurgeWorker", loggingPort.exceptionalCalls.single().tag)
        }

    @Test
    fun `missing cutoff emits EXCEPTIONAL validation outcome and records exactly once`() =
        runTest {
            val result = buildWorker(purgeInput(cutoffMillis = null)).doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cloud.purge", outcome.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
            assertEquals("missing_cutoff", outcome.errorMessage)
            assertEquals(1, loggingPort.exceptionalCalls.size)
        }

    @Test
    fun `origin UID mismatch emits EXCEPTIONAL auth outcome and records exactly once`() =
        runTest {
            currentUid = "user-2"

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.failure(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("cloud.purge", outcome.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
            assertEquals("origin_uid_mismatch", outcome.errorMessage)
            assertEquals(1, loggingPort.exceptionalCalls.size)
            assertEquals(0, cloudSyncPort.count("deleteAllChats"))
        }

    private inner class CloudPurgeWorkerFactory : androidx.work.WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker? =
            CloudPurgeWorker(
                appContext,
                workerParameters,
                PurgeCloudDataUseCase(cloudSyncPort),
                loggingPort,
                { currentUid },
                EmitOperationOutcomeUseCase(telemetryEventPort),
                SystemClock(),
            )
    }
}
