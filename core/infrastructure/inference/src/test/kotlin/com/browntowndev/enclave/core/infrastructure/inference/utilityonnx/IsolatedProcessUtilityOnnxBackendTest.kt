package com.browntowndev.enclave.core.infrastructure.inference.utilityonnx

import android.os.Binder
import android.os.IBinder
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import kotlin.test.assertFailsWith

@ExtendWith(RobolectricExtension::class)
class IsolatedProcessUtilityOnnxBackendTest {
    private val sampleRequest =
        UtilityOnnxGenerationRequest(
            graphPath = "model.onnx",
            tokenizerPath = "tokenizer.json",
            configJson = "{}",
            userMessage = "How to bake bread?",
            timeoutMs = 37_500L,
        )

    @Test
    fun `returns generated text and logs any worker warnings on completion`() =
        runTest {
            withRecordingDebugLog { logging ->
                val backend =
                    IsolatedProcessUtilityOnnxBackend(
                        processClient =
                            UtilityOnnxProcessClient { _ ->
                                UtilityOnnxRemoteResult.Completed(
                                    text = "Sourdough Baking Guide",
                                    warning = "minor quantization warning",
                                )
                            },
                    )

                val result = backend.generate(sampleRequest)

                assertEquals("Sourdough Baking Guide", result)
                assertTrue(logging.warningCalls.any { it.second.contains("minor quantization warning") })
            }
        }

    @Test
    fun `trips session circuit breaker after ProcessDied so subsequent calls do not respawn worker`() =
        runTest {
            withRecordingDebugLog { logging ->
                var clientInvocations = 0
                val backend =
                    IsolatedProcessUtilityOnnxBackend(
                        processClient =
                            UtilityOnnxProcessClient { _ ->
                                clientInvocations += 1
                                UtilityOnnxRemoteResult.ProcessDied("SIGABRT in libonnxruntime4j_jni.so")
                            },
                    )

                val first = backend.generate(sampleRequest)
                val second = backend.generate(sampleRequest)

                assertNull(first)
                assertNull(second)
                assertEquals(1, clientInvocations, "ProcessDied must disable further worker spawns for the session")
                assertTrue(
                    logging.warningCalls.any { it.second.contains("disabling utility ONNX for this session") },
                )
            }
        }

    @Test
    fun `returns null on TransportFailed without permanently disabling future calls`() =
        runTest {
            withRecordingDebugLog { logging ->
                var clientInvocations = 0
                val backend =
                    IsolatedProcessUtilityOnnxBackend(
                        processClient =
                            UtilityOnnxProcessClient { _ ->
                                clientInvocations += 1
                                if (clientInvocations == 1) {
                                    UtilityOnnxRemoteResult.TransportFailed("Timed out")
                                } else {
                                    UtilityOnnxRemoteResult.Completed(text = "Recovered Title", warning = null)
                                }
                            },
                    )

                val first = backend.generate(sampleRequest)
                val second = backend.generate(sampleRequest)

                assertNull(first)
                assertEquals("Recovered Title", second)
                assertEquals(2, clientInvocations)
                assertTrue(logging.warningCalls.any { it.second.contains("Timed out") })
            }
        }

    @Test
    fun `propagates CancellationException without tripping circuit breaker`() =
        runTest {
            var clientInvocations = 0
            val backend =
                IsolatedProcessUtilityOnnxBackend(
                    processClient =
                        UtilityOnnxProcessClient { _ ->
                            clientInvocations += 1
                            if (clientInvocations == 1) {
                                throw CancellationException("caller cancelled")
                            }
                            UtilityOnnxRemoteResult.Completed(text = "After Cancel", warning = null)
                        },
                )

            assertFailsWith<CancellationException> {
                backend.generate(sampleRequest)
            }

            val second = backend.generate(sampleRequest)
            assertEquals("After Cancel", second)
        }

    @Test
    fun `maps linkToDeath RuntimeException to ProcessDied so circuit breaker engages`() =
        runTest {
            withRecordingDebugLog { logging ->
                val throwingBinder =
                    object : Binder() {
                        override fun linkToDeath(
                            recipient: IBinder.DeathRecipient,
                            flags: Int,
                        ) {
                            throw NoSuchElementException("remote binder already dead")
                        }
                    }
                val resultDeferred = CompletableDeferred<UtilityOnnxRemoteResult>()
                val backend =
                    IsolatedProcessUtilityOnnxBackend(
                        processClient =
                            UtilityOnnxProcessClient { request ->
                                AndroidUtilityOnnxProcessClient.dispatchRequest(
                                    binders =
                                        UtilityOnnxDispatchBinders(
                                            service = throwingBinder,
                                            deathRecipient = IBinder.DeathRecipient {},
                                            callbackBinder = Binder(),
                                        ),
                                    requestId = 1L,
                                    request = request,
                                    resultDeferred = resultDeferred,
                                )
                                resultDeferred.await()
                            },
                    )

                val first = backend.generate(sampleRequest)
                val second = backend.generate(sampleRequest)

                assertNull(first)
                assertNull(second)
                assertTrue(
                    logging.warningCalls.any { it.second.contains("disabling utility ONNX for this session") },
                )
            }
        }
}
