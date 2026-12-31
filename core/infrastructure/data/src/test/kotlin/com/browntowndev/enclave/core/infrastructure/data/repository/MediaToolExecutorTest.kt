package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.usecase.media.GenerateImageUseCase
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.media.GeneratedMediaAsset
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Translated from MockK to a hand-written subclass fake (ENC-28):
 * [FakeGenerateMediaUseCase] overrides the open use-case invoke with canned
 * results/failures.
 */
class MediaToolExecutorTest {
    private val generateMediaUseCase = FakeGenerateMediaUseCase()
    private val telemetry = FakeTelemetry()

    private val executor =
        MediaToolExecutor(
            generateMediaUseCase = generateMediaUseCase,
            telemetry = telemetry,
        )

    @Test
    fun `S-CHAT-01 Image tool success JSON contains success true and success message`() =
        runTest {
            val request = imageToolRequest("""{"prompt":"a sunset","count":1}""")
            generateMediaUseCase.result =
                Result.success(
                    listOf(
                        GeneratedMediaAsset(
                            id = "chat_media_abc",
                            localUri = "file:///x",
                            prompt = "a sunset",
                            mediaType = "IMAGE",
                            createdAt = 0,
                        ),
                    ),
                )

            val result = executor.execute(request)

            assertTrue(result.resultJson.contains("\"success\":true"))
            assertTrue(result.resultJson.contains("Media generated successfully and available in Studio."))
            assertTrue(result.resultJson.contains("file:///x"))
        }

    @Test
    fun `S-CHAT-02 Image tool failure JSON contains success false and provider error text`() =
        runTest {
            val request = imageToolRequest("""{"prompt":"a sunset","count":1}""")
            generateMediaUseCase.result =
                Result.failure(IllegalStateException("No image generation provider assigned"))

            val result = executor.execute(request)

            assertTrue(result.resultJson.contains("\"success\":false"))
            assertTrue(result.resultJson.contains("No image generation provider assigned"))
        }

    @Test
    fun `S-CHAT-03 Success JSON includes asset_ids value with prefix chat_media_`() =
        runTest {
            val request = imageToolRequest("""{"prompt":"a sunset","count":1}""")
            generateMediaUseCase.result =
                Result.success(
                    listOf(
                        GeneratedMediaAsset(
                            id = "chat_media_abc",
                            localUri = "file:///x",
                            prompt = "a sunset",
                            mediaType = "IMAGE",
                            createdAt = 0,
                        ),
                    ),
                )

            val result = executor.execute(request)

            assertTrue(result.resultJson.contains("chat_media_abc"))
        }

    @Test
    fun `S-CHAT-04 Executor never calls GenerateImageUseCase directly`() {
        val constructor = MediaToolExecutor::class.java.constructors.single { it.parameterTypes.size == 2 }
        val parameterTypes = constructor.parameterTypes.map { it.name }

        assertFalse(parameterTypes.any { it.contains("GenerateImageUseCase") })
        assertFalse(MediaToolExecutor::class.java.declaredFields.any { it.type == GenerateImageUseCase::class.java })
    }

    @Test
    fun `E-CHAT-01 Unsupported tool throws IllegalArgumentException`() =
        runTest {
            val request =
                ToolCallRequest(
                    toolName = "unknown_tool",
                    argumentsJson = "{}",
                    provider = "replicate",
                    modelType = ModelType.DEFAULT,
                    chatId = ChatId("chat-1"),
                    userMessageId = MessageId("msg-1"),
                )

            val thrown =
                assertFailsWith<IllegalArgumentException> {
                    executor.execute(request)
                }

            assertEquals("Unsupported media tool: unknown_tool", thrown.message)
        }

    @Test
    fun `Image tool IOException failure JSON contains success false and Network error prefix`() =
        runTest {
            val request = imageToolRequest("""{"prompt":"a sunset","count":1}""")
            generateMediaUseCase.result = Result.failure(java.io.IOException("Service Unavailable"))

            val result = executor.execute(request)

            assertTrue(result.resultJson.contains("\"success\":false"))
            assertTrue(result.resultJson.contains("Network error: Service Unavailable"))
        }

    @Test
    fun `Image tool direct IOException throwing failure JSON contains success false and Network error prefix`() =
        runTest {
            val request = imageToolRequest("""{"prompt":"a sunset","count":1}""")
            generateMediaUseCase.failure = java.io.IOException("Gateway timeout")

            val result = executor.execute(request)

            assertTrue(result.resultJson.contains("\"success\":false"))
            assertTrue(result.resultJson.contains("Network error: Gateway timeout"))
        }

    // ENC-1230: exactly one outcome per execution; success carries no error type.
    @Test
    fun `success emits exactly one success outcome without error type`() =
        runTest {
            generateMediaUseCase.result =
                Result.success(
                    listOf(
                        GeneratedMediaAsset(
                            id = "chat_media_abc",
                            localUri = "file:///x",
                            prompt = "a sunset",
                            mediaType = "IMAGE",
                            createdAt = 0,
                        ),
                    ),
                )

            executor.execute(imageToolRequest("""{"prompt":"a sunset","count":1}"""))

            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertTrue(outcome.success)
            assertNull(outcome.errorType)
        }

    @Test
    fun `missing api key failure emits one AUTH_UNAUTHENTICATED outcome`() =
        runTest {
            assertMediaFailureEmits(
                error =
                    IllegalStateException(
                        "Media generation runs through Enclave functions and requires sign-in.",
                    ),
                expectedErrorType = OperationErrorType.AUTH_UNAUTHENTICATED,
            )
        }

