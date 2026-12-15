package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

class IsolatedProcessUtilityOnnxBackendTest {
    @Test
    fun `returns generated text and logs any worker warnings on completion`() =
        runTest {
            val loggingPort = FakeLoggingPort()
            val backend =
                IsolatedProcessUtilityOnnxBackend(
                    loggingPort = loggingPort,
                    processClient =
                        UtilityOnnxProcessClient { _, _, _, _ ->
                            UtilityOnnxRemoteResult.Completed(
                                text = "Sourdough Baking Guide",
                                warning = "minor quantization warning",
                            )
                        },
                )

            val result = backend.generate("model.onnx", "tokenizer.json", "{}", "How to bake bread?")

            assertEquals("Sourdough Baking Guide", result)
            assertTrue(loggingPort.warningCalls.any { it.second.contains("minor quantization warning") })
        }

    @Test
    fun `trips session circuit breaker after ProcessDied so subsequent calls do not respawn worker`() =
        runTest {
            val loggingPort = FakeLoggingPort()
            var clientInvocations = 0
            val backend =
                IsolatedProcessUtilityOnnxBackend(
                    loggingPort = loggingPort,
                    processClient =
                        UtilityOnnxProcessClient { _, _, _, _ ->
                            clientInvocations += 1
                            UtilityOnnxRemoteResult.ProcessDied("SIGABRT in libonnxruntime4j_jni.so")
                        },
                )

            val first = backend.generate("model.onnx", "tokenizer.json", "{}", "First prompt")
            val second = backend.generate("model.onnx", "tokenizer.json", "{}", "Second prompt")

            assertNull(first)
            assertNull(second)
            assertEquals(1, clientInvocations, "ProcessDied must disable further worker spawns for the session")
            assertTrue(
                loggingPort.warningCalls.any { it.second.contains("disabling utility ONNX for this session") },
            )
        }

    @Test
    fun `returns null on TransportFailed without permanently disabling future calls`() =
        runTest {
            val loggingPort = FakeLoggingPort()
            var clientInvocations = 0
            val backend =
                IsolatedProcessUtilityOnnxBackend(
                    loggingPort = loggingPort,
                    processClient =
                        UtilityOnnxProcessClient { _, _, _, _ ->
                            clientInvocations += 1
                            if (clientInvocations == 1) {
                                UtilityOnnxRemoteResult.TransportFailed("Timed out")
                            } else {
                                UtilityOnnxRemoteResult.Completed(text = "Recovered Title", warning = null)
                            }
                        },
                )

            val first = backend.generate("model.onnx", "tokenizer.json", "{}", "First prompt")
            val second = backend.generate("model.onnx", "tokenizer.json", "{}", "Second prompt")

            assertNull(first)
            assertEquals("Recovered Title", second)
            assertEquals(2, clientInvocations)
            assertTrue(loggingPort.warningCalls.any { it.second.contains("Timed out") })
        }

    @Test
    fun `propagates CancellationException without tripping circuit breaker`() =
        runTest {
            val loggingPort = FakeLoggingPort()
            var clientInvocations = 0
            val backend =
                IsolatedProcessUtilityOnnxBackend(
                    loggingPort = loggingPort,
                    processClient =
                        UtilityOnnxProcessClient { _, _, _, _ ->
                            clientInvocations += 1
                            if (clientInvocations == 1) {
                                throw CancellationException("caller cancelled")
                            }
                            UtilityOnnxRemoteResult.Completed(text = "After Cancel", warning = null)
                        },
                )

            assertFailsWith<CancellationException> {
                backend.generate("model.onnx", "tokenizer.json", "{}", "Cancelled prompt")
            }

            val second = backend.generate("model.onnx", "tokenizer.json", "{}", "Next prompt")
            assertEquals("After Cancel", second)
        }
}
