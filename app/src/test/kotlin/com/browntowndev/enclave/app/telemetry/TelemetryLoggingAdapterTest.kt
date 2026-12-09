package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.port.telemetry.TelemetryEventPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TelemetryLoggingAdapterTest {
    @Test
    fun `error with throwable is local-only and emits no ExceptionRecord (ENC-271)`() =
        runTest {
            val gate = FakeAutomaticErrorTrackingGate(enabled = true)
            val telemetryPort = FakeTelemetryEventPort()
            val delegate = FakeLoggingPort()
            val adapter =
                TelemetryLoggingAdapter(
                    delegate = delegate,
                    telemetryEventPort = telemetryPort,
                    errorTrackingGate = gate,
                    applicationScope = this,
                )
            val error = IllegalStateException("boom")
            adapter.error("TestTag", "failed", error)
            advanceUntilIdle()

            assertTrue(telemetryPort.emittedExceptions.isEmpty())
            assertEquals(listOf(FakeLoggingPort.ErrorCall("TestTag", "failed", error)), delegate.errorCalls)
            assertTrue(delegate.exceptionalCalls.isEmpty())
        }

    @Test
    fun `error with throwable emits no ExceptionRecord when tracking disabled`() =
        runTest {
            val gate = FakeAutomaticErrorTrackingGate(enabled = false)
            val telemetryPort = FakeTelemetryEventPort()
            val adapter = adapter(this, gate, telemetryPort)
            val error = IllegalStateException("secret exception message")
            adapter.error("TestTag", "secret log message", error)
            advanceUntilIdle()

            assertTrue(telemetryPort.emittedExceptions.isEmpty())
        }

    @Test
    fun `recordExceptionalFailure emits ExceptionRecord classified EXCEPTIONAL and delegates exceptionally`() =
        runTest {
            val gate = FakeAutomaticErrorTrackingGate(enabled = true)
            val telemetryPort = FakeTelemetryEventPort()
            val delegate = FakeLoggingPort()
            val adapter =
                TelemetryLoggingAdapter(
                    delegate = delegate,
                    telemetryEventPort = telemetryPort,
                    errorTrackingGate = gate,
                    applicationScope = this,
                )
            val error = IllegalStateException("boom")
            adapter.recordExceptionalFailure("BoundaryTag", "unhandled", error)
            advanceUntilIdle()

            val record = telemetryPort.emittedExceptions.single()
            assertEquals(FailureClassification.EXCEPTIONAL, record.classification)
            assertEquals(listOf(FakeLoggingPort.ErrorCall("BoundaryTag", "unhandled", error)), delegate.exceptionalCalls)
        }

    @Test
    fun `exception record emit failure warns through delegate instead of vanishing`() =
        runTest {
            val gate = FakeAutomaticErrorTrackingGate(enabled = true)
            val telemetryPort =
                FakeTelemetryEventPort().apply { emitFailure = IllegalStateException("db exploded") }
            val delegate = FakeLoggingPort()
            val adapter =
                TelemetryLoggingAdapter(
                    delegate = delegate,
                    telemetryEventPort = telemetryPort,
                    errorTrackingGate = gate,
                    applicationScope = this,
                )
            adapter.recordExceptionalFailure("BoundaryTag", "unhandled", IllegalStateException("boom"))
            advanceUntilIdle()

            assertEquals(1, delegate.warningCalls.size)
            assertEquals("TelemetryLoggingAdapter", delegate.warningCalls.single().first)
        }

    private fun adapter(
        scope: CoroutineScope,
        gate: FakeAutomaticErrorTrackingGate,
        telemetryPort: TelemetryEventPort,
    ): TelemetryLoggingAdapter =
        TelemetryLoggingAdapter(
            delegate = FakeLoggingPort(),
            telemetryEventPort = telemetryPort,
            errorTrackingGate = gate,
            applicationScope = scope,
        )
}