    @Test
    fun `provided key not provisioned failure emits one AUTH_UNAUTHENTICATED outcome`() =
        runTest {
            assertMediaFailureEmits(
                error =
                    IllegalStateException(
                        "Media generation failed (provided_key_not_provisioned): Inference key not provisioned.",
                    ),
                expectedErrorType = OperationErrorType.AUTH_UNAUTHENTICATED,
            )
        }

    @Test
    fun `wrapped IOException failure emits one NETWORK_OFFLINE outcome`() =
        runTest {
            assertMediaFailureEmits(
                error =
                    IllegalStateException(
                        "Media generation request failed: timeout",
                        java.io.IOException("timeout"),
                    ),
                expectedErrorType = OperationErrorType.NETWORK_OFFLINE,
            )
        }

    @Test
    fun `invalid request code failure emits one VALIDATION_FAILED outcome`() =
        runTest {
            assertMediaFailureEmits(
                error =
                    IllegalStateException(
                        "Media generation failed (invalid_request): Invalid API key format",
                    ),
                expectedErrorType = OperationErrorType.VALIDATION_FAILED,
            )
        }

    @Test
    fun `entitlement required failure emits one AUTH_NOT_ENTITLED outcome`() =
        runTest {
            assertMediaFailureEmits(
                error =
                    IllegalStateException(
                        "Media generation failed (entitlement_required): Subscription required",
                    ),
                expectedErrorType = OperationErrorType.AUTH_NOT_ENTITLED,
            )
        }

    @Test
    fun `rate limited failure emits one RATE_LIMITED outcome`() =
        runTest {
            assertMediaFailureEmits(
                error = IllegalStateException("Media generation failed (rate_limited): Too many requests"),
                expectedErrorType = OperationErrorType.RATE_LIMITED,
            )
        }

    @Test
    fun `unsupported music failure emits one RESOURCE_NOT_FOUND outcome`() =
        runTest {
            assertMediaFailureEmits(
                error =
                    UnsupportedOperationException(
                        "Music generation is not available through Enclave functions yet.",
                    ),
                expectedErrorType = OperationErrorType.RESOURCE_NOT_FOUND,
            )
        }

    @Test
    fun `invalid model failure emits one VALIDATION_FAILED outcome`() =
        runTest {
            assertMediaFailureEmits(
                error = IllegalArgumentException("Model 'fal-x' does not support image editing."),
                expectedErrorType = OperationErrorType.VALIDATION_FAILED,
            )
        }

    @Test
    fun `model not configured failure emits one RESOURCE_NOT_FOUND outcome`() =
        runTest {
            assertMediaFailureEmits(
                error = IllegalStateException("No image generation provider assigned"),
                expectedErrorType = OperationErrorType.RESOURCE_NOT_FOUND,
            )
        }

    @Test
    fun `provider error failure emits one HTTP_5XX outcome`() =
        runTest {
            assertMediaFailureEmits(
                error = IllegalStateException("Media generation failed (upstream_error): boom"),
                expectedErrorType = OperationErrorType.HTTP_5XX,
            )
        }

    @Test
    fun `invalid request failure emits one VALIDATION_FAILED outcome`() =
        runTest {
            assertMediaFailureEmits(
                error = IllegalArgumentException("Settings type does not match capability IMAGE"),
                expectedErrorType = OperationErrorType.VALIDATION_FAILED,
            )
        }

    @Test
    fun `IOException failure emits one NETWORK_OFFLINE outcome`() =
        runTest {
            generateMediaUseCase.result = Result.failure(java.io.IOException("Service Unavailable"))

            val result = executor.execute(imageToolRequest("""{"prompt":"a sunset","count":1}"""))

            assertEquals("""{"success":false,"error":"Network error: Service Unavailable"}""", result.resultJson)
            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertFalse(outcome.success)
            assertEquals(OperationErrorType.NETWORK_OFFLINE, outcome.errorType)
        }

    @Test
    fun `thrown IOException emits one NETWORK_OFFLINE outcome`() =
        runTest {
            generateMediaUseCase.failure = java.io.IOException("Gateway timeout")

            val result = executor.execute(imageToolRequest("""{"prompt":"a sunset","count":1}"""))

            assertEquals("""{"success":false,"error":"Network error: Gateway timeout"}""", result.resultJson)
            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertFalse(outcome.success)
            assertEquals(OperationErrorType.NETWORK_OFFLINE, outcome.errorType)
        }

    private suspend fun assertMediaFailureEmits(
        error: Throwable,
        expectedErrorType: OperationErrorType,
    ) {
        generateMediaUseCase.result = Result.failure(error)

        val result = executor.execute(imageToolRequest("""{"prompt":"a sunset","count":1}"""))

        assertEquals("""{"success":false,"error":"${error.message}"}""", result.resultJson)
        val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
        assertFalse(outcome.success)
        assertEquals(expectedErrorType, outcome.errorType)
    }

    private fun imageToolRequest(argumentsJson: String): ToolCallRequest =
        ToolCallRequest(
            toolName = ToolDefinition.GENERATE_IMAGE.name,
            argumentsJson = argumentsJson,
            provider = "replicate",
            modelType = ModelType.DEFAULT,
            chatId = ChatId("chat-1"),
            userMessageId = MessageId("msg-1"),
        )
}
