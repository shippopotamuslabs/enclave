package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCoordinator
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.application.usecase.media.GetImageGenerationCapabilitiesUseCase
import com.browntowndev.enclave.feature.studio.coordinators.CapabilitiesPlaybackInputs
import com.browntowndev.enclave.feature.studio.coordinators.GenerationInputs
import com.browntowndev.enclave.feature.studio.coordinators.OptionalPackInputs
import com.browntowndev.enclave.feature.studio.coordinators.OverrideInputs
import com.browntowndev.enclave.feature.studio.coordinators.PlaybackInputs
import com.browntowndev.enclave.feature.studio.coordinators.PromptCoreInputs
import com.browntowndev.enclave.feature.studio.coordinators.PromptInputs
import com.browntowndev.enclave.feature.studio.coordinators.PromptMetaInputs
import com.browntowndev.enclave.feature.studio.coordinators.SelectionInputs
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
import kotlinx.coroutines.flow.Flow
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
        sessionInputs.observeDefaultModelAssignments()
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
        sessionInputs.observeDefaultModelAssignments()
            .map { assignments ->
                assignments.any { assignment ->
                    assignment.modelType == ModelType.IMAGE_EDIT &&
                        (assignment.mediaProviderId != null || assignment.localConfigId != null)
                }
            }.distinctUntilChanged()

    private val hasImageToVideoModelFlow =
        sessionInputs.observeDefaultModelAssignments()
            .map { assignments ->
                assignments.any { assignment ->
                    assignment.modelType == ModelType.IMAGE_TO_VIDEO && assignment.mediaProviderId != null
                }
            }.distinctUntilChanged()

    private val promptCoreFlow =
        combine(
            promptCoordinator.prompt,
            promptCoordinator.mediaType,
            promptCoordinator.settings,
        ) { prompt, mediaType, settings ->
            PromptCoreInputs(
                prompt = prompt,
                mediaType = mediaType,
                settings = settings,
            )
        }

    private val promptMetaFlow =
        combine(
            promptCoordinator.selectedTemplateId,
            promptCoordinator.isSettingsOpen,
            promptCoordinator.continualMode,
            promptCoordinator.referenceMediaType,
        ) { templateId, isSettingsOpen, continualMode, referenceMediaType ->
            PromptMetaInputs(
                selectedTemplateId = templateId,
                isSettingsOpen = isSettingsOpen,
                continualMode = continualMode,
                referenceMediaType = referenceMediaType,
            )
        }

    private val promptInputsFlow =
        combine(promptCoreFlow, promptMetaFlow) { core, meta ->
            PromptInputs(
                prompt = core.prompt,
                mediaType = core.mediaType,
                settings = core.settings,
                selectedTemplateId = meta.selectedTemplateId,
                isSettingsOpen = meta.isSettingsOpen,
                continualMode = meta.continualMode,
                referenceMediaType = meta.referenceMediaType,
            )
        }

    private val generationInputsFlow =
        combine(
            combine(
                generationCoordinator.isGenerating,
                generationCoordinator.lastSubmittedPrompt,
                generationCoordinator.isContinualGenerationActive,
                generationCoordinator.error,
                generationCoordinator.generationProgressLabel,
            ) { isGenerating, lastSubmittedPrompt, isContinualGenerationActive, error, generationProgressLabel ->
                GenerationInputs(
                    isGenerating = isGenerating,
                    lastSubmittedPrompt = lastSubmittedPrompt,
                    isContinualGenerationActive = isContinualGenerationActive,
                    error = error,
                    generationProgressLabel = generationProgressLabel,
                    activeGenerationExpectedCount = 1,
                    activeGenerationBaselineMediaCount = 0,
                    videoGenerationState = VideoGenerationState.Idle,
                )
            },
            combine(
                generationCoordinator.activeGenerationExpectedCount,
                generationCoordinator.activeGenerationBaselineMediaCount,
            ) { activeGenerationExpectedCount, activeGenerationBaselineMediaCount ->
                activeGenerationExpectedCount to activeGenerationBaselineMediaCount
            },
        ) { generationInputs, generationTracking ->
            generationInputs.copy(
                activeGenerationExpectedCount = generationTracking.first,
                activeGenerationBaselineMediaCount = generationTracking.second,
            )
        }.combine(generationCoordinator.videoGenerationState) { generationInputs, videoGenerationState ->
            generationInputs.copy(videoGenerationState = videoGenerationState)
        }

    private val selectionInputsFlow =
        combine(
            sessionMedia,
            albumSelectionCoordinator.sessionSavedAssetIds,
            albumSelectionCoordinator.selectedMediaItemIds,
            albumSelectionCoordinator.albumsFlow,
            albumSelectionCoordinator.isSaveBottomSheetOpen,
        ) { sessionMediaItems, sessionSavedAssetIds, selectedMediaItemIds, albums, isSaveBottomSheetOpen ->
            SelectionInputs(
                sessionMedia = sessionMediaItems,
                sessionSavedAssetIds = sessionSavedAssetIds,
                selectedMediaItemIds = selectedMediaItemIds,
                albums = albums,
                isSaveBottomSheetOpen = isSaveBottomSheetOpen,
            )
        }

    private val capabilitiesPlaybackFlow =
        combine(
            capabilities,
            isCapabilitiesLoading,
            activeProviderFlow,
            activeModelDisplayNameFlow,
        ) { capabilitySnapshot, capabilitiesLoading, activeProvider, activeModelDisplayName ->
            CapabilitiesPlaybackInputs(
                capabilities = capabilitySnapshot,
                isCapabilitiesLoading =
                    capabilitiesLoading &&
                        remoteCapabilitiesCoordinator.requiresRemoteCapabilitiesLoading(activeProvider),
                activeModelDisplayName = activeModelDisplayName,
            )
        }

    private val playbackInputsFlow =
        combine(
            capabilitiesPlaybackFlow,
            speechCoordinator.speechState,
            playbackCoordinator.isPlayingTts,
            hasImageEditModelFlow,
            hasImageToVideoModelFlow,
        ) { capabilitiesPlayback, speechState, isPlayingTts, hasImageEdit, hasImageToVideo ->
            PlaybackInputs(
                capabilities = capabilitiesPlayback.capabilities,
                isCapabilitiesLoading = capabilitiesPlayback.isCapabilitiesLoading,
                speechState = speechState,
                isPlayingTts = isPlayingTts,
                hasImageEditModel = hasImageEdit,
                hasImageToVideoModel = hasImageToVideo,
                activeModelDisplayName = capabilitiesPlayback.activeModelDisplayName,
            )
        }

    private val modelPickerAssetsFlow: Flow<StudioCapablePresetsUi> =
        overrideCoordinator.state
            .map { it.picker.modelType }
            .distinctUntilChanged()
            .flatMapLatest { modelType ->
                if (modelType != null) {
                    sessionInputs.getStudioCapablePresetsUseCase(modelType).map { it.toPickerUi() }
                } else {
                    flowOf(StudioCapablePresetsUi.EMPTY)
                }
            }

    private val overrideInputsFlow: Flow<OverrideInputs> =
        combine(
            overrideCoordinator.state,
            modelPickerAssetsFlow,
        ) { overrideState, pickerAssets ->
            OverrideInputs(
                modelPickerAssets = pickerAssets,
                isModelPickerVisible = overrideState.picker.isVisible,
                selectedModelIdInPicker = overrideState.picker.pendingSelection?.optionId(),
                resolvedModelTypeLabel = overrideState.picker.modelType?.displayName(),
            )
        }

    private val optionalPackInputsFlow: Flow<OptionalPackInputs> =
        combine(
            isImageGenerationConfiguredFlow,
            optionalPackCoordinator.prompt,
        ) { isImageGenerationConfigured, optionalPackPrompt ->
            OptionalPackInputs(
                isImageGenerationConfigured = isImageGenerationConfigured,
                optionalPackPrompt = optionalPackPrompt,
            )
        }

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
