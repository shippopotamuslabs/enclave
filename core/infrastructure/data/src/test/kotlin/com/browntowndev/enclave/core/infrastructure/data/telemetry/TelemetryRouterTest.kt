@file:Suppress("ForbiddenMockKInTests") // FirebaseCrashlytics is a third-party SDK class; MockK is used only for it.

package com.browntowndev.enclave.core.infrastructure.data.telemetry

import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationAttributes
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.FakeLoggingPort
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
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-281: the router owns every Crashlytics SDK call for exceptional
 * recording. Behavior moved unchanged from the former
 * `AndroidLoggingAdapter` Crashlytics leg (ENC-672/ENC-840): consent
 * gate first, then correlation custom keys, breadcrumb log and
 * recordException — scrubbed throughout.
 */
@ExtendWith(RobolectricExtension::class)
class TelemetryRouterTest {
    private lateinit var crashlytics: FirebaseCrashlytics
    private lateinit var gate: FakeAutomaticErrorTrackingGate
    private lateinit var loggingPort: FakeLoggingPort
    private val callOrder = mutableListOf<String>()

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
        every { crashlytics.setCustomKey(any<String>(), any<String>()) } answers {
            callOrder += "setCustomKey:${firstArg<String>()}"
        }
        every { crashlytics.log(any<String>()) } answers { callOrder += "log" }
        every { crashlytics.recordException(any<Throwable>()) } answers { callOrder += "recordException" }
        gate = FakeAutomaticErrorTrackingGate(enabled = true)
        loggingPort = FakeLoggingPort()
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    private fun router(): TelemetryRouter =
        TelemetryRouter(
            errorTrackingGate = gate,
            correlationProvider = correlationProvider,
            localLoggingPort = loggingPort,
        )

    @Test
    fun `gate off reaches no Crashlytics API`() {
        gate.enabled = false

        router().recordExceptionalFailure("TestTag", "Test message", RuntimeException("Test exception"))

        verify(exactly = 0) { crashlytics.log(any()) }
        verify(exactly = 0) { crashlytics.recordException(any()) }
        verify(exactly = 0) { crashlytics.setCustomKey(any<String>(), any<String>()) }
        assertTrue(callOrder.isEmpty())
        assertTrue(loggingPort.warningCalls.isEmpty())
    }

    @Test
    fun `gate on sets correlation custom keys, then logs, then records, in order`() {
        router().recordExceptionalFailure("TestTag", "Test message", RuntimeException("Test exception"))

        assertEquals(
            listOf(
                "setCustomKey:${TelemetryCorrelationAttributes.SESSION_ID}",
                "setCustomKey:${TelemetryCorrelationAttributes.INSTALL_ID_HASH}",
                "setCustomKey:${TelemetryCorrelationAttributes.APP_VERSION}",
                "setCustomKey:${TelemetryCorrelationAttributes.CORRELATION_ID}",
                "log",
                "recordException",
            ),
            callOrder,
        )
        verify {
            crashlytics.setCustomKey(TelemetryCorrelationAttributes.SESSION_ID, "session-123")
            crashlytics.setCustomKey(TelemetryCorrelationAttributes.INSTALL_ID_HASH, "install-hash-abc")
            crashlytics.setCustomKey(TelemetryCorrelationAttributes.APP_VERSION, "9.9.9")
            crashlytics.setCustomKey(TelemetryCorrelationAttributes.CORRELATION_ID, "")
            crashlytics.log("TestTag: Test message")
        }
        // Raw message/tag are never used as custom-key names (ENC-271 breadcrumb rule).
        verify(exactly = 0) { crashlytics.setCustomKey("LogTag", any<String>()) }
        verify(exactly = 0) { crashlytics.setCustomKey("Message", any<String>()) }
    }

    @Test
    fun `mirrors non-blank correlation id as Crashlytics custom key for Ref lookup`() {
        router().recordExceptionalFailure(
            tag = "TestTag",
            message = "Test message",
            throwable = RuntimeException("Test exception"),
            correlationId = "6DUC-X6FG",
        )

        assertEquals(
            listOf(
                "setCustomKey:${TelemetryCorrelationAttributes.SESSION_ID}",
                "setCustomKey:${TelemetryCorrelationAttributes.INSTALL_ID_HASH}",
                "setCustomKey:${TelemetryCorrelationAttributes.APP_VERSION}",
                "setCustomKey:${TelemetryCorrelationAttributes.CORRELATION_ID}",
                "log",
                "recordException",
            ),
            callOrder,
        )
        verify {
            crashlytics.setCustomKey(TelemetryCorrelationAttributes.CORRELATION_ID, "6DUC-X6FG")
        }
    }

    @Test
    fun `breadcrumb and recorded throwable are scrubbed before egress`() {
        router().recordExceptionalFailure(
            "TestTag",
            "Failed for user@example.com with Bearer secretBearerToken999 card 4111-1111-1111-1111",
            RuntimeException("Upstream failed x-api-key=secretTokenValue123 at /home/user/secret.txt"),
        )

        verify {
            crashlytics.log(
                match {
                    it.contains("TestTag") &&
                        it.contains(TelemetryPiiScrubber.REDACTED_EMAIL) &&
                        it.contains(TelemetryPiiScrubber.REDACTED_SECRET) &&
                        !it.contains("user@example.com") &&
                        !it.contains("secretBearerToken999") &&
                        !it.contains("4111-1111-1111-1111")
                },
            )
            crashlytics.recordException(
                match {
                    val msg = it.message.orEmpty()
                    msg.contains(TelemetryPiiScrubber.REDACTED_SECRET) &&
                        !msg.contains("secretTokenValue123") &&
                        !msg.contains("/home/user/secret.txt")
                },
            )
        }
    }

