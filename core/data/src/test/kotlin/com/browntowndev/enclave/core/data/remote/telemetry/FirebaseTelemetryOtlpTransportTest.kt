@file:Suppress("ForbiddenMockKInTests") // FirebaseFunctions/HttpsCallableReference are Firebase SDK types with no JVM fake.

package com.browntowndev.enclave.core.data.remote.telemetry

import com.browntowndev.enclave.core.data.sync.TelemetryUploadConfig
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import com.google.android.gms.tasks.Tasks
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.HttpsCallableReference
import com.google.firebase.functions.HttpsCallableResult
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import tech.apter.junit.jupiter.robolectric.RobolectricExtension
import java.io.IOException

@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34])
class FirebaseTelemetryOtlpTransportTest {
    @Test
    fun `send invokes uploadTelemetryBatch callable with payload when configured`() =
        runTest {
            val functions = mockk<FirebaseFunctions>()
            val callable = mockk<HttpsCallableReference>()
            every { functions.getHttpsCallable(FirebaseTelemetryOtlpTransport.CALLABLE_NAME) } returns callable
            val payload = """{"resourceLogs":[{"scopeLogs":[]}]}"""
            every { callable.call(mapOf("payload" to payload)) } returns
                Tasks.forResult(mockk<HttpsCallableResult>(relaxed = true))

            val loggingPort = FakeLoggingPort()
            val transport =
                FirebaseTelemetryOtlpTransport(
                    firebaseFunctions = functions,
                    config = TelemetryUploadConfig(enabled = true),
                    loggingPort = loggingPort,
                )

            val result = transport.send(payload)

            assertTrue(result.isSuccess)
            verify(exactly = 1) { callable.call(mapOf("payload" to payload)) }
            assertTrue(loggingPort.warningCalls.isEmpty())
        }

    @Test
    fun `send fails fast when telemetry upload is not configured`() =
        runTest {
            val functions = mockk<FirebaseFunctions>(relaxed = true)
            val loggingPort = FakeLoggingPort()
            val transport =
                FirebaseTelemetryOtlpTransport(
                    firebaseFunctions = functions,
                    config = TelemetryUploadConfig(enabled = false),
                    loggingPort = loggingPort,
                )

            val result = transport.send("""{"resourceLogs":[]}""")

            assertTrue(result.isFailure)
            assertInstanceOf(IllegalStateException::class.java, result.exceptionOrNull())
            verify(exactly = 0) { functions.getHttpsCallable(any()) }
        }

    @Test
    fun `send scrubs PII and tokens on callable failure`() =
        runTest {
            val functions = mockk<FirebaseFunctions>()
            val callable = mockk<HttpsCallableReference>()
            every { functions.getHttpsCallable(FirebaseTelemetryOtlpTransport.CALLABLE_NAME) } returns callable
            every { callable.call(any()) } returns
                Tasks.forException(RuntimeException("Failed with Bearer secretTokenInCallable12345"))

            val loggingPort = FakeLoggingPort()
            val transport =
                FirebaseTelemetryOtlpTransport(
                    firebaseFunctions = functions,
                    config = TelemetryUploadConfig(enabled = true),
                    loggingPort = loggingPort,
                )

            val result = transport.send("""{"resourceLogs":[]}""")

            assertTrue(result.isFailure)
            assertInstanceOf(IOException::class.java, result.exceptionOrNull())
            assertEquals(1, loggingPort.warningCalls.size)
            val warning = loggingPort.warningCalls.single().second
            assertFalse(warning.contains("secretTokenInCallable12345"))
            assertTrue(warning.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        }
}
