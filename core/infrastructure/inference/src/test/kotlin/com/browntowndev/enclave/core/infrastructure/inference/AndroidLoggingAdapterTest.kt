package com.browntowndev.enclave.core.infrastructure.inference

import android.util.Log
import com.browntowndev.enclave.core.testing.FakeExceptionalFailurePort
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.shadows.ShadowLog
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
class AndroidLoggingAdapterTest {
    private lateinit var adapter: AndroidLoggingAdapter
    private lateinit var exceptionalFailurePort: FakeExceptionalFailurePort

    @BeforeEach
    fun setup() {
        exceptionalFailurePort = FakeExceptionalFailurePort()
        adapter =
            AndroidLoggingAdapter(
                exceptionalFailurePort = exceptionalFailurePort,
                isDebug = true,
            )
    }

    @Test
    fun `debug and info are suppressed in release mode and enabled in debug mode`() {
        val releaseAdapter =
            AndroidLoggingAdapter(
                exceptionalFailurePort = exceptionalFailurePort,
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
        adapter.warning("WarnTag", "Failed Authorization: Bearer [REDACTED] for user@example.com")

        val logs = ShadowLog.getLogsForTag("WarnTag")
        assertEquals(1, logs.size)
        assertFalse(logs.single().msg.contains("secretToken123456"))
        assertFalse(logs.single().msg.contains("user@example.com"))
        assertTrue(logs.single().msg.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertTrue(logs.single().msg.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
    }

    // ENC-281: this adapter owns local Logcat only; egress (gate, scrub,
    // Crashlytics recording) is the router's job behind the port. The
    // adapter delegates the raw failure exactly once and logs locally
    // scrubbed.
    @Test
    fun `recordExceptionalFailure logs locally scrubbed and delegates to the exceptional port`() {
        val throwable = RuntimeException("Upstream failed x-api-key=secretTokenValue123")

        adapter.recordExceptionalFailure("TestTag", "Failed for user@example.com", throwable)

        val recorded = exceptionalFailurePort.recordedFailures.single()
        assertEquals("TestTag", recorded.tag)
        assertEquals("Failed for user@example.com", recorded.message)
        assertEquals(throwable, recorded.throwable)

        val logs = ShadowLog.getLogsForTag("TestTag")
        assertEquals(1, logs.size)
        assertEquals(Log.ERROR, logs.single().type)
        assertFalse(logs.single().msg.contains("user@example.com"))
        assertTrue(logs.single().msg.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
        val loggedThrowableMsg = logs.single().throwable?.message.orEmpty()
        assertFalse(loggedThrowableMsg.contains("secretTokenValue123"))
        assertTrue(loggedThrowableMsg.contains(TelemetryPiiScrubber.REDACTED_SECRET))
    }

    // ENC-271: plain error() must never reach the exceptional path.
    @Test
    fun `error logs locally and never delegates exceptionally`() {
        adapter.error("TestTag", "handled failure", RuntimeException("expected"))

        assertTrue(exceptionalFailurePort.recordedFailures.isEmpty())
        val logs = ShadowLog.getLogsForTag("TestTag")
        assertEquals(1, logs.size)
        assertEquals(Log.ERROR, logs.single().type)
    }
}
