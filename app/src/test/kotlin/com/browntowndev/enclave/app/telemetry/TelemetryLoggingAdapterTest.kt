@file:Suppress("ForbiddenMockKInTests") // FirebaseCrashlytics is a third-party SDK class; MockK is used only for it.

package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.core.crashboundary.BoundarySite
import com.browntowndev.enclave.core.infrastructure.inference.AndroidLoggingAdapter
import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.FakeCrashBoundary
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryCorrelationProvider
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import com.google.firebase.crashlytics.FirebaseCrashlytics
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-672/ENC-281/ENC-1286: Crashlytics is the single home for exceptional
 * failure records, owned by [CrashBoundaryImpl] in `:app`.
 * `TelemetryLoggingAdapter` never emits telemetry events itself; the
 * [FakeTelemetryEventPort] instances below are tripwires kept empty,
 * and the cross-adapter tests wire the real chain
 * (adapter -> CrashBoundaryImpl -> Crashlytics) as the delegate.
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
class TelemetryLoggingAdapterTest {
    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `error with throwable is local-only and emits no telemetry event (ENC-271)`() {
        val delegate = FakeLoggingPort()
        val telemetryPort = FakeTelemetryEventPort()
        val adapter = TelemetryLoggingAdapter(localLoggingPort = delegate, crashBoundary = FakeCrashBoundary())
        val error = IllegalStateException("boom")
        adapter.error("TestTag", "failed", error)

        telemetryPort.assertNoEvents()
        assertEquals(listOf(FakeLoggingPort.ErrorCall("TestTag", "failed", error)), delegate.errorCalls)
        assertTrue(delegate.exceptionalCalls.isEmpty())
    }

    @Test
    fun `error with throwable emits no telemetry event when tracking disabled`() {
        val delegate = FakeLoggingPort()
        val telemetryPort = FakeTelemetryEventPort()
        val adapter = TelemetryLoggingAdapter(localLoggingPort = delegate, crashBoundary = FakeCrashBoundary())
        val error = IllegalStateException("secret exception message")
        adapter.error("TestTag", "secret log message", error)

        telemetryPort.assertNoEvents()
        assertTrue(delegate.exceptionalCalls.isEmpty())
    }

    @Test
    fun `recordExceptionalFailure delegates to CrashBoundary and emits no telemetry event when tracking enabled`() {
        val delegate = FakeLoggingPort()
        val telemetryPort = FakeTelemetryEventPort()
        val crashBoundary = FakeCrashBoundary()
        val adapter = TelemetryLoggingAdapter(localLoggingPort = delegate, crashBoundary = crashBoundary)
        val error = IllegalStateException("boom")
        adapter.recordExceptionalFailure("BoundaryTag", "unhandled", error)

        // Composite order (ENC-281/ENC-1286): local log first, then delegate
        // to CrashBoundary, which owns gate/scrub for egress.
        assertEquals(
            listOf(FakeLoggingPort.ErrorCall("BoundaryTag", "unhandled", error)),
            delegate.errorCalls,
        )
        assertTrue(delegate.exceptionalCalls.isEmpty())
        val recorded = crashBoundary.recordedFailures.single()
        assertEquals(BoundarySite.APP_SHELL, recorded.site)
        assertEquals(OperationName("BoundaryTag"), recorded.operation)
        assertEquals(OperationErrorType.UNKNOWN, recorded.reason)
        assertEquals(error, recorded.throwable)
        assertEquals(null, recorded.correlationId)
        telemetryPort.assertNoEvents()
    }

    @Test
    fun `recordExceptionalFailure forwards correlationId to CrashBoundary`() {
        val delegate = FakeLoggingPort()
        val crashBoundary = FakeCrashBoundary()
        val adapter = TelemetryLoggingAdapter(localLoggingPort = delegate, crashBoundary = crashBoundary)
        val error = IllegalStateException("boom")
        adapter.recordExceptionalFailure("BoundaryTag", "unhandled", error, correlationId = "6DUC-X6FG")

        val recorded = crashBoundary.recordedFailures.single()
        assertEquals(CorrelationId("6DUC-X6FG"), recorded.correlationId)
    }

