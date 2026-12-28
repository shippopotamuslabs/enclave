@file:Suppress("ForbiddenMockKInTests") // FirebaseCrashlytics is a third-party SDK class; MockK is used only for it.

package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationAttributes
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationContext
import com.browntowndev.enclave.application.port.telemetry.TelemetryCorrelationProviderPort
import com.browntowndev.enclave.core.crashboundary.BoundarySite
import com.browntowndev.enclave.core.crashboundary.UnexpectedFailure
import com.browntowndev.enclave.core.testing.FakeAutomaticErrorTrackingGate
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.core.testing.FakeTelemetryCorrelationProvider
import com.browntowndev.enclave.domain.model.telemetry.CorrelationId
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationName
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
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Config(application = android.app.Application::class)
class CrashBoundaryImplTest {
    private lateinit var crashlytics: FirebaseCrashlytics
    private lateinit var gate: FakeAutomaticErrorTrackingGate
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
        every { crashlytics.setCrashlyticsCollectionEnabled(any()) } answers {
            callOrder += "setEnabled:${firstArg<Boolean>()}"
        }
        every { crashlytics.deleteUnsentReports() } answers {
            callOrder += "deleteUnsentReports"
        }
        gate = FakeAutomaticErrorTrackingGate(enabled = true)
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    private fun boundary(
        provider: TelemetryCorrelationProviderPort = correlationProvider,
    ): CrashBoundaryImpl =
        CrashBoundaryImpl(
            errorTrackingGate = gate,
            correlationProvider = provider,
        )

    private fun unexpectedFailure(
        site: BoundarySite = BoundarySite.WORKER,
        operation: String = "model.download",
        reason: OperationErrorType = OperationErrorType.UNKNOWN,
        throwable: Throwable = RuntimeException("boom"),
        correlationId: CorrelationId? = null,
    ) = UnexpectedFailure(
        site = site,
        operation = OperationName(operation),
        reason = reason,
        throwable = throwable,
        correlationId = correlationId,
    )

    @Test
    fun `consent off skips all Crashlytics calls`() =
        withRecordingDebugLog { sink ->
            gate.enabled = false

            boundary().recordUnexpected(unexpectedFailure())

            verify(exactly = 0) { crashlytics.setCustomKey(any<String>(), any<String>()) }
            verify(exactly = 0) { crashlytics.log(any()) }
            verify(exactly = 0) { crashlytics.recordException(any()) }
            assertTrue(callOrder.isEmpty())
            assertTrue(sink.warningCalls.isEmpty())
            assertTrue(sink.warningWithThrowableCalls.isEmpty())
        }