    @Test
    fun `SDK failure degrades to a local warning and never throws`() {
        every { FirebaseCrashlytics.getInstance() } throws RuntimeException("Firebase not initialized")

        router().recordExceptionalFailure(
            "TestTag",
            "Test message for user@example.com",
            RuntimeException("Test exception"),
        )

        val warning = loggingPort.warningWithThrowableCalls.single()
        assertEquals("TelemetryRouter", warning.tag)
        assertEquals(
            "Crashlytics not available. Error: Test message for ${TelemetryPiiScrubber.REDACTED_EMAIL}",
            warning.message,
        )
        assertFalse(warning.message.contains("user@example.com"))
    }

    @Test
    fun `correlation failure degrades to missing keys and still records the crash`() {
        val throwingProvider =
            object : TelemetryCorrelationProviderPort {
                override fun correlationContext(): TelemetryCorrelationContext = throw RuntimeException("digest unavailable")
            }
        val router =
            TelemetryRouter(
                errorTrackingGate = gate,
                correlationProvider = throwingProvider,
                localLoggingPort = loggingPort,
            )

        router.recordExceptionalFailure("TestTag", "Test message", RuntimeException("Test exception"))

        verify { crashlytics.log("TestTag: Test message") }
        verify { crashlytics.recordException(any<Throwable>()) }
        verify(exactly = 0) { crashlytics.setCustomKey(any<String>(), any<String>()) }
        assertTrue(loggingPort.warningCalls.isEmpty())
        assertTrue(loggingPort.warningWithThrowableCalls.isEmpty())
    }

    @Test
    fun `recordExceptionalFailure scrubs canaries in message, cause, and suppressed exceptions`() {
        val suppressed = IllegalStateException("suppressed user@example.com Bearer secretSuppressed999")
        val cause = IllegalArgumentException("cause x-api-key=sk-ant-causeSecret123456 at /var/tmp/leak.txt")
        val outer =
            RuntimeException(
                "outer card 4111-1111-1111-1111 at /home/user/secret.txt",
                cause,
            ).apply {
                addSuppressed(suppressed)
            }

        router().recordExceptionalFailure(
            "TestTag",
            "Outer failure for user@example.com",
            outer,
        )

        val canaries =
            listOf(
                "user@example.com",
                "secretSuppressed999",
                "sk-ant-causeSecret123456",
                "/var/tmp/leak.txt",
                "4111-1111-1111-1111",
                "/home/user/secret.txt",
            )
        verify {
            crashlytics.recordException(
                match { sanitized ->
                    val sanitizedCause = sanitized.cause
                    val sanitizedSuppressed = sanitized.suppressed.singleOrNull()
                    val messages =
                        listOf(
                            sanitized.message.orEmpty(),
                            sanitizedCause?.message.orEmpty(),
                            sanitizedSuppressed?.message.orEmpty(),
                        )
                    sanitized.message.orEmpty().startsWith("java.lang.RuntimeException:") &&
                        sanitized.stackTrace.toList() == outer.stackTrace.toList() &&
                        sanitizedCause != null &&
                        sanitizedCause.message.orEmpty().startsWith("java.lang.IllegalArgumentException:") &&
                        sanitizedCause.stackTrace.toList() == cause.stackTrace.toList() &&
                        sanitizedSuppressed != null &&
                        sanitizedSuppressed.message.orEmpty().startsWith("java.lang.IllegalStateException:") &&
                        sanitizedSuppressed.stackTrace.toList() == suppressed.stackTrace.toList() &&
                        messages.none { msg -> canaries.any { canary -> msg.contains(canary) } }
                },
            )
        }
    }

    @Test
    fun `setExceptionalTrackingEnabled true enables Crashlytics collection without deleting unsent reports`() {
        router().setExceptionalTrackingEnabled(true)

        verify(exactly = 1) { crashlytics.setCrashlyticsCollectionEnabled(true) }
        verify(exactly = 0) { crashlytics.deleteUnsentReports() }
    }

    @Test
    fun `setExceptionalTrackingEnabled false disables Crashlytics collection and deletes unsent reports`() {
        router().setExceptionalTrackingEnabled(false)

        verify(exactly = 1) { crashlytics.setCrashlyticsCollectionEnabled(false) }
        verify(exactly = 1) { crashlytics.deleteUnsentReports() }
    }

    @Test
    fun `setExceptionalTrackingEnabled failure is guarded and warns locally`() {
        every { FirebaseCrashlytics.getInstance() } throws RuntimeException("Firebase not initialized")

        router().setExceptionalTrackingEnabled(true)

        assertTrue(
            loggingPort.warningCalls.any {
                it.first == "TelemetryRouter" && it.second.contains("Failed to set Crashlytics collection")
            },
            "warning calls: ${loggingPort.warningCalls}",
        )
    }
}
