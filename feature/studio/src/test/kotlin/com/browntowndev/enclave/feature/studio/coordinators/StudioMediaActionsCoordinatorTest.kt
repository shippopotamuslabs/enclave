package com.browntowndev.enclave.feature.studio.coordinators

import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.usecase.studio.AddEphemeralMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.DeleteStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.GetStudioMediaByIdUseCase
import com.browntowndev.enclave.application.usecase.studio.RemoveEphemeralMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.ShareStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.StudioGenerationSession
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeShareMediaPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.feature.studio.VideoGenerationState
import com.browntowndev.enclave.feature.studio.test.FakeStudioGenerationDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StudioMediaActionsCoordinatorTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private val shareMediaPort = FakeShareMediaPort()
    private val studioRepository = FakeStudioPort()
    private val dispatcher = FakeStudioGenerationDispatcher()
    private val telemetryPort = FakeTelemetry()
    private val generationCoordinator =
        StudioGenerationCoordinator(
            StudioGenerationSession(studioRepository, dispatcher),
            FakeViewModelErrorHandler(),
            OperationOutcomeEmitter(telemetry = telemetryPort, clock = SystemClock(), loggingPort = FakeLoggingPort()),
        )
    private val sessionMediaFlow = MutableStateFlow<List<com.browntowndev.enclave.feature.studio.StudioMediaUi>>(emptyList())
    private lateinit var promptCoordinator: StudioPromptCoordinator
    private lateinit var coordinator: StudioMediaActionsCoordinator

    @BeforeEach
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        promptCoordinator =
            StudioPromptCoordinator(generationCoordinator)
        coordinator =
            StudioMediaActionsCoordinator(
                ShareStudioMediaUseCase(shareMediaPort),
                GetStudioMediaByIdUseCase(studioRepository),
                AddEphemeralMediaUseCase(studioRepository),
                DeleteStudioMediaUseCase(studioRepository),
                RemoveEphemeralMediaUseCase(studioRepository),
                generationCoordinator,
            )
        coordinator.attach(
            scope = kotlinx.coroutines.CoroutineScope(testDispatcher),
            sessionMedia = sessionMediaFlow,
            hasImageToVideoModel = flowOf(true),
        )
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun shareSingleMedia_resolvesPersistedAssetFromRepository() =
        runTest {
            val persistedUri = "file:///data/user/0/com.app/files/permanent.jpg"
            studioRepository.emitMedia(
                listOf(
                    StudioMediaAsset(
                        id = "perm-1",
                        localUri = persistedUri,
                        prompt = "test",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                        albumId = "album-1",
                    ),
                ),
            )

            coordinator.shareSingleMedia("perm-1")
            advanceUntilIdle()

            assertEquals(listOf(listOf(persistedUri) to "image/*"), shareMediaPort.shareMediaCalls)
        }

    @Test
    fun onEditMedia_fromUserAction_setsReferenceImageOnPromptCoordinator() =
        runTest {
            val persistedUri = "file:///data/user/0/com.app/files/permanent.jpg"
            studioRepository.emitMedia(
                listOf(
                    StudioMediaAsset(
                        id = "perm-1",
                        localUri = persistedUri,
                        prompt = "test",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                    ),
                ),
            )

            coordinator.onEditMedia(
                prompt = promptCoordinator,
                assetId = "perm-1",
                fromUserAction = true,
            )
            advanceUntilIdle()

            val settings = promptCoordinator.settings.value as ImageGenerationSettings
            assertEquals(persistedUri, settings.referenceImageUri)
        }

    @Test
    fun onAnimateMedia_autoAnimateWithoutI2vModel_recordsOutcomeAndSetsVideoError() =
        runTest {
            studioRepository.emitMedia(
                listOf(
                    StudioMediaAsset(
                        id = "asset-1",
                        localUri = "file://image.jpg",
                        prompt = "Animate",
                        mediaType = "IMAGE",
                        createdAt = 1L,
                    ),
                ),
            )
            coordinator.attach(
                scope = kotlinx.coroutines.CoroutineScope(testDispatcher),
                sessionMedia = sessionMediaFlow,
                hasImageToVideoModel = flowOf(false),
            )

            coordinator.onAnimateMedia(promptCoordinator, "asset-1", autoAnimate = true)
            advanceUntilIdle()

            assertEquals(
                VideoGenerationState.Error(
                    sourceAssetId = "asset-1",
                    message = "No image-to-video model is set. Choose one in Settings to animate.",
                ),
                generationCoordinator.videoGenerationState.value,
            )
            assertTrue(dispatcher.startedCalls.isEmpty())
            val outcome = telemetryPort.emittedEvents.filterIsInstance<OperationOutcome>().single()
            assertEquals("studio.generation.detail_video", outcome.operationName.value)
            assertEquals(FailureClassification.EXPECTED, outcome.effectiveFailureClass)
            assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, outcome.errorType)
        }
}
