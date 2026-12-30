package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.usecase.auth.ObserveAccountPresenceUseCase
import com.browntowndev.enclave.application.usecase.download.InFeatureOptionalPackUseCases
import com.browntowndev.enclave.application.usecase.media.GetImageGenerationCapabilitiesUseCase
import com.browntowndev.enclave.application.usecase.media.GetStudioCapablePresetsUseCase
import com.browntowndev.enclave.application.usecase.media.ObserveEnabledMediaPickerModelsUseCase
import com.browntowndev.enclave.application.usecase.media.SaveMediaProviderUseCase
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
import com.browntowndev.enclave.core.testing.FakeApiModelCatalogPort
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeByokFalMediaEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeProvidedMediaEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeShareMediaPort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeUiSelectionRepository
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.download.FakeInFeatureOptionalPackUseCases
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCoordinator
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.domain.util.SystemClock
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

private val DEFAULT_STUDIO_CAPABILITIES =
    ProviderCapabilities(
        supportedAspectRatios = emptyList(),
        supportedImageQualities = emptyList(),
        supportedVideoQualities = emptyList(),
        supportedVideoResolutions = emptyList(),
        supportedVideoDurations = emptyList(),
        supportsVideo = false,
    )

object MultimodalViewModelTestSupport {
    fun createViewModel(
        defaultModelRepository: FakeDefaultModelPort = FakeDefaultModelPort(),
        mediaProviderRepository: FakeMediaProviderPort = FakeMediaProviderPort(),
        localModelRepository: FakeLocalModelPort = FakeLocalModelPort(),
        studioRepository: FakeStudioPort = FakeStudioPort(),
        uiSelectionRepository: FakeUiSelectionRepository = FakeUiSelectionRepository(),
        shareMediaPort: FakeShareMediaPort = FakeShareMediaPort(),
        playbackController: FakeTtsPlaybackController = FakeTtsPlaybackController(),
        dispatcher: FakeStudioGenerationDispatcher = FakeStudioGenerationDispatcher(),
        listenToSpeechUseCase: FakeListenToSpeechUseCase = FakeListenToSpeechUseCase(),
        errorHandler: FakeViewModelErrorHandler = FakeViewModelErrorHandler(),
        resolveMediaProviderCapabilitiesUseCase: FakeResolveMediaProviderCapabilitiesUseCase =
            FakeResolveMediaProviderCapabilitiesUseCase(DEFAULT_STUDIO_CAPABILITIES),
        observeDefaultModelAssignments: ObserveDefaultModelAssignmentsUseCase =
            ObserveDefaultModelAssignmentsUseCase(defaultModelRepository),
        getMediaProviders: GetMediaProvidersUseCase =
            GetMediaProvidersUseCase(
                mediaProviderRepository,
                ObserveAccountPresenceUseCase(
                    FakeAuthManager(AuthState.Authenticated(UserProfile("uid", "User", "u@example.com", null))),
                    FakeSettingsPort(),
                ),
            ),
        getImageGenerationCapabilitiesUseCase: GetImageGenerationCapabilitiesUseCase =
            GetImageGenerationCapabilitiesUseCase(localModelRepository),
        generationCoordinator: StudioGenerationCoordinator =
            StudioGenerationCoordinator(
                StudioGenerationSession(studioRepository, dispatcher),
                errorHandler,
                OperationOutcomeEmitter(telemetry = FakeTelemetry(), clock = SystemClock()),
            ),
        albumSelectionCoordinator: StudioAlbumSelectionCoordinator =
            StudioAlbumSelectionCoordinator(
                ObserveEphemeralStudioMediaUseCase(studioRepository),
                ObserveStudioAlbumsUseCase(studioRepository),
                ObserveStudioMediaUseCase(studioRepository),
                CreateStudioAlbumUseCase(studioRepository),
                PromoteEphemeralMediaUseCase(studioRepository),
            ),
        speechCoordinator: StudioSpeechCoordinator =
            StudioSpeechCoordinator(FakeChatUseCases(listenToSpeechUseCase), errorHandler),
        playbackCoordinator: StudioPlaybackCoordinator =
            StudioPlaybackCoordinator(StudioTtsPlaybackUseCase(playbackController)),
        studioUiStateReducer: StudioUiStateReducer = StudioUiStateReducer(),
        capabilitiesCoordinator: StudioCapabilitiesCoordinator = StudioCapabilitiesCoordinator(),
        remoteCapabilitiesCoordinator: StudioRemoteCapabilitiesCoordinator =
            StudioRemoteCapabilitiesCoordinator(resolveMediaProviderCapabilitiesUseCase, errorHandler),
        promptCoordinator: StudioPromptCoordinator =
            StudioPromptCoordinator(generationCoordinator),
        mediaActionsCoordinator: StudioMediaActionsCoordinator =
            StudioMediaActionsCoordinator(
                ShareStudioMediaUseCase(shareMediaPort),
                GetStudioMediaByIdUseCase(studioRepository),
                AddEphemeralMediaUseCase(studioRepository),
                DeleteStudioMediaUseCase(studioRepository),
                RemoveEphemeralMediaUseCase(studioRepository),
                generationCoordinator,
            ),
        getSelectedStudioMediaType: GetSelectedStudioMediaTypeUseCase =
            GetSelectedStudioMediaTypeUseCase(uiSelectionRepository),
        setSelectedStudioMediaType: SetSelectedStudioMediaTypeUseCase =
            SetSelectedStudioMediaTypeUseCase(uiSelectionRepository),
        overrideCoordinator: StudioModelOverrideCoordinator = StudioModelOverrideCoordinator(),
        resolvedModelCoordinator: StudioResolvedModelCoordinator =
            StudioResolvedModelCoordinator(
                resolveMediaModelTypeUseCase = ResolveMediaModelTypeUseCase(),
                getMediaProvidersUseCase =
                    com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase(
                        mediaProviderRepository,
                    ),
            ),
        getStudioCapablePresetsUseCase: GetStudioCapablePresetsUseCase =
            GetStudioCapablePresetsUseCase(localModelRepository, mediaProviderRepository),
        observeEnabledMediaPickerModelsUseCase: ObserveEnabledMediaPickerModelsUseCase =
            ObserveEnabledMediaPickerModelsUseCase(
                apiModelCatalogPort = FakeApiModelCatalogPort(),
                mediaProviderRepository = mediaProviderRepository,
                providedMediaEnabledModelsPort = FakeProvidedMediaEnabledModelsPort(),
                byokFalMediaEnabledModelsPort = FakeByokFalMediaEnabledModelsPort(),
                backoff = com.browntowndev.enclave.application.usecase.media.FalCatalogRateLimitBackoff(
                    com.browntowndev.enclave.core.testing.TestClock(),
                ),
            ),
        saveMediaProviderUseCase: SaveMediaProviderUseCase = SaveMediaProviderUseCase(mediaProviderRepository),
        optionalPackUseCases: InFeatureOptionalPackUseCases =
            FakeInFeatureOptionalPackUseCases().bundle,
        optionalPackCoordinator: InFeatureOptionalPackCoordinator =
            InFeatureOptionalPackCoordinator(
                optionalPackUseCases = optionalPackUseCases,
                errorHandler = errorHandler,
                operationOutcomeEmitter =
                    OperationOutcomeEmitter(telemetry = FakeTelemetry(), clock = SystemClock()),
            ),
    ): MultimodalViewModel =
        MultimodalViewModel(
            sessionInputs =
                StudioSessionInputs(
                    observeDefaultModelAssignments = observeDefaultModelAssignments,
                    getMediaProviders = getMediaProviders,
                    getImageGenerationCapabilitiesUseCase = getImageGenerationCapabilitiesUseCase,
                    studioUiStateReducer = studioUiStateReducer,
                    getStudioCapablePresetsUseCase = getStudioCapablePresetsUseCase,
                    observeEnabledMediaPickerModelsUseCase = observeEnabledMediaPickerModelsUseCase,
                    saveMediaProviderUseCase = saveMediaProviderUseCase,
                ),
            sessionCoordinators =
                MultimodalSessionCoordinators(
                    generationCoordinator = generationCoordinator,
                    albumSelectionCoordinator = albumSelectionCoordinator,
                    speechCoordinator = speechCoordinator,
                    playbackCoordinator = playbackCoordinator,
                    capabilitiesCoordinator = capabilitiesCoordinator,
                    remoteCapabilitiesCoordinator = remoteCapabilitiesCoordinator,
                ),
            actionCoordinators =
                MultimodalActionCoordinators(
                    promptCoordinator = promptCoordinator,
                    mediaActionsCoordinator = mediaActionsCoordinator,
                    overrideCoordinator = overrideCoordinator,
                    resolvedModelCoordinator = resolvedModelCoordinator,
                    optionalPackCoordinator = optionalPackCoordinator,
                ),
            mediaTypeUseCases =
                MultimodalMediaTypeUseCases(
                    getSelectedStudioMediaType = getSelectedStudioMediaType,
                    setSelectedStudioMediaType = setSelectedStudioMediaType,
                ),
            errorHandler = errorHandler,
        )
}