    @Test
    fun `recordExceptionalFailure drops blank correlationId before calling CrashBoundary`() {
        val delegate = FakeLoggingPort()
        val crashBoundary = FakeCrashBoundary()
        val adapter = TelemetryLoggingAdapter(localLoggingPort = delegate, crashBoundary = crashBoundary)
        adapter.recordExceptionalFailure("BoundaryTag", "unhandled", IllegalStateException("boom"), correlationId = "   ")

        assertEquals(null, crashBoundary.recordedFailures.single().correlationId)
    }

    @Test
    fun `cross-adapter gate off neither Crashlytics nor telemetry events receive the failure`() {
        val gate = FakeAutomaticErrorTrackingGate(enabled = false)
        val telemetryPort = FakeTelemetryEventPort()
        val crashlyticsSink = CrashlyticsSink()
        val adapter =
            TelemetryLoggingAdapter(
                localLoggingPort = AndroidLoggingAdapter(),
                crashBoundary = crossAdapterBoundary(gate),
            )

        adapter.recordExceptionalFailure(
            "BoundaryTag",
            "Failed for user@example.com",
            RuntimeException("Upstream failed x-api-key=secretTokenValue123"),
        )

        assertTrue(crashlyticsSink.breadcrumbs.isEmpty())
        assertTrue(crashlyticsSink.throwables.isEmpty())
        telemetryPort.assertNoEvents()
    }

    @Test
    fun `cross-adapter gate on Crashlytics only receives the bounded breadcrumb and sanitized throwable`() {
        val gate = FakeAutomaticErrorTrackingGate(enabled = true)
        val telemetryPort = FakeTelemetryEventPort()
        val crashlyticsSink = CrashlyticsSink()
        val adapter =
            TelemetryLoggingAdapter(
                localLoggingPort = AndroidLoggingAdapter(),
                crashBoundary = crossAdapterBoundary(gate),
            )

        adapter.recordExceptionalFailure(
            "BoundaryTag",
            "Failed for user@example.com with Bearer secretBearerToken999",
            RuntimeException("Upstream failed x-api-key=secretTokenValue123"),
        )

        val breadcrumb = crashlyticsSink.breadcrumbs.single()
        assertEquals("app_shell:BoundaryTag:unknown", breadcrumb)
        assertFalse(breadcrumb.contains("user@example.com"))
        assertFalse(breadcrumb.contains("secretBearerToken999"))
        val recordedMessage = crashlyticsSink.throwables.single().message.orEmpty()
        assertTrue(recordedMessage.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertFalse(recordedMessage.contains("secretTokenValue123"))
        telemetryPort.assertNoEvents()
    }

    private fun crossAdapterBoundary(gate: FakeAutomaticErrorTrackingGate): CrashBoundaryImpl =
        CrashBoundaryImpl(
            errorTrackingGate = gate,
            correlationProvider = FakeTelemetryCorrelationProvider(),
            localLoggingPort = FakeLoggingPort(),
        )

    /** Recording stand-in for the Crashlytics SDK boundary (ENC-672 cross-adapter tests). */
    private class CrashlyticsSink {
        val breadcrumbs = mutableListOf<String>()
        val throwables = mutableListOf<Throwable>()

        init {
            mockkStatic(FirebaseCrashlytics::class)
            val crashlytics = mockk<FirebaseCrashlytics>(relaxed = true)
            every { FirebaseCrashlytics.getInstance() } returns crashlytics
            every { crashlytics.log(any()) } answers { breadcrumbs += firstArg<String>() }
            every { crashlytics.recordException(any()) } answers { throwables += firstArg<Throwable>() }
        }
    }
}
