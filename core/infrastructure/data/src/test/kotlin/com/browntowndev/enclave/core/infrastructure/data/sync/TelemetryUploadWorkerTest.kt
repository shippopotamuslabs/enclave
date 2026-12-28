package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadPort
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.application.usecase.telemetry.UploadTelemetryUseCase
import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class TelemetryUploadWorkerTest {
    private lateinit var context: Context
    private val loggingPort = FakeLoggingPort()
    private val telemetryEventPort = FakeTelemetryEventPort()
    private val gate = FakeAutomaticErrorTrackingGate(enabled = true)
    private var uploadResult: Result<Unit> = Result.success(Unit)
    private var uploadThrowable: Throwable? = null

    private val uploadPort =
        object : TelemetryUploadPort {
            override suspend fun uploadPending(): Result<Unit> {
                uploadThrowable?.let { throw it }
                return uploadResult
            }
        }

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        gate.enabled = true
        uploadResult = Result.success(Unit)
        uploadThrowable = null
        telemetryEventPort.emitFailure = null
    }

    private fun buildWorker(): TelemetryUploadWorker {
        val useCase = UploadTelemetryUseCase(uploadPort, FakeEntitlementPort(), gate)
        val factory =
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker =
                    TelemetryUploadWorker(
                        appContext,
                        workerParameters,
                        useCase,
                        loggingPort,
                        EmitOperationOutcomeUseCase(telemetryEventPort),
                        SystemClock(),
                    )
            }
        return TestListenableWorkerBuilder<TelemetryUploadWorker>(context)
            .setWorkerFactory(factory)
            .build()
    }

    @Test
    fun `doWork uploaded emits one success outcome`() =
        runTest {
            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(TelemetryUploadWorker.OPERATION_NAME, outcome.operationName)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertNull(outcome.failureClass)
            assertNull(outcome.errorType)
        }

    @Test
    fun `doWork skipped emits one success outcome`() =
        runTest {
            gate.enabled = false

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertEquals(1, telemetryEventPort.emittedOperationOutcomes.size)
            assertEquals(
                OperationOutcomeKind.SUCCESS,
                telemetryEventPort.emittedOperationOutcomes.single().outcome,
            )
        }

    @Test
    fun `doWork failed emits one expected failure outcome and retries`() =
        runTest {
            uploadResult = Result.failure(RuntimeException("boom"))

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(TelemetryUploadWorker.OPERATION_NAME, outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals("telemetry_upload_failed", outcome.errorMessage)
        }

    @Test
    fun `doWork cancellation propagates and emits nothing`() =
        runTest {
            uploadThrowable = CancellationException("cancelled")

            assertThrows<CancellationException> { buildWorker().doWork() }
            assertTrue(telemetryEventPort.emittedOperationOutcomes.isEmpty())
        }
}
