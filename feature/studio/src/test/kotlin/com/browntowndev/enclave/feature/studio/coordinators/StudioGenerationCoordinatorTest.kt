package com.browntowndev.enclave.feature.studio.coordinators

import app.cash.turbine.test
import com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.usecase.studio.StudioGenerationSession
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.ImageGenerationProgress
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.StudioModelOverride
import com.browntowndev.enclave.domain.model.media.VideoGenerationSettings
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.feature.studio.ModerationEvent
import com.browntowndev.enclave.feature.studio.VideoGenerationState
import com.browntowndev.enclave.feature.studio.test.FakeStudioGenerationDispatcher
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StudioGenerationCoordinatorTest {
    private val studioRepository = FakeStudioPort()
    private val telemetryPort = FakeTelemetry()
    private val errorHandler = FakeViewModelErrorHandler()
    private val dispatcher = FakeStudioGenerationDispatcher()
    private val ephemeralMediaFlow get() = studioRepository.ephemeralState
    private val generationErrorFlow get() = studioRepository.generationErrorState
    private val generationProgressFlow get() = studioRepository.generationProgressState
    private val activeGenerationFlow get() = studioRepository.activeGenerationState

    private lateinit var coordinator: StudioGenerationCoordinator

    @BeforeEach
    fun setup() {
        coordinator =
            StudioGenerationCoordinator(
                StudioGenerationSession(studioRepository, dispatcher),
                OperationOutcomeEmitter(telemetry = telemetryPort, clock = SystemClock()),
            )
    }

    @Test
    fun beginGenerationAttempt_startsDispatcherAndMarksGenerating() =
        runTest {
            coordinator.startObservers(this)
            coordinator.beginGenerationAttempt(
                submittedPrompt = "prompt",
                mediaType = MediaCapability.IMAGE,
                continualMode = false,
                settings = ImageGenerationSettings(),
            )
            advanceUntilIdle()

            assertTrue(coordinator.isGenerating.value)
            assertEquals("prompt", activeGenerationFlow.value?.prompt)
            val started = dispatcher.startedCalls.single()
            assertEquals("prompt", started.prompt)
            assertEquals(MediaCapability.IMAGE, started.mediaType)
            assertEquals(ImageGenerationSettings(), started.settings)

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun startObservers_activeGeneration_rehydratesGeneratingState() =
        runTest {
            val activeGeneration =
                ActiveStudioGeneration(
                    id = "gen-1",
                    prompt = "in progress",
                    mediaType = MediaCapability.VIDEO,
                    settings = VideoGenerationSettings(),
                )
            activeGenerationFlow.value = activeGeneration
            var restoredGeneration: ActiveStudioGeneration? = null

            coordinator.startObservers(this) { restoredGeneration = it }
            advanceUntilIdle()

            assertTrue(coordinator.isGenerating.value)
            assertEquals("in progress", coordinator.lastSubmittedPrompt.value)
            assertEquals(activeGeneration, restoredGeneration)

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun beginGenerationAttempt_alreadyActive_recordsOneExpectedOutcome() =
        runTest {
            coordinator.startObservers(this)
            activeGenerationFlow.value = activeGeneration()

            coordinator.beginGenerationAttempt(
                submittedPrompt = "second",
                mediaType = MediaCapability.IMAGE,
                continualMode = false,
                settings = ImageGenerationSettings(),
            )
            advanceUntilIdle()

            assertAlreadyActiveOutcome()

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun startDetailVideoGeneration_alreadyActive_recordsOneOutcomeOnly() =
        runTest {
            coordinator.startObservers(this)
            activeGenerationFlow.value = activeGeneration()
            val sourceAsset = sourceMediaAsset()

            coordinator.startDetailVideoGeneration(sourceAsset)
            advanceUntilIdle()

            assertAlreadyActiveOutcome()
            assertEquals(
                VideoGenerationState.Error(
                    sourceAssetId = "source-1",
                    message = "Another media generation is already in progress.",
                ),
                coordinator.videoGenerationState.value,
            )

            // Misattribution guard: a later newer video must not resolve the
            // rejected tap as Success now that the pending entry is cleared.
            val generatedVideo =
                sourceMediaAsset(
                    id = "video-1",
                    localUri = "file://generated.mp4",
                    mediaType = MediaCapability.VIDEO.name,
                    createdAt = 2L,
                )
            ephemeralMediaFlow.value = listOf(sourceAsset, generatedVideo)
            advanceUntilIdle()

            assertEquals(
                VideoGenerationState.Error(
                    sourceAssetId = "source-1",
                    message = "Another media generation is already in progress.",
                ),
                coordinator.videoGenerationState.value,
            )

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun stopGeneration_resetsContinualGenerationActive() {
        coordinator.beginGenerationAttempt("prompt", MediaCapability.IMAGE, continualMode = true, settings = ImageGenerationSettings())
        coordinator.stopGeneration()

        assertFalse(coordinator.isContinualGenerationActive.value)
    }

    @Test
    fun startDetailVideoGeneration_passesReferenceImageUri_andSetsLoadingState() =
        runTest {
            val sourceAsset =
                StudioMediaAsset(
                    id = "source-1",
                    localUri = "file://reference.jpg",
                    prompt = "Animate this",
                    mediaType = MediaCapability.IMAGE.name,
                    createdAt = 1L,
                )
            coordinator.startDetailVideoGeneration(sourceAsset)

            val started = dispatcher.startedCalls.single()
            assertEquals("Animate this", started.prompt)
            assertEquals(MediaCapability.VIDEO, started.mediaType)
            val settings = started.settings as VideoGenerationSettings
            assertEquals("file://reference.jpg", settings.referenceImageUri)
            assertEquals(VideoGenerationState.Loading("source-1"), coordinator.videoGenerationState.value)
        }

    @Test
    fun `ST2 continual generation continues until stopGeneration`() =
        runTest {
            coordinator.startObservers(this)
            coordinator.beginGenerationAttempt(
                submittedPrompt = "continual prompt",
                mediaType = MediaCapability.IMAGE,
                continualMode = true,
                settings = ImageGenerationSettings(),
            )
            advanceUntilIdle()
            assertTrue(coordinator.isContinualGenerationActive.value)
            assertTrue(coordinator.isGenerating.value)
            assertEquals(1, dispatcher.startedCalls.size)

            activeGenerationFlow.value = null
            advanceUntilIdle()
            assertFalse(coordinator.isGenerating.value)
            assertTrue(coordinator.isContinualGenerationActive.value)

            coordinator.onGenerativeScrollThresholdVisible("anchor-1", MediaCapability.IMAGE)
            assertEquals(2, dispatcher.startedCalls.size)
            advanceUntilIdle()
            assertTrue(coordinator.isGenerating.value)

            activeGenerationFlow.value = null
            advanceUntilIdle()
            assertFalse(coordinator.isGenerating.value)

            coordinator.onGenerativeScrollThresholdVisible("anchor-2", MediaCapability.IMAGE)
            assertEquals(3, dispatcher.startedCalls.size)

            coordinator.stopGeneration()
            assertFalse(coordinator.isContinualGenerationActive.value)
            assertFalse(coordinator.isGenerating.value)

            coordinator.onGenerativeScrollThresholdVisible("anchor-3", MediaCapability.IMAGE)
            assertEquals(3, dispatcher.startedCalls.size)

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun `continual re-generation forwards the stored override to the dispatcher`() =
        runTest {
            // Use the real coordinator with a recording fake dispatcher (Fakes preferred over MockK).
            val fakeContinualDispatcher = FakeStudioGenerationDispatcher()
            val continualCoordinator =
                StudioGenerationCoordinator(
                    StudioGenerationSession(studioRepository, fakeContinualDispatcher),
                    OperationOutcomeEmitter(telemetry = FakeTelemetry(), clock = SystemClock()),
                )
            continualCoordinator.startObservers(this)

            val override = StudioModelOverride.MediaProvider(MediaProviderId("fal-1"), "Fal Aura")
            continualCoordinator.beginGenerationAttempt(
                submittedPrompt = "continual prompt",
                mediaType = MediaCapability.IMAGE,
                continualMode = true,
                settings = ImageGenerationSettings(),
                override = override,
            )
            advanceUntilIdle()
            // Sanity: the initial attempt forwarded the override and armed continual mode.
            assertEquals(override, fakeContinualDispatcher.lastStarted?.override)
            assertTrue(continualCoordinator.isContinualGenerationActive.value)
            assertTrue(continualCoordinator.isGenerating.value)

            // Simulate the first generation completing so the continual _isGenerating guard clears.
            activeGenerationFlow.value = null
            advanceUntilIdle()
            assertFalse(continualCoordinator.isGenerating.value)
            assertTrue(continualCoordinator.isContinualGenerationActive.value)

            // Trigger the continual re-generation path (spec §5 task #14).
            continualCoordinator.onGenerativeScrollThresholdVisible("anchor-1", MediaCapability.IMAGE)
            advanceUntilIdle()

            // The continual re-generation must forward the stored override (not null).
            // If the continual path dropped the override, lastStarted.override would be null and this fails.
            assertEquals(override, fakeContinualDispatcher.lastStarted?.override)

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun observeGenerationError_mapsFalPolicyFailureAsModerationEvent() =
        runTest {
            coordinator.startObservers(this)
            coordinator.startDetailVideoGeneration(
                StudioMediaAsset(
                    id = "source-1",
                    localUri = "file://reference.jpg",
                    prompt = "Animate",
                    mediaType = MediaCapability.IMAGE.name,
                    createdAt = 1L,
                ),
            )

            coordinator.moderationEvents.test {
                generationErrorFlow.value =
                    "fal video generation failed: could not fetch queue result from " +
                    "https://queue.fal.run/requests/1 " +
                    "(fal queue result failed: 422 Output video has sensitive content.)"
                advanceUntilIdle()

                val event = awaitItem()
                assertTrue(event is ModerationEvent.Blocked)
                cancelAndIgnoreRemainingEvents()
            }

            assertNull(coordinator.error.value)
            val videoError = coordinator.videoGenerationState.value as VideoGenerationState.Error
            assertEquals("Media failed moderation.", videoError.message)

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun observeGenerationError_mapsNonModerationFailureAsError() =
        runTest {
            coordinator.startObservers(this)

            generationErrorFlow.value = "fal image generation failed: timeout"
            advanceUntilIdle()

            // Literal expected message: the mapper extracts "timeout" from the
            // fal failure prefix. Computing it via the production mapper would
            // track any mapper change automatically and pin nothing.
            assertEquals("timeout", coordinator.error.value)

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun observeGenerationProgress_mapsDomainEventsToPresentationLabels() =
        runTest {
            coordinator.startObservers(this)

            generationProgressFlow.value = ImageGenerationProgress.LoadingModel
            advanceUntilIdle()
            assertEquals("Loading model", coordinator.generationProgressLabel.value)

            generationProgressFlow.value = ImageGenerationProgress.SavingOutput
            advanceUntilIdle()
            assertEquals("Saving output", coordinator.generationProgressLabel.value)

            generationProgressFlow.value = null
            advanceUntilIdle()
            assertEquals(null, coordinator.generationProgressLabel.value)

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun ephemeralMediaUpdate_afterDetailVideoGen_setsSuccessState() =
        runTest {
            val sourceAsset =
                StudioMediaAsset(
                    id = "source-1",
                    localUri = "file://reference.jpg",
                    prompt = "Animate this",
                    mediaType = MediaCapability.IMAGE.name,
                    createdAt = 1L,
                )
            val generatedVideo =
                StudioMediaAsset(
                    id = "video-1",
                    localUri = "file://generated.mp4",
                    prompt = "Animate this",
                    mediaType = MediaCapability.VIDEO.name,
                    createdAt = 2L,
                )

            coordinator.startObservers(this)
            coordinator.startDetailVideoGeneration(sourceAsset)
            assertEquals(VideoGenerationState.Loading("source-1"), coordinator.videoGenerationState.value)

            ephemeralMediaFlow.value = listOf(sourceAsset, generatedVideo)
            advanceUntilIdle()

            assertEquals(
                VideoGenerationState.Success("source-1", "file://generated.mp4"),
                coordinator.videoGenerationState.value,
            )

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun startGeneration_dispatchFailure_recordsOneExpectedOutcome() =
        runTest {
            coordinator.startObservers(this)
            dispatcher.startFailure = IllegalStateException("queue exploded")

            coordinator.startGeneration(
                prompt = "prompt",
                mediaType = MediaCapability.IMAGE,
                settings = ImageGenerationSettings(),
            )
            advanceUntilIdle()

            assertEquals("Failed to start generation. Please try again.", coordinator.error.value)
            assertTrue(errorHandler.handledRequests.isEmpty())
            val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("studio.generation.dispatch", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.HTTP_5XX, outcome.errorType)

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun observeGenerationError_engineFailure_recordsOneExpectedOutcome() =
        runTest {
            coordinator.startObservers(this)

            generationErrorFlow.value = "fal image generation failed: timeout"
            advanceUntilIdle()

            val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("studio.generation.runtime", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.HTTP_5XX, outcome.errorType)
            assertTrue(errorHandler.handledRequests.isEmpty())
            assertEquals("timeout", coordinator.error.value)

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun observeGenerationError_moderationFailure_recordsOneExpectedOutcome() =
        runTest {
            coordinator.startObservers(this)
            coordinator.startDetailVideoGeneration(
                StudioMediaAsset(
                    id = "source-1",
                    localUri = "file://reference.jpg",
                    prompt = "Animate",
                    mediaType = MediaCapability.IMAGE.name,
                    createdAt = 1L,
                ),
            )

            generationErrorFlow.value =
                "fal video generation failed: could not fetch queue result from " +
                "https://queue.fal.run/requests/1 " +
                "(fal queue result failed: 422 Output video has sensitive content.)"
            advanceUntilIdle()

            val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("studio.generation.runtime", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
            assertTrue(errorHandler.handledRequests.isEmpty())
            assertNull(coordinator.error.value)

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun observeGenerationError_repeatRenders_sameAttempt_recordsOnce() =
        runTest {
            coordinator.startObservers(this)

            generationErrorFlow.value = "fal image generation failed: timeout"
            advanceUntilIdle()
            assertEquals(1, telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().size)

            generationErrorFlow.value = null
            advanceUntilIdle()
            generationErrorFlow.value = "fal image generation failed: timeout"
            advanceUntilIdle()
            generationErrorFlow.value = "fal image generation failed: queue exploded"
            advanceUntilIdle()

            assertEquals(1, telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().size)
            assertEquals(
                listOf(OperationErrorType.HTTP_5XX),
                telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().map { it.errorType },
            )
            assertTrue(errorHandler.handledRequests.isEmpty())

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun observeGenerationError_newAttemptAfterFailure_recordsAgain() =
        runTest {
            coordinator.startObservers(this)
            coordinator.beginGenerationAttempt(
                submittedPrompt = "prompt",
                mediaType = MediaCapability.IMAGE,
                continualMode = false,
                settings = ImageGenerationSettings(),
            )
            advanceUntilIdle()

            generationErrorFlow.value = "fal image generation failed: timeout"
            advanceUntilIdle()
            assertEquals(1, telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().size)

            activeGenerationFlow.value = null
            generationErrorFlow.value = null
            advanceUntilIdle()
            coordinator.beginGenerationAttempt(
                submittedPrompt = "prompt again",
                mediaType = MediaCapability.IMAGE,
                continualMode = false,
                settings = ImageGenerationSettings(),
            )
            advanceUntilIdle()

            generationErrorFlow.value = "fal image generation failed: timeout"
            advanceUntilIdle()

            assertEquals(2, telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().size)
            assertEquals(
                listOf(OperationErrorType.HTTP_5XX, OperationErrorType.HTTP_5XX),
                telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().map { it.errorType },
            )
            assertTrue(errorHandler.handledRequests.isEmpty())

            coroutineContext[Job]?.cancelChildren(CancellationException("test complete"))
        }

    @Test
    fun startDetailVideoGeneration_missingI2vModel_recordsOneExpectedOutcome() =
        runTest {
            val sourceAsset =
                StudioMediaAsset(
                    id = "source-1",
                    localUri = "file://reference.jpg",
                    prompt = "Animate this",
                    mediaType = MediaCapability.IMAGE.name,
                    createdAt = 1L,
                )

            coordinator.startDetailVideoGeneration(sourceAsset, hasImageToVideoModel = false)

            assertEquals(
                VideoGenerationState.Error(
                    sourceAssetId = "source-1",
                    message = "No image-to-video model is set. Choose one in Settings to animate.",
                ),
                coordinator.videoGenerationState.value,
            )
            assertTrue(dispatcher.startedCalls.isEmpty())
            val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("studio.generation.detail_video", outcome.operationName.value)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, outcome.errorType)
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    @Test
    fun startDetailVideoGeneration_withI2vModel_recordsNoOutcome() =
        runTest {
            val sourceAsset =
                StudioMediaAsset(
                    id = "source-1",
                    localUri = "file://reference.jpg",
                    prompt = "Animate this",
                    mediaType = MediaCapability.IMAGE.name,
                    createdAt = 1L,
                )

            coordinator.startDetailVideoGeneration(sourceAsset)

            assertEquals(VideoGenerationState.Loading("source-1"), coordinator.videoGenerationState.value)
            assertTrue(telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().isEmpty())
            assertTrue(errorHandler.handledRequests.isEmpty())
        }

    private fun activeGeneration(
        id: String = "existing-gen",
        prompt: String = "first",
        mediaType: MediaCapability = MediaCapability.IMAGE,
        settings: GenerationSettings = ImageGenerationSettings(),
    ) = ActiveStudioGeneration(id = id, prompt = prompt, mediaType = mediaType, settings = settings)

    private fun sourceMediaAsset(
        id: String = "source-1",
        localUri: String = "file://reference.jpg",
        prompt: String = "Animate this",
        mediaType: String = MediaCapability.IMAGE.name,
        createdAt: Long = 1L,
    ) = StudioMediaAsset(
        id = id,
        localUri = localUri,
        prompt = prompt,
        mediaType = mediaType,
        createdAt = createdAt,
    )

    private fun assertAlreadyActiveOutcome() {
        assertEquals("Another media generation is already in progress.", coordinator.error.value)
        assertTrue(dispatcher.startedCalls.isEmpty())
        assertTrue(errorHandler.handledRequests.isEmpty())
        val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
        assertEquals("studio.generation.start", outcome.operationName.value)
        assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
        assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
        assertEquals(OperationErrorType.VALIDATION_FAILED, outcome.errorType)
    }
}
