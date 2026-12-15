package com.browntowndev.enclave.application.usecase.chat

import kotlinx.coroutines.Dispatchers

import com.browntowndev.enclave.application.usecase.FakeInferenceFactory
import com.browntowndev.enclave.application.usecase.FakeInferenceService
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AnalyzeImageUseCaseTest {
    @Test
    fun `invoke uses the vision slot and forwards image uris`() =
        runTest {
            val factory = FakeInferenceFactory()
            val visionService =
                FakeInferenceService(ModelType.VISION).apply {
                    setEmittedEvents(
                        listOf(
                            InferenceEvent.PartialResponse("A cat sleeping on a sofa.", ModelType.VISION),
                            InferenceEvent.Finished(ModelType.VISION),
                        ),
                    )
                }
            factory.serviceMap[ModelType.VISION] = visionService

            val result =
                AnalyzeImageUseCase(javax.inject.Provider { factory }, ioDispatcher = Dispatchers.IO,)(
                    imageUris = listOf("file:///tmp/test-image.jpg"),
                    prompt = "What is happening here?",
                )

            assertEquals("A cat sleeping on a sofa.", result.getOrThrow())
            assertEquals(ModelType.VISION, factory.resolvedTypes.single())
            assertEquals(listOf("file:///tmp/test-image.jpg"), visionService.getSentOptions().single().imageUris)
            assertTrue(visionService.getSentPrompts().single().contains("User request: What is happening here?"))
        }

    @Test
    fun `invoke returns failure when vision analysis is safety blocked`() =
        runTest {
            val factory = FakeInferenceFactory()
            val visionService =
                FakeInferenceService(ModelType.VISION).apply {
                    setEmittedEvents(
                        listOf(
                            InferenceEvent.SafetyBlocked("explicit content", ModelType.VISION),
                        ),
                    )
                }
            factory.serviceMap[ModelType.VISION] = visionService

            val result =
                AnalyzeImageUseCase(javax.inject.Provider { factory }, ioDispatcher = Dispatchers.IO,)(
                    imageUris = listOf("file:///tmp/blocked.jpg"),
                    prompt = "Describe it",
                )

            assertTrue(result.isFailure)
            assertIs<IllegalStateException>(result.exceptionOrNull())
            assertEquals("Vision analysis blocked: explicit content", result.exceptionOrNull()?.message)
        }

    @Test
    fun `invoke returns failure when vision model returns an empty description`() =
        runTest {
            val factory = FakeInferenceFactory()
            val visionService =
                FakeInferenceService(ModelType.VISION).apply {
                    setEmittedEvents(
                        listOf(
                            InferenceEvent.Finished(ModelType.VISION),
                        ),
                    )
                }
            factory.serviceMap[ModelType.VISION] = visionService

            val result =
                AnalyzeImageUseCase(javax.inject.Provider { factory }, ioDispatcher = Dispatchers.IO,)(
                    imageUris = listOf("file:///tmp/blank.jpg"),
                    prompt = "Describe it",
                )

            assertTrue(result.isFailure)
            assertIs<IllegalStateException>(result.exceptionOrNull())
            assertEquals("Vision model returned an empty description", result.exceptionOrNull()?.message)
        }

    @Test
    fun `invoke returns failure carrying the original error cause`() =
        runTest {
            val factory = FakeInferenceFactory()
            val cause = RuntimeException("engine exploded")
            val visionService =
                FakeInferenceService(ModelType.VISION).apply {
                    setEmittedEvents(
                        listOf(
                            InferenceEvent.Error(cause, ModelType.VISION),
                        ),
                    )
                }
            factory.serviceMap[ModelType.VISION] = visionService

            val result =
                AnalyzeImageUseCase(javax.inject.Provider { factory }, ioDispatcher = Dispatchers.IO,)(
                    imageUris = listOf("file:///tmp/error.jpg"),
                    prompt = "Describe it",
                )

            assertTrue(result.isFailure)
            assertSame(cause, result.exceptionOrNull())
        }
}
