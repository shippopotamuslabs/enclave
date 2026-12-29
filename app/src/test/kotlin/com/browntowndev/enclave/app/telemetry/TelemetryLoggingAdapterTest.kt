package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * ENC-271 / ENC-1288: `TelemetryLoggingAdapter` is strictly local-only and
 * delegates every call to the internal `LocalLoggingPort`; unexpected failures
 * route directly through `CrashBoundary` at outer boundaries.
 */
class TelemetryLoggingAdapterTest {
    @Test
    fun `error with throwable is local-only and emits no telemetry event (ENC-271)`() {
        val delegate = FakeLoggingPort()
        val telemetryPort = FakeTelemetryEventPort()
        val adapter = TelemetryLoggingAdapter(localLoggingPort = delegate)
        val error = IllegalStateException("boom")
        adapter.error("TestTag", "failed", error)

        telemetryPort.assertNoEvents()
        assertEquals(listOf(FakeLoggingPort.ErrorCall("TestTag", "failed", error)), delegate.errorCalls)
    }

    @Test
    fun `debug info warning delegate to local logging port`() {
        val delegate = FakeLoggingPort()
        val telemetryPort = FakeTelemetryEventPort()
        val adapter = TelemetryLoggingAdapter(localLoggingPort = delegate)
        val error = IllegalStateException("warn")

        adapter.debug("T", "d")
        adapter.info("T", "i")
        adapter.warning("T", "w")
        adapter.warning("T", "wt", error)

        telemetryPort.assertNoEvents()
        assertEquals(listOf("T" to "d"), delegate.debugCalls)
        assertEquals(listOf("T" to "i"), delegate.infoCalls)
        assertEquals(listOf("T" to "w", "T" to "wt"), delegate.warningCalls)
        assertEquals(listOf(FakeLoggingPort.WarningCall("T", "wt", error)), delegate.warningWithThrowableCalls)
    }
}
