package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.feature.studio.coordinators.GenerationInputs
import com.browntowndev.enclave.feature.studio.coordinators.PromptCoreInputs
import com.browntowndev.enclave.feature.studio.coordinators.PromptInputs
import com.browntowndev.enclave.feature.studio.coordinators.PromptMetaInputs
import com.browntowndev.enclave.feature.studio.coordinators.SelectionInputs
import com.browntowndev.enclave.feature.studio.coordinators.StudioAlbumSelectionCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioGenerationCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioPromptCoordinator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine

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
