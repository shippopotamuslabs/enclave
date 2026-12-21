@file:Suppress("ForbiddenMockKInTests") // FirebaseCrashlytics is a third-party SDK class; MockK is used only for it.

package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryRouter
import com.browntowndev.enclave.core.infrastructure.inference.AndroidLoggingAdapter
import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.FakeTelemetryCorrelationProvider
import com.browntowndev.enclave.core.testing.FakeExceptionalFailurePort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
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
 * ENC-672/ENC-281: Crashlytics is the single home for exceptional
 * failure records, owned by the router in `:core:infrastructure:data`.
 * `TelemetryLoggingAdapter` never emits telemetry events itself; the
 * [FakeTelemetryEventPort] instances below are tripwires kept empty,
 * and the cross-adapter tests wire the real chain
 * (adapter -> router -> Crashlytics) as the delegate.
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
        val adapter = TelemetryLoggingAdapter(localLoggingPort = delegate, exceptionalFailurePort = FakeExceptionalFailurePort())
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
        val adapter = TelemetryLoggingAdapter(localLoggingPort = delegate, exceptionalFailurePort = FakeExceptionalFailurePort())
        val error = IllegalStateException("secret exception message")
        adapter.error("TestTag", "secret log message", error)

        telemetryPort.assertNoEvents()
        assertTrue(delegate.exceptionalCalls.isEmpty())
    }

    @Test
    fun `recordExceptionalFailure delegates exceptionally and emits no telemetry event when tracking enabled`() {
        val delegate = FakeLoggingPort()
        val telemetryPort = FakeTelemetryEventPort()
        val exceptionalFailurePort = FakeExceptionalFailurePort()
        val adapter = TelemetryLoggingAdapter(localLoggingPort = delegate, exceptionalFailurePort = exceptionalFailurePort)
        val error = IllegalStateException("boom")
        adapter.recordExceptionalFailure("BoundaryTag", "unhandled", error)

        // Composite order (ENC-281): local log first, then raw forwarding
        // to the router port, which owns gate/scrub for egress.
        assertEquals(
            listOf(FakeLoggingPort.ErrorCall("BoundaryTag", "unhandled", error)),
            delegate.errorCalls,
        )
        assertTrue(delegate.exceptionalCalls.isEmpty())
        val recorded = exceptionalFailurePort.recordedFailures.single()
        assertEquals("BoundaryTag", recorded.tag)
        assertEquals("unhandled", recorded.message)
        assertEquals(error, recorded.throwable)
        telemetryPort.assertNoEvents()
    }

    @Test
    fun `recordExceptionalFailure forwards correlationId to ExceptionalFailurePort`() {
        val delegate = FakeLoggingPort()
        val exceptionalFailurePort = FakeExceptionalFailurePort()
        val adapter = TelemetryLoggingAdapter(localLoggingPort = delegate, exceptionalFailurePort = exceptionalFailurePort)
        val error = IllegalStateException("boom")
        adapter.recordExceptionalFailure("BoundaryTag", "unhandled", error, correlationId = "6DUC-X6FG")

        val recorded = exceptionalFailurePort.recordedFailures.single()
        assertEquals("6DUC-X6FG", recorded.correlationId)
    }

    @Test
    fun `cross-adapter gate off neither Crashlytics nor telemetry events receive the failure`() {
        val gate = FakeAutomaticErrorTrackingGate(enabled = false)
        val telemetryPort = FakeTelemetryEventPort()
        val crashlyticsSink = CrashlyticsSink()
        val adapter =
            TelemetryLoggingAdapter(
                localLoggingPort = AndroidLoggingAdapter(),
                exceptionalFailurePort = crossAdapterRouter(gate),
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
    fun `cross-adapter gate on Crashlytics only receives the scrubbed failure and no telemetry event is emitted`() {
        val gate = FakeAutomaticErrorTrackingGate(enabled = true)
        val telemetryPort = FakeTelemetryEventPort()
        val crashlyticsSink = CrashlyticsSink()
        val adapter =
            TelemetryLoggingAdapter(
                localLoggingPort = AndroidLoggingAdapter(),
                exceptionalFailurePort = crossAdapterRouter(gate),
            )

        adapter.recordExceptionalFailure(
            "BoundaryTag",
            "Failed for user@example.com with Bearer secretBearerToken999",
            RuntimeException("Upstream failed x-api-key=secretTokenValue123"),
        )

        val breadcrumb = crashlyticsSink.breadcrumbs.single()
        assertTrue(breadcrumb.contains("BoundaryTag"))
        assertTrue(breadcrumb.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
        assertTrue(breadcrumb.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertFalse(breadcrumb.contains("user@example.com"))
        assertFalse(breadcrumb.contains("secretBearerToken999"))
        val recordedMessage = crashlyticsSink.throwables.single().message.orEmpty()
        assertTrue(recordedMessage.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertFalse(recordedMessage.contains("secretTokenValue123"))
        telemetryPort.assertNoEvents()
    }

    private fun crossAdapterRouter(gate: FakeAutomaticErrorTrackingGate): TelemetryRouter {
        val loggingPort = FakeLoggingPort()
        return TelemetryRouter(
            errorTrackingGate = gate,
            correlationProvider = FakeTelemetryCorrelationProvider(),
            localLoggingPort = loggingPort,
        )
    }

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
