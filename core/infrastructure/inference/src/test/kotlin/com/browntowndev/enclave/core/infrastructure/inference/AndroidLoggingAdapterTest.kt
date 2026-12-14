@file:Suppress("ForbiddenMockKInTests") // FirebaseCrashlytics is a third-party SDK class; MockK is used only for it.

package com.browntowndev.enclave.core.infrastructure.inference

import android.util.Log
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationAttributes
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProvider
import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.FakeTelemetryCorrelationProvider
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import com.google.firebase.crashlytics.FirebaseCrashlytics
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.shadows.ShadowLog
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class AndroidLoggingAdapterTest {
    private lateinit var adapter: AndroidLoggingAdapter
    private lateinit var crashlytics: FirebaseCrashlytics
    private lateinit var errorTrackingGate: FakeAutomaticErrorTrackingGate
    private val correlationProvider =
        FakeTelemetryCorrelationProvider(
            TelemetryCorrelationContext(
                sessionId = "session-123",
                installIdHash = "install-hash-abc",
                appVersion = "9.9.9",
            ),
        )

    @BeforeEach
    fun setup() {
        mockkStatic(FirebaseCrashlytics::class)
        crashlytics = mockk(relaxed = true)
        every { FirebaseCrashlytics.getInstance() } returns crashlytics
        errorTrackingGate = FakeAutomaticErrorTrackingGate(enabled = true)
        adapter =
            AndroidLoggingAdapter(
                errorTrackingGate = errorTrackingGate,
                correlationProvider = correlationProvider,
                isDebug = true,
            )
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `debug and info are suppressed in release mode and enabled in debug mode`() {
        val releaseAdapter =
            AndroidLoggingAdapter(
                errorTrackingGate = errorTrackingGate,
                correlationProvider = correlationProvider,
                isDebug = false,
            )

        releaseAdapter.debug("GateTag", "secret prompt")
        releaseAdapter.info("GateTag", "secret info")
        assertTrue(ShadowLog.getLogsForTag("GateTag").isEmpty())

        adapter.debug("GateTag", "debug msg")
        adapter.info("GateTag", "info msg")
        assertEquals(2, ShadowLog.getLogsForTag("GateTag").size)
    }

    @Test
    fun `warning scrubs secrets and PII before logging`() {
        adapter.warning("WarnTag", "Failed Authorization: Bearer secretToken123456 for user@example.com")

        val logs = ShadowLog.getLogsForTag("WarnTag")
        assertEquals(1, logs.size)
        assertFalse(logs.single().msg.contains("secretToken123456"))
        assertFalse(logs.single().msg.contains("user@example.com"))
        assertTrue(logs.single().msg.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertTrue(logs.single().msg.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
    }

    @Test
    fun `recordExceptionalFailure calls Crashlytics with sanitized throwable when tracking enabled`() {
        val tag = "TestTag"
        val message = "Failed with Bearer secretTokenValue123"
        val throwable = RuntimeException("Upstream failed x-api-key=sk-ant-secretKey12345678")

        adapter.recordExceptionalFailure(tag, message, throwable)

        verify {
            crashlytics.log(
                match {
                    it.contains(tag) &&
                        it.contains(TelemetryPiiScrubber.REDACTED_SECRET) &&
                        !it.contains("secretTokenValue123")
                },
            )
            crashlytics.recordException(
                match {
                    val msg = it.message.orEmpty()
                    msg.contains("RuntimeException") &&
                        msg.contains(TelemetryPiiScrubber.REDACTED_SECRET) &&
                        !msg.contains("sk-ant-secretKey12345678")
                },
            )
        }
    }

    @Test
    fun `recordExceptionalFailure mirrors correlation context as Crashlytics custom keys`() {
        adapter.recordExceptionalFailure("TestTag", "boom", RuntimeException("Test exception"))

        verify {
            crashlytics.setCustomKey(TelemetryCorrelationAttributes.SESSION_ID, "session-123")
            crashlytics.setCustomKey(TelemetryCorrelationAttributes.INSTALL_ID_HASH, "install-hash-abc")
            crashlytics.setCustomKey(TelemetryCorrelationAttributes.APP_VERSION, "9.9.9")
        }
    }

    @Test
    fun `correlation failure still records the crash without custom keys`() {
        val throwingProvider =
            object : TelemetryCorrelationProvider {
                override fun correlationContext(): TelemetryCorrelationContext =
                    throw RuntimeException("hash unavailable")
            }
        val failingAdapter =
            AndroidLoggingAdapter(
                errorTrackingGate = errorTrackingGate,
                correlationProvider = throwingProvider,
                isDebug = true,
            )

        failingAdapter.recordExceptionalFailure("TestTag", "boom", RuntimeException("Test exception"))

        verify(exactly = 0) { crashlytics.setCustomKey(any<String>(), any<String>()) }
        verify {
            crashlytics.log(any())
            crashlytics.recordException(any())
        }
    }

    @Test
    fun `recordExceptionalFailure skips Crashlytics when tracking disabled`() {
        errorTrackingGate.enabled = false
        adapter.recordExceptionalFailure("TestTag", "Test message", RuntimeException("Test exception"))
        verify(exactly = 0) { crashlytics.log(any()) }
        verify(exactly = 0) { crashlytics.recordException(any()) }
    }

    @Test
    fun `recordExceptionalFailure scrubs email from Crashlytics breadcrumb`() {
        val tag = "TestTag"
        val message = "Failed for user@example.com"
        val throwable = RuntimeException("Test exception")

        adapter.recordExceptionalFailure(tag, message, throwable)

        verify {
            crashlytics.log(
                match {
                    it.contains(TelemetryPiiScrubber.REDACTED_EMAIL) &&
                        !it.contains("user@example.com")
                },
            )
        }
    }

    @Test
    fun `recordExceptionalFailure handles Crashlytics failure gracefully`() {
        every { FirebaseCrashlytics.getInstance() } throws RuntimeException("Firebase not initialized")

        val tag = "TestTag"
        val message = "Test message"
        val throwable = RuntimeException("Test exception with Bearer secretBearerToken999")

        adapter.recordExceptionalFailure(tag, message, throwable)

        val logs = ShadowLog.getLogsForTag("AndroidLoggingAdapter")
        assertEquals(1, logs.size)
        assertEquals(Log.ERROR, logs.single().type)
        assertEquals("Crashlytics not available. Error: $message", logs.single().msg)
        val loggedThrowableMsg = logs.single().throwable?.message.orEmpty()
        assertFalse(loggedThrowableMsg.contains("secretBearerToken999"))
        assertTrue(loggedThrowableMsg.contains(TelemetryPiiScrubber.REDACTED_SECRET))
    }

    // ENC-271: plain error() must never reach the crash sink.
    @Test
    fun `error logs locally and never touches Crashlytics`() {
        adapter.error("TestTag", "handled failure", RuntimeException("expected"))

        verify(exactly = 0) { crashlytics.log(any()) }
        verify(exactly = 0) { crashlytics.recordException(any()) }
        val logs = ShadowLog.getLogsForTag("TestTag")
        assertEquals(1, logs.size)
        assertEquals(Log.ERROR, logs.single().type)
    }
}
