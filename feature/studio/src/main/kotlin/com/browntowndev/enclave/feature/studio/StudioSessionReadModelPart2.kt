package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCoordinator
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import com.browntowndev.enclave.domain.model.media.studioCapability
import com.browntowndev.enclave.domain.model.media.studioRequiredMediaTask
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
import com.browntowndev.enclave.feature.studio.coordinators.StudioGenerationCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioModelOverrideCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioPlaybackCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioPromptCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioRemoteCapabilitiesCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioSpeechCoordinator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

internal class StudioSessionPromptFlows(
    promptCoordinator: StudioPromptCoordinator,
    generationCoordinator: StudioGenerationCoordinator,
    albumSelectionCoordinator: StudioAlbumSelectionCoordinator,
    sessionMedia: StateFlow<List<StudioMediaUi>>,
) {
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

    val promptInputsFlow =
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

    val generationInputsFlow =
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

    val selectionInputsFlow =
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
}

// ENC-943 (LongParameterList, 13 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class StudioSessionPlaybackFlows(
    sessionInputs: StudioSessionInputs,
    overrideCoordinator: StudioModelOverrideCoordinator,
    optionalPackCoordinator: InFeatureOptionalPackCoordinator,
    remoteCapabilitiesCoordinator: StudioRemoteCapabilitiesCoordinator,
    speechCoordinator: StudioSpeechCoordinator,
    playbackCoordinator: StudioPlaybackCoordinator,
    capabilities: MutableStateFlow<ProviderCapabilities?>,
    isCapabilitiesLoading: MutableStateFlow<Boolean>,
    activeProviderFlow: Flow<MediaProviderAsset?>,
    activeModelDisplayNameFlow: Flow<String?>,
    hasModelPickerFlow: Flow<Boolean>,
    hasImageEditModelFlow: Flow<Boolean>,
    hasImageToVideoModelFlow: Flow<Boolean>,
    isImageGenerationConfiguredFlow: Flow<Boolean>,
) {
    private val capabilitiesPlaybackFlow =
        combine(
            capabilities,
            isCapabilitiesLoading,
            activeProviderFlow,
            activeModelDisplayNameFlow,
            hasModelPickerFlow,
        ) { capabilitySnapshot, capabilitiesLoading, activeProvider, activeModelDisplayName, hasModelPicker ->
            CapabilitiesPlaybackInputs(
                capabilities = capabilitySnapshot,
                isCapabilitiesLoading =
                    capabilitiesLoading &&
                        remoteCapabilitiesCoordinator.requiresRemoteCapabilitiesLoading(activeProvider),
                activeModelDisplayName = activeModelDisplayName,
                hasModelPicker = hasModelPicker,
            )
        }

    val playbackInputsFlow =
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
                hasModelPicker = capabilitiesPlayback.hasModelPicker,
            )
        }

    private val modelPickerAssetsFlow: Flow<StudioCapablePresetsUi> =
        overrideCoordinator.state
            .map { it.picker.modelType }
            .distinctUntilChanged()
            .flatMapLatest { modelType ->
                if (modelType != null) {
                    // ENC-1315: local + non-Fal preset rows stay on the capable-presets
                    // flow; Fal rows come from the enabled-models picker source,
                    // filtered by the slot's capability and required task (the same
                    // mapping GetStudioCapablePresetsUseCase applies to presets).
                    val falModels =
                        kotlinx.coroutines.flow.flow {
                            emit(
                                sessionInputs.observeEnabledMediaPickerModelsUseCase(
                                    capability = modelType.studioCapability,
                                    requiredTask = modelType.studioRequiredMediaTask(),
                                ),
                            )
                        }
                    combine(sessionInputs.getStudioCapablePresetsUseCase(modelType), falModels) { presets, fal ->
                        presets.toPickerUi(fal)
                    }
                } else {
                    flowOf(StudioCapablePresetsUi.EMPTY)
                }
            }

    val overrideInputsFlow: Flow<OverrideInputs> =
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

    val optionalPackInputsFlow: Flow<OptionalPackInputs> =
        combine(
            isImageGenerationConfiguredFlow,
            optionalPackCoordinator.prompt,
        ) { isImageGenerationConfigured, optionalPackPrompt ->
            OptionalPackInputs(
                isImageGenerationConfigured = isImageGenerationConfigured,
                optionalPackPrompt = optionalPackPrompt,
            )
        }
}
