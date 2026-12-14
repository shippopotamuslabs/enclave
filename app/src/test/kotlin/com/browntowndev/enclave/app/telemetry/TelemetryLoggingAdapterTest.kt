@file:Suppress("ForbiddenMockKInTests") // FirebaseCrashlytics is a third-party SDK class; MockK is used only for it.

package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.core.infrastructure.inference.AndroidLoggingAdapter
import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.FakeTelemetryCorrelationProvider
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
 * ENC-672: Crashlytics is the single home for exceptional failure records.
 * `TelemetryLoggingAdapter` no longer references a telemetry port or
 * exception-emission use case by construction; the [FakeTelemetryEventPort]
 * instances below are tripwires kept empty, and the cross-adapter tests wire
 * the real [AndroidLoggingAdapter] (Crashlytics leg) as the delegate.
 */
@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
class TelemetryLoggingAdapterTest {
    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `error with throwable is local-only and emits no ExceptionRecord (ENC-271)`() {
        val delegate = FakeLoggingPort()
        val telemetryPort = FakeTelemetryEventPort()
        val adapter = TelemetryLoggingAdapter(delegate = delegate)
        val error = IllegalStateException("boom")
        adapter.error("TestTag", "failed", error)

        assertTrue(telemetryPort.emittedExceptions.isEmpty())
        assertEquals(listOf(FakeLoggingPort.ErrorCall("TestTag", "failed", error)), delegate.errorCalls)
        assertTrue(delegate.exceptionalCalls.isEmpty())
    }

    @Test
    fun `error with throwable emits no ExceptionRecord when tracking disabled`() {
        val delegate = FakeLoggingPort()
        val telemetryPort = FakeTelemetryEventPort()
        val adapter = TelemetryLoggingAdapter(delegate = delegate)
        val error = IllegalStateException("secret exception message")
        adapter.error("TestTag", "secret log message", error)

        assertTrue(telemetryPort.emittedExceptions.isEmpty())
        assertTrue(delegate.exceptionalCalls.isEmpty())
    }

    @Test
    fun `recordExceptionalFailure delegates exceptionally and emits no ExceptionRecord when tracking enabled`() {
        val delegate = FakeLoggingPort()
        val telemetryPort = FakeTelemetryEventPort()
        val adapter = TelemetryLoggingAdapter(delegate = delegate)
        val error = IllegalStateException("boom")
        adapter.recordExceptionalFailure("BoundaryTag", "unhandled", error)

        assertEquals(
            listOf(FakeLoggingPort.ErrorCall("BoundaryTag", "unhandled", error)),
            delegate.exceptionalCalls,
        )
        assertTrue(telemetryPort.emittedExceptions.isEmpty())
    }

    @Test
    fun `cross-adapter gate off neither Crashlytics nor ExceptionRecord receives the failure`() {
        val gate = FakeAutomaticErrorTrackingGate(enabled = false)
        val telemetryPort = FakeTelemetryEventPort()
        val crashlyticsSink = CrashlyticsSink()
        val adapter =
            TelemetryLoggingAdapter(
                delegate = AndroidLoggingAdapter(gate, FakeTelemetryCorrelationProvider()),
            )

        adapter.recordExceptionalFailure(
            "BoundaryTag",
            "Failed for user@example.com",
            RuntimeException("Upstream failed x-api-key=secretTokenValue123"),
        )

        assertTrue(crashlyticsSink.breadcrumbs.isEmpty())
        assertTrue(crashlyticsSink.throwables.isEmpty())
        assertTrue(telemetryPort.emittedExceptions.isEmpty())
    }

    @Test
    fun `cross-adapter gate on Crashlytics only receives the scrubbed failure and no ExceptionRecord is emitted`() {
        val gate = FakeAutomaticErrorTrackingGate(enabled = true)
        val telemetryPort = FakeTelemetryEventPort()
        val crashlyticsSink = CrashlyticsSink()
        val adapter =
            TelemetryLoggingAdapter(
                delegate = AndroidLoggingAdapter(gate, FakeTelemetryCorrelationProvider()),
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
        assertTrue(telemetryPort.emittedExceptions.isEmpty())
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
