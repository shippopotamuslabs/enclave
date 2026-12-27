package com.browntowndev.enclave.core.infrastructure.data.profile.analysis

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.browntowndev.enclave.application.port.profile.ProfileAnalysisRunnerPort
import com.browntowndev.enclave.application.usecase.profile.RunProfileAnalysisUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.error.InferenceIOException
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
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
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Operation-outcome emission tests for [ProfileAnalysisWorker] (ENC-842;
 * the worker had no test harness before this ticket).
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ProfileAnalysisWorkerTest {
    private class FakeProfileAnalysisRunner : ProfileAnalysisRunnerPort {
        var failure: Throwable? = null
        var runCalls = 0
            private set

        override suspend fun runAnalysis(
            corpusRunId: String,
            configId: ApiModelConfigurationId,
            onProgress: suspend (current: Int, total: Int) -> Unit,
        ) {
            runCalls++
            failure?.let { throw it }
        }
    }

    private lateinit var context: Context
    private val runner = FakeProfileAnalysisRunner()
    private val loggingPort = FakeLoggingPort()
    private val telemetryEventPort = FakeTelemetryEventPort()

    @BeforeEach
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        androidx.work.testing.WorkManagerTestInitHelper
            .initializeTestWorkManager(context)
    }

    private fun validInput() =
        workDataOf(
            ProfileAnalysisWorker.KEY_CORPUS_RUN_ID to "run-1",
            ProfileAnalysisWorker.KEY_CONFIG_ID to "config-1",
        )

    private fun buildWorker(
        input: androidx.work.Data = validInput(),
        runAttemptCount: Int = 0,
    ): ProfileAnalysisWorker =
        TestListenableWorkerBuilder<ProfileAnalysisWorker>(context)
            .setInputData(input)
            .setRunAttemptCount(runAttemptCount)
            .setWorkerFactory(ProfileAnalysisWorkerFactory())
            .build()

    @Test
    fun `success emits one SUCCESS profile analysis outcome and records no exceptional failure`() =
        runTest {
            val result = buildWorker().doWork()

            assertTrue(result is ListenableWorker.Result.Success)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("profile.analysis", outcome.operationName)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertEquals(null, outcome.failureClass)
            assertEquals(null, outcome.errorType)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
            assertEquals(1, runner.runCalls)
        }

    @Test
    fun `retryable IO failure emits EXPECTED outcome and records no exceptional failure`() =
        runTest {
            runner.failure = InferenceIOException("network", SocketTimeoutException("timed out"))

            val result = buildWorker().doWork()

            assertTrue(result is ListenableWorker.Result.Retry)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("profile.analysis", outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.NETWORK_TIMEOUT, outcome.errorType)
            assertEquals(false, outcome.isTerminal)
            assertTrue(loggingPort.exceptionalCalls.isEmpty())
        }

    @Test
    fun `exhausted IO retries emit EXCEPTIONAL outcome and record exactly once`() =
        runTest {
            runner.failure = IOException("connection reset")

            val result = buildWorker(runAttemptCount = 3).doWork()

            assertTrue(result is ListenableWorker.Result.Failure)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("profile.analysis", outcome.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(true, outcome.isTerminal)
            assertEquals(3, outcome.retryAttempt)
            assertEquals(1, loggingPort.exceptionalCalls.size)
            assertEquals("ProfileAnalysisWorker", loggingPort.exceptionalCalls.single().tag)
        }

    @Test
    fun `unexpected exception emits EXCEPTIONAL outcome and records exactly once`() =
        runTest {
            runner.failure = IllegalStateException("broken state")

            val result = buildWorker().doWork()

            assertTrue(result is ListenableWorker.Result.Failure)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(true, outcome.isTerminal)
            assertEquals(1, loggingPort.exceptionalCalls.size)
        }

    @Test
    fun `missing corpus run id emits EXCEPTIONAL validation outcome and records exactly once`() =
        runTest {
            val input = workDataOf(ProfileAnalysisWorker.KEY_CONFIG_ID to "config-1")

            val result = buildWorker(input = input).doWork()

            assertTrue(result is ListenableWorker.Result.Failure)
            val outcome = telemetryEventPort.emittedOperationOutcomes.single()
            assertEquals("profile.analysis", outcome.operationName)
            assertEquals(FailureClassification.EXCEPTIONAL, outcome.failureClass)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
            assertEquals("missing_corpus_run_id", outcome.errorMessage)
            assertEquals(1, loggingPort.exceptionalCalls.size)
            assertEquals(0, runner.runCalls)
        }

    @Test
    fun `cancellation propagates and emits no outcome or exceptional record`() =
        runTest {
            runner.failure = CancellationException("cancelled")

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

    private inner class ProfileAnalysisWorkerFactory : androidx.work.WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters,
        ): ListenableWorker =
            ProfileAnalysisWorker(
                appContext,
                workerParameters,
                RunProfileAnalysisUseCase(runner),
                loggingPort,
                EmitOperationOutcomeUseCase(telemetryEventPort),
                SystemClock(),
            )
    }
}