    @Test
    fun `consent on mirrors correlation keys, clears absent correlationId, logs bounded breadcrumb, and records sanitized throwable`() {
        val original = IllegalStateException("Upstream failed user@example.com x-api-key=secretTokenValue123")
        val recorded = mutableListOf<Throwable>()
        every { crashlytics.recordException(any<Throwable>()) } answers {
            callOrder += "recordException"
            recorded += firstArg<Throwable>()
        }

        boundary().recordUnexpected(unexpectedFailure(throwable = original, correlationId = null))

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
            crashlytics.log("worker:model.download:unknown")
        }
        val sanitized = recorded.single()
        assertEquals(original.stackTrace.toList(), sanitized.stackTrace.toList())
        val message = sanitized.message.orEmpty()
        assertTrue(message.contains(IllegalStateException::class.java.name))
        assertTrue(message.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
        assertTrue(message.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertFalse(message.contains("user@example.com"))
        assertFalse(message.contains("secretTokenValue123"))
    }

    @Test
    fun `mirrors scrubbed non-blank correlationId and scrubs breadcrumb`() {
        boundary().recordUnexpected(
            unexpectedFailure(
                site = BoundarySite.APP_SHELL,
                operation = "op for user@example.com",
                reason = OperationErrorType.UNEXPECTED_FAILURE,
                correlationId = CorrelationId("6DUC-X6FG"),
            ),
        )

        verify {
            crashlytics.setCustomKey(TelemetryCorrelationAttributes.CORRELATION_ID, "6DUC-X6FG")
            crashlytics.log("app_shell:op for ${TelemetryPiiScrubber.REDACTED_EMAIL}:unexpected_failure")
        }
    }

    @Test
    fun `correlation failure degrades to missing keys and still records the crash`() =
        withRecordingDebugLog { sink ->
            val throwingProvider =
                object : TelemetryCorrelationProviderPort {
                    override fun correlationContext(): TelemetryCorrelationContext = throw RuntimeException("digest unavailable")
                }

            boundary(provider = throwingProvider).recordUnexpected(unexpectedFailure())

            verify(exactly = 0) { crashlytics.setCustomKey(TelemetryCorrelationAttributes.SESSION_ID, any<String>()) }
            verify(exactly = 0) { crashlytics.setCustomKey(TelemetryCorrelationAttributes.INSTALL_ID_HASH, any<String>()) }
            verify(exactly = 0) { crashlytics.setCustomKey(TelemetryCorrelationAttributes.APP_VERSION, any<String>()) }
            verify { crashlytics.setCustomKey(TelemetryCorrelationAttributes.CORRELATION_ID, "") }
            verify { crashlytics.log("worker:model.download:unknown") }
            verify { crashlytics.recordException(any<Throwable>()) }
            val warning = sink.warningCalls.single()
            assertEquals("CrashBoundaryImpl", warning.first)
            assertTrue(warning.second.contains("Failed to mirror correlation context"))
            assertTrue(sink.warningWithThrowableCalls.isEmpty())
        }

    @Test
    fun `correlation context failure still mirrors scrubbed correlationId`() =
        withRecordingDebugLog { sink ->
            val throwingProvider =
                object : TelemetryCorrelationProviderPort {
                    override fun correlationContext(): TelemetryCorrelationContext = throw RuntimeException("digest failed for user@example.com")
                }

            boundary(provider = throwingProvider).recordUnexpected(
                unexpectedFailure(correlationId = CorrelationId("AB12-CD34")),
            )

            verify { crashlytics.setCustomKey(TelemetryCorrelationAttributes.CORRELATION_ID, "AB12-CD34") }
            verify { crashlytics.log("worker:model.download:unknown") }
            verify { crashlytics.recordException(any<Throwable>()) }
            val warning = sink.warningCalls.single()
            assertTrue(warning.second.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
            assertFalse(warning.second.contains("user@example.com"))
        }

    @Test
    fun `SDK failure degrades to scrubbed local warning and never throws`() =
        withRecordingDebugLog { sink ->
            every { FirebaseCrashlytics.getInstance() } throws RuntimeException("Firebase not initialized")

            boundary().recordUnexpected(
                unexpectedFailure(
                    operation = "sync user@example.com",
                ),
            )

            val warning = sink.warningWithThrowableCalls.single()
            assertEquals("CrashBoundaryImpl", warning.tag)
            assertTrue(warning.message.contains("Crashlytics not available"))
            assertTrue(warning.message.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
            assertFalse(warning.message.contains("user@example.com"))
        }

    @Test
    fun `setCrashCollectionEnabled true enables collection without deleting unsent reports`() {
        boundary().setCrashCollectionEnabled(true)

        assertEquals(listOf("setEnabled:true"), callOrder)
        verify(exactly = 0) { crashlytics.deleteUnsentReports() }
    }

    @Test
    fun `setCrashCollectionEnabled false disables collection before deleting unsent reports`() {
        boundary().setCrashCollectionEnabled(false)

        assertEquals(listOf("setEnabled:false", "deleteUnsentReports"), callOrder)
    }

    @Test
    fun `setCrashCollectionEnabled false still deletes unsent reports when disabling throws`() =
        withRecordingDebugLog { sink ->
            every { crashlytics.setCrashlyticsCollectionEnabled(false) } throws RuntimeException("toggle failed for user@example.com")

            boundary().setCrashCollectionEnabled(false)

            verify { crashlytics.deleteUnsentReports() }
            val warning = sink.warningCalls.single()
            assertEquals("CrashBoundaryImpl", warning.first)
            assertTrue(warning.second.contains("Failed to set Crashlytics collection enabled=false"))
            assertTrue(warning.second.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
            assertFalse(warning.second.contains("user@example.com"))
        }

    @Test
    fun `setCrashCollectionEnabled false logs distinct scrubbed warning when deleting unsent reports throws`() =
        withRecordingDebugLog { sink ->
            every { crashlytics.deleteUnsentReports() } throws RuntimeException("delete failed for user@example.com")

            boundary().setCrashCollectionEnabled(false)

            assertEquals(listOf("setEnabled:false"), callOrder)
            val warning = sink.warningCalls.single()
            assertEquals("CrashBoundaryImpl", warning.first)
            assertTrue(warning.second.contains("Failed to delete unsent Crashlytics reports"))
            assertTrue(warning.second.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
            assertFalse(warning.second.contains("user@example.com"))
        }
}
