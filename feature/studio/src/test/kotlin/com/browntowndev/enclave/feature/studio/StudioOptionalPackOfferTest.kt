package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.usecase.media.GetImageGenerationCapabilitiesUseCase
import com.browntowndev.enclave.application.usecase.media.GetStudioCapablePresetsUseCase
import com.browntowndev.enclave.application.usecase.media.ResolveMediaModelTypeUseCase
import com.browntowndev.enclave.application.usecase.media.StudioTtsPlaybackUseCase
import com.browntowndev.enclave.application.usecase.studio.AddEphemeralMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.CreateStudioAlbumUseCase
import com.browntowndev.enclave.application.usecase.studio.DeleteStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.GetMediaProvidersUseCase
import com.browntowndev.enclave.application.usecase.studio.GetSelectedStudioMediaTypeUseCase
import com.browntowndev.enclave.application.usecase.studio.GetStudioMediaByIdUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveDefaultModelAssignmentsUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveEphemeralStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveStudioAlbumsUseCase
import com.browntowndev.enclave.application.usecase.studio.ObserveStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.PromoteEphemeralMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.RemoveEphemeralMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.SetSelectedStudioMediaTypeUseCase
import com.browntowndev.enclave.application.usecase.studio.ShareStudioMediaUseCase
import com.browntowndev.enclave.application.usecase.studio.StudioGenerationSession
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeShareMediaPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeUiSelectionRepository
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.download.FakeInFeatureOptionalPackUseCases
import com.browntowndev.enclave.core.ui.component.download.InFeaturePackOfferKindUi
import com.browntowndev.enclave.domain.model.download.InFeatureOptionalPackPrompt
import com.browntowndev.enclave.domain.model.download.InFeaturePackOfferKind
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.GenerationQuality
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.feature.studio.coordinators.StudioAlbumSelectionCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioCapabilitiesCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioGenerationCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioMediaActionsCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioModelOverrideCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioPlaybackCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioPromptCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioRemoteCapabilitiesCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioResolvedModelCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioSpeechCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioUiStateReducer
import com.browntowndev.enclave.feature.studio.test.FakeStudioGenerationDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class StudioOptionalPackOfferTest {
    private fun createViewModel(optionalPackUseCases: FakeInFeatureOptionalPackUseCases): MultimodalViewModel {
        val studioRepository = FakeStudioPort()
        val defaultModelRepository = FakeDefaultModelPort()
        val mediaProviderRepository = FakeMediaProviderPort()
        val localModelRepository = FakeLocalModelPort()
        val uiSelectionRepository = FakeUiSelectionRepository()
        val errorHandler = FakeViewModelErrorHandler()
        val generationCoordinator =
            StudioGenerationCoordinator(
                StudioGenerationSession(studioRepository, FakeStudioGenerationDispatcher()),
                errorHandler,
            )
        return MultimodalViewModel(
            observeDefaultModelAssignments = ObserveDefaultModelAssignmentsUseCase(defaultModelRepository),
            getMediaProviders = GetMediaProvidersUseCase(mediaProviderRepository),
            getImageGenerationCapabilitiesUseCase = GetImageGenerationCapabilitiesUseCase(localModelRepository),
            generationCoordinator = generationCoordinator,
            albumSelectionCoordinator =
                StudioAlbumSelectionCoordinator(
                    ObserveEphemeralStudioMediaUseCase(studioRepository),
                    ObserveStudioAlbumsUseCase(studioRepository),
                    ObserveStudioMediaUseCase(studioRepository),
                    CreateStudioAlbumUseCase(studioRepository),
                    PromoteEphemeralMediaUseCase(studioRepository),
                ),
            speechCoordinator = StudioSpeechCoordinator(FakeChatUseCases(FakeListenToSpeechUseCase()), errorHandler),
            playbackCoordinator = StudioPlaybackCoordinator(StudioTtsPlaybackUseCase(FakeTtsPlaybackController())),
            studioUiStateReducer = StudioUiStateReducer(),
            capabilitiesCoordinator = StudioCapabilitiesCoordinator(),
            remoteCapabilitiesCoordinator =
                StudioRemoteCapabilitiesCoordinator(
                    FakeResolveMediaProviderCapabilitiesUseCase(
                        ProviderCapabilities(
                            supportedAspectRatios = AspectRatio.entries.toList(),
                            supportedImageQualities = listOf(GenerationQuality.SPEED),
                            supportedVideoQualities = listOf(GenerationQuality.SPEED),
                            supportedVideoResolutions = listOf("480p"),
                            supportedVideoDurations = listOf(5),
                            supportsVideo = false,
                        ),
                    ),
                ),
            promptCoordinator = StudioPromptCoordinator(generationCoordinator),
            mediaActionsCoordinator =
                StudioMediaActionsCoordinator(
                    ShareStudioMediaUseCase(FakeShareMediaPort()),
                    GetStudioMediaByIdUseCase(studioRepository),
                    AddEphemeralMediaUseCase(studioRepository),
                    DeleteStudioMediaUseCase(studioRepository),
                    RemoveEphemeralMediaUseCase(studioRepository),
                    generationCoordinator,
                ),
            getSelectedStudioMediaType = GetSelectedStudioMediaTypeUseCase(uiSelectionRepository),
            setSelectedStudioMediaType = SetSelectedStudioMediaTypeUseCase(uiSelectionRepository),
            overrideCoordinator = StudioModelOverrideCoordinator(),
            resolvedModelCoordinator =
                StudioResolvedModelCoordinator(
                    resolveMediaModelTypeUseCase = ResolveMediaModelTypeUseCase(),
                    getMediaProvidersUseCase =
                        com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase(
                            mediaProviderRepository,
                        ),
                ),
            getStudioCapablePresetsUseCase = GetStudioCapablePresetsUseCase(localModelRepository, mediaProviderRepository),
            optionalPackUseCases = optionalPackUseCases.bundle,
            errorHandler = errorHandler,
            loggingPort = FakeLoggingPort(),
        )
    }

    @Test
    fun `studio exposes optional pack offer and delegates actions without leaving screen`() =
        runTest {
            val packUseCases = FakeInFeatureOptionalPackUseCases()
            val offerPrompt =
                InFeatureOptionalPackPrompt(
                    packId = "sdxl",
                    displayName = "RealVis XL v5",
                    totalBytes = 3_504_486_107L,
                    kind = InFeaturePackOfferKind.OFFER_DOWNLOAD,
                    affectedSlots = emptyList(),
                    fileSpecs = emptyList(),
                    localFileNamesToClean = listOf("realvis.zip"),
                )
            packUseCases.promptFlow.value = offerPrompt
            val viewModel = createViewModel(packUseCases)
            val collectJob = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()

            assertEquals("sdxl", viewModel.uiState.value.optionalPackPrompt?.packId)
            assertEquals(InFeaturePackOfferKindUi.OFFER_DOWNLOAD, viewModel.uiState.value.optionalPackPrompt?.kind)

            viewModel.onDownloadOptionalPack()
            viewModel.onDeclineOptionalPack()
            advanceUntilIdle()

            assertEquals(listOf(offerPrompt), packUseCases.startDownloadCalls)
            assertEquals(listOf("sdxl"), packUseCases.declineCalls)

            val repairPrompt =
                offerPrompt.copy(
                    kind = InFeaturePackOfferKind.REPAIR_PACK,
                    affectedSlots = listOf(ModelType.IMAGE_GENERATION),
                    errorMessage = "Hash mismatch",
                )
            packUseCases.promptFlow.value = repairPrompt
            advanceUntilIdle()

            assertEquals(InFeaturePackOfferKindUi.REPAIR_PACK, viewModel.uiState.value.optionalPackPrompt?.kind)

            viewModel.onRepairOptionalPack()
            viewModel.onUnassignBrokenOptionalPack()
            advanceUntilIdle()

            assertEquals(listOf(repairPrompt), packUseCases.repairCalls)
            assertEquals(listOf(repairPrompt), packUseCases.unassignCalls)
            collectJob.cancel()
        }
}
