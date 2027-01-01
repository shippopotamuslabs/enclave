package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCoordinator
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.application.usecase.media.GetImageGenerationCapabilitiesUseCase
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

/**
 * Studio session read model. Combines coordinator and use-case flows into one
 * [StudioUiState] so [MultimodalViewModel] maps a single upstream instead of a
 * combine pyramid. The inputs are feature UI state, so this type stays in the
 * feature module.
 */
// ENC-1439 keep (LongParameterList): 13 coordinators/flows wired once at the ViewModel composition root; a deps holder would move the same 13-param list into a second constructor with no reuse.
@Suppress("LongParameterList")
@OptIn(ExperimentalCoroutinesApi::class)
internal class StudioSessionReadModel(
    sessionInputs: StudioSessionInputs,
    generationCoordinator: StudioGenerationCoordinator,
    albumSelectionCoordinator: StudioAlbumSelectionCoordinator,
    speechCoordinator: StudioSpeechCoordinator,
    playbackCoordinator: StudioPlaybackCoordinator,
    remoteCapabilitiesCoordinator: StudioRemoteCapabilitiesCoordinator,
    promptCoordinator: StudioPromptCoordinator,
    overrideCoordinator: StudioModelOverrideCoordinator,
    resolvedModelCoordinator: StudioResolvedModelCoordinator,
    optionalPackCoordinator: InFeatureOptionalPackCoordinator,
    capabilitiesCoordinator: StudioCapabilitiesCoordinator,
    mediaActionsCoordinator: StudioMediaActionsCoordinator,
    scope: CoroutineScope,
) {
    private val sessionMedia = albumSelectionCoordinator.sessionMediaFlow(scope)

    private val resolvedStudioModelFlow =
        resolvedModelCoordinator.observeResolvedModel(
            overrideState = overrideCoordinator.state,
            mediaType = promptCoordinator.mediaType,
            settings = promptCoordinator.settings,
            defaults = sessionInputs.observeDefaultModelAssignments(),
        )

    private val activeModelDisplayNameFlow =
        resolvedStudioModelFlow
            .map { it.displayName }
            .distinctUntilChanged()

    private val hasModelPickerFlow =
        resolvedStudioModelFlow
            .map { it.hasModelPicker }
            .distinctUntilChanged()

    private val activeProviderFlow =
        resolvedStudioModelFlow.flatMapLatest { resolved ->
            val providerId = resolved.mediaProviderId
            if (providerId != null) {
                sessionInputs.getMediaProviders().map { providers ->
                    providers.find { it.id == providerId }
                }
            } else {
                flowOf(null)
            }
        }

    /**
     * Emits the on-device backend capabilities while the active image-generation slot is a
     * local stable-diffusion (Bonsai) assignment, or `null` for remote/other slots so the
     * remote capabilities coordinator stays in charge of provider-backed schemas.
     *
     * Capabilities are sourced through [GetImageGenerationCapabilitiesUseCase] so Studio drives
     * its pickers from the same capability shape as remote providers.
     */
    private val localImageCapabilitiesFlow =
        resolvedStudioModelFlow
            .map { resolved ->
                resolved.localConfigId?.takeIf { resolved.mediaProviderId == null }
            }.distinctUntilChanged()
            .flatMapLatest { localConfigId: LocalModelConfigurationId? ->
                if (localConfigId == null) {
                    flowOf<ProviderCapabilities?>(null)
                } else {
                    flow {
                        emit(sessionInputs.getImageGenerationCapabilitiesUseCase.localCapabilities(localConfigId))
                    }
                }
            }

    private val capabilities = MutableStateFlow<ProviderCapabilities?>(null)
    private val isCapabilitiesLoading = MutableStateFlow(false)

    val hasTtsProviderAssignedFlow =
        sessionInputs
            .observeDefaultModelAssignments()
            .map { assignments ->
                assignments.any { assignment ->
                    assignment.modelType == ModelType.TTS && assignment.ttsProviderId != null
                }
            }.distinctUntilChanged()

    val isImageGenerationConfiguredFlow =
        resolvedStudioModelFlow
            .map { it.isImageGenerationConfigured() }
            .distinctUntilChanged()

    private val hasImageEditModelFlow =
        sessionInputs
            .observeDefaultModelAssignments()
            .map { assignments ->
                assignments.any { assignment ->
                    assignment.modelType == ModelType.IMAGE_EDIT &&
                        (assignment.mediaProviderId != null || assignment.localConfigId != null)
                }
            }.distinctUntilChanged()

    private val hasImageToVideoModelFlow =
        sessionInputs
            .observeDefaultModelAssignments()
            .map { assignments ->
                assignments.any { assignment ->
                    assignment.modelType == ModelType.IMAGE_TO_VIDEO && assignment.mediaProviderId != null
                }
            }.distinctUntilChanged()

    private val promptFlows =
        StudioSessionPromptFlows(
            promptCoordinator = promptCoordinator,
            generationCoordinator = generationCoordinator,
            albumSelectionCoordinator = albumSelectionCoordinator,
            sessionMedia = sessionMedia,
        )

    private val promptInputsFlow = promptFlows.promptInputsFlow

    private val generationInputsFlow = promptFlows.generationInputsFlow

    private val selectionInputsFlow = promptFlows.selectionInputsFlow

    private val playbackFlows =
        StudioSessionPlaybackFlows(
            sessionInputs = sessionInputs,
            overrideCoordinator = overrideCoordinator,
            optionalPackCoordinator = optionalPackCoordinator,
            remoteCapabilitiesCoordinator = remoteCapabilitiesCoordinator,
            speechCoordinator = speechCoordinator,
            playbackCoordinator = playbackCoordinator,
            capabilities = capabilities,
            isCapabilitiesLoading = isCapabilitiesLoading,
            activeProviderFlow = activeProviderFlow,
            activeModelDisplayNameFlow = activeModelDisplayNameFlow,
            hasModelPickerFlow = hasModelPickerFlow,
            hasImageEditModelFlow = hasImageEditModelFlow,
            hasImageToVideoModelFlow = hasImageToVideoModelFlow,
            isImageGenerationConfiguredFlow = isImageGenerationConfiguredFlow,
        )

    private val playbackInputsFlow = playbackFlows.playbackInputsFlow

    private val overrideInputsFlow = playbackFlows.overrideInputsFlow

    private val optionalPackInputsFlow = playbackFlows.optionalPackInputsFlow

    val uiState: StateFlow<StudioUiState> =
        combine(
            combine(promptInputsFlow, generationInputsFlow, ::Pair),
            selectionInputsFlow,
            playbackInputsFlow,
            overrideInputsFlow,
            optionalPackInputsFlow,
        ) {
            (promptInputs, generationInputs),
            selectionInputs,
            playbackInputs,
            overrideInputs,
            optionalPackInputs,
            ->
            sessionInputs.studioUiStateReducer.reduce(
                StudioUiStateReducer.ReduceParams(
                    prompt = promptInputs.prompt,
                    isGenerating = generationInputs.isGenerating,
                    mediaType = promptInputs.mediaType,
                    sessionMedia = selectionInputs.sessionMedia,
                    sessionSavedAssetIds = selectionInputs.sessionSavedAssetIds,
                    selectedMediaItemIds = selectionInputs.selectedMediaItemIds,
                    albums = selectionInputs.albums,
                    settings = promptInputs.settings,
                    capabilities = playbackInputs.capabilities,
                    isCapabilitiesLoading = playbackInputs.isCapabilitiesLoading,
                    selectedTemplateId = promptInputs.selectedTemplateId,
                    isSettingsOpen = promptInputs.isSettingsOpen,
                    isSaveBottomSheetOpen = selectionInputs.isSaveBottomSheetOpen,
                    continualMode = promptInputs.continualMode,
                    isContinualGenerationActive = generationInputs.isContinualGenerationActive,
                    error = generationInputs.error,
                    generationProgressLabel = generationInputs.generationProgressLabel,
                    lastSubmittedPrompt = generationInputs.lastSubmittedPrompt,
                    activeGenerationExpectedCount = generationInputs.activeGenerationExpectedCount,
                    activeGenerationBaselineMediaCount = generationInputs.activeGenerationBaselineMediaCount,
                    videoGenerationState = generationInputs.videoGenerationState,
                    speechState = playbackInputs.speechState,
                    isPlayingTts = playbackInputs.isPlayingTts,
                    referenceMediaType = promptInputs.referenceMediaType,
                    isImageGenerationConfigured = optionalPackInputs.isImageGenerationConfigured,
                    hasImageEditModel = playbackInputs.hasImageEditModel,
                    hasImageToVideoModel = playbackInputs.hasImageToVideoModel,
                    activeModelDisplayName = playbackInputs.activeModelDisplayName,
                    hasModelPicker = playbackInputs.hasModelPicker,
                    modelPickerAssets = overrideInputs.modelPickerAssets,
                    isModelPickerVisible = overrideInputs.isModelPickerVisible,
                    selectedModelIdInPicker = overrideInputs.selectedModelIdInPicker,
                    resolvedModelTypeLabel = overrideInputs.resolvedModelTypeLabel,
                    optionalPackPrompt = optionalPackInputs.optionalPackPrompt,
                ),
            )
        }.stateIn(
            scope = scope,
            started = SharingStarted.WhileSubscribed(SUBSCRIBE_TIMEOUT_MS),
            initialValue = StudioUiState(),
        )

    init {
        // The remote coordinator only resolves provider-backed schemas; feed the on-device
        // stable-diffusion capabilities directly when the active image slot is local.
        combine(localImageCapabilitiesFlow, promptCoordinator.mediaType) { localCapabilities, mediaType ->
            localCapabilities to mediaType
        }.onEach { (localCapabilities, mediaType) ->
            if (localCapabilities != null && mediaType == MediaCapability.IMAGE) {
                isCapabilitiesLoading.value = false
                capabilities.value = localCapabilities
            }
        }.launchIn(scope)
        capabilitiesCoordinator.observe(
            scope = scope,
            settings = promptCoordinator.settings,
            capabilitiesFlow = capabilities,
        )
        remoteCapabilitiesCoordinator.attach(
            scope = scope,
            activeProviderFlow = activeProviderFlow,
            mediaType = promptCoordinator.mediaType,
            capabilities = capabilities,
            isCapabilitiesLoading = isCapabilitiesLoading,
        )
        mediaActionsCoordinator.attach(
            scope = scope,
            sessionMedia = sessionMedia,
            hasImageToVideoModel = hasImageToVideoModelFlow,
        )
    }

    private companion object {
        private const val SUBSCRIBE_TIMEOUT_MS = 5_000L
    }
}
