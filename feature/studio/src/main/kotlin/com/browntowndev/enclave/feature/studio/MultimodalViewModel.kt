package com.browntowndev.enclave.feature.studio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackActions
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCoordinator
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.download.FeaturePackScope
import com.browntowndev.enclave.domain.model.inference.ModelType

import com.browntowndev.enclave.application.usecase.studio.GetSelectedStudioMediaTypeUseCase
import com.browntowndev.enclave.application.usecase.studio.SetSelectedStudioMediaTypeUseCase

import com.browntowndev.enclave.feature.studio.coordinators.StudioAlbumSelectionCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioCapabilitiesCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioGenerationCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioMediaActionsCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioModelOverrideCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioResolvedModelCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioPlaybackCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioPromptCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioRemoteCapabilitiesCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioSpeechCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

// ENC-943: MultimodalViewModel: facade over 13 studio coordinators; public handlers are the screen's event surface.
@Suppress("LongParameterList", "TooManyFunctions")
@HiltViewModel
class MultimodalViewModel
    @Inject
    constructor(
        private val sessionInputs: StudioSessionInputs,
        private val generationCoordinator: StudioGenerationCoordinator,
        private val albumSelectionCoordinator: StudioAlbumSelectionCoordinator,
        private val speechCoordinator: StudioSpeechCoordinator,
        private val playbackCoordinator: StudioPlaybackCoordinator,
        private val capabilitiesCoordinator: StudioCapabilitiesCoordinator,
        private val remoteCapabilitiesCoordinator: StudioRemoteCapabilitiesCoordinator,
        private val promptCoordinator: StudioPromptCoordinator,
        private val mediaActionsCoordinator: StudioMediaActionsCoordinator,
        private val getSelectedStudioMediaType: GetSelectedStudioMediaTypeUseCase,
        private val setSelectedStudioMediaType: SetSelectedStudioMediaTypeUseCase,
        private val overrideCoordinator: StudioModelOverrideCoordinator,
        private val resolvedModelCoordinator: StudioResolvedModelCoordinator,
        private val optionalPackCoordinator: InFeatureOptionalPackCoordinator,
        private val errorHandler: ViewModelErrorHandler,
        private val loggingPort: LoggingPort,
    ) : ViewModel() {
        private val generationAttemptInFlight = AtomicBoolean(false)
        private val session =
            StudioSessionReadModel(
                sessionInputs = sessionInputs,
                generationCoordinator = generationCoordinator,
                albumSelectionCoordinator = albumSelectionCoordinator,
                speechCoordinator = speechCoordinator,
                playbackCoordinator = playbackCoordinator,
                remoteCapabilitiesCoordinator = remoteCapabilitiesCoordinator,
                promptCoordinator = promptCoordinator,
                overrideCoordinator = overrideCoordinator,
                resolvedModelCoordinator = resolvedModelCoordinator,
                optionalPackCoordinator = optionalPackCoordinator,
                capabilitiesCoordinator = capabilitiesCoordinator,
                mediaActionsCoordinator = mediaActionsCoordinator,
                scope = viewModelScope,
            )
        val uiState = session.uiState
        internal val optionalPackActions =
            InFeatureOptionalPackActions(
                onDownload = { optionalPackCoordinator.onDownload(viewModelScope) },
                onDecline = { optionalPackCoordinator.onDecline(viewModelScope) },
                onRepair = { optionalPackCoordinator.onRepair(viewModelScope) },
                onUnassign = { optionalPackCoordinator.onUnassign(viewModelScope) },
            )

        private val _moderationEvents = Channel<ModerationEvent>(Channel.BUFFERED)
        val moderationEvents: Flow<ModerationEvent> = _moderationEvents.receiveAsFlow()

        init {
            optionalPackCoordinator.start(
                scope = viewModelScope,
                featureScope = FeaturePackScope.STUDIO,
                operationNamePrefix = "studio",
            )
            generationCoordinator.startObservers(
                scope = viewModelScope,
                onActiveGeneration = promptCoordinator::restoreActiveGeneration,
            )
            viewModelScope.launch {
                val persistedMediaType = getSelectedStudioMediaType().first()
                promptCoordinator.restoreLastMediaType(persistedMediaType)
            }
            generationCoordinator.moderationEvents
                .onEach { event -> _moderationEvents.send(event) }
                .launchIn(viewModelScope)
            speechCoordinator.observeResults(viewModelScope) { text ->
                promptCoordinator.prompt.value = text
            }
            resolvedModelCoordinator.attachProviderCache(viewModelScope)
        }

        fun onMicClick() {
            speechCoordinator.onMicClick(viewModelScope, promptCoordinator.prompt.value)
        }

        fun onPlayTts(text: String) {
            playbackCoordinator.onPlayTts(
                text = text,
                scope = viewModelScope,
                hasTtsProviderAssigned = { session.hasTtsProviderAssignedFlow.first() },
            )
        }

        fun onPromptChange(newPrompt: String) {
            promptCoordinator.onPromptChange(newPrompt)
        }

        fun onUpdateReferenceImage(uri: String?) {
            val previousModelType = studioResolvedModelType(resolvedModelCoordinator, promptCoordinator)
            promptCoordinator.onUpdateReferenceImage(uri)
            resolvedModelCoordinator.revalidateOverrideIfModelTypeChanged(
                overrideCoordinator = overrideCoordinator,
                previousModelType = previousModelType,
                mediaType = promptCoordinator.mediaType.value,
                settings = promptCoordinator.settings.value,
                scope = viewModelScope,
            )
        }

        fun onSettingsToggle() {
            promptCoordinator.onSettingsToggle()
        }

        fun onUpdateSettings(newSettings: StudioGenerationSettingsUi) {
            val previousModelType = studioResolvedModelType(resolvedModelCoordinator, promptCoordinator)
            promptCoordinator.onUpdateSettings(newSettings.toDomain())
            resolvedModelCoordinator.revalidateOverrideIfModelTypeChanged(
                overrideCoordinator = overrideCoordinator,
                previousModelType = previousModelType,
                mediaType = promptCoordinator.mediaType.value,
                settings = promptCoordinator.settings.value,
                scope = viewModelScope,
            )
        }

        fun onContinualModeToggle(enabled: Boolean) {
            promptCoordinator.onContinualModeToggle(enabled)
        }

        fun onMediaTypeChange(type: StudioMediaTypeUi) {
            overrideCoordinator.clearForCapabilityChange()
            val domainType = type.toDomain()
            promptCoordinator.onMediaTypeChange(domainType)
            viewModelScope.launch {
                setSelectedStudioMediaType(domainType)
            }
        }

        fun onTemplateSelected(template: StudioTemplateUi) {
            promptCoordinator.onTemplateSelected(template.toDomain())
        }

        fun onOpenModelPicker() {
            val modelType = studioResolvedModelType(resolvedModelCoordinator, promptCoordinator)
            overrideCoordinator.openPicker(
                modelType = modelType,
                current = overrideCoordinator.state.value.committedOverride,
            )
        }

        fun onStageModelSelection(option: StudioModelOptionUi) {
            overrideCoordinator.stageSelection(option.toDomainOverride())
        }

        fun onConfirmModelSelection() {
            overrideCoordinator.confirmSelection()
        }

        fun onCancelModelPicker() {
            overrideCoordinator.cancelPicker()
        }

        fun shareMedia(assetIds: Set<String>) {
            mediaActionsCoordinator.shareMedia(assetIds)
        }

        fun shareSingleMedia(assetId: String) {
            mediaActionsCoordinator.shareSingleMedia(assetId)
        }

        /** Whether the route-argument entrypoint has run its first-call branch. */
        private var studioRouteInitialized = false

        /**
         * The one entrypoint for the Studio route's navigation
         * arguments (ENC-1047): an edit argument (or a rehydrate set)
         * opens the editor, an animate argument opens the animator,
         * and a plain first entry clears an idle leftover session.
         * Later argument changes with no edit/animate payload leave
         * the session alone. The Route only forwards the arguments.
         */
        suspend fun onStudioRouteArguments(arguments: StudioRouteArguments) {
            if (arguments.editAssetId != null || arguments.rehydrateUris != null) {
                onEditMedia(
                    assetId = arguments.editAssetId,
                    rehydrateIds = arguments.rehydrateIds ?: emptyList(),
                    rehydrateUris = arguments.rehydrateUris ?: emptyList(),
                    rehydrateTypes = arguments.rehydrateTypes ?: emptyList(),
                    rehydratePrompts = arguments.rehydratePrompts ?: emptyList(),
                )
            } else if (arguments.animateAssetId != null) {
                onAnimateMedia(
                    assetId = arguments.animateAssetId,
                    autoAnimate = arguments.autoAnimate,
                    customPrompt = arguments.animatePrompt,
                )
            } else if (!studioRouteInitialized && !generationCoordinator.isGenerationActive()) {
                clearSession()
            }
            studioRouteInitialized = true
        }

        // ENC-943 (LongParameterList): rehydration inputs are one edit-session contract.
    @Suppress("LongParameterList")
    fun onEditMedia(
            assetId: String?,
            rehydrateIds: List<String> = emptyList(),
            rehydrateUris: List<String> = emptyList(),
            rehydrateTypes: List<String> = emptyList(),
            rehydratePrompts: List<String> = emptyList(),
            fromUserAction: Boolean = false,
        ) {
            mediaActionsCoordinator.onEditMedia(
                prompt = promptCoordinator,
                assetId = assetId,
                rehydrateIds = rehydrateIds,
                rehydrateUris = rehydrateUris,
                rehydrateTypes = rehydrateTypes,
                rehydratePrompts = rehydratePrompts,
                fromUserAction = fromUserAction,
            )
        }

        fun onAnimateMedia(
            assetId: String,
            autoAnimate: Boolean = false,
            customPrompt: String? = null,
        ) {
            mediaActionsCoordinator.onAnimateMedia(
                prompt = promptCoordinator,
                assetId = assetId,
                autoAnimate = autoAnimate,
                customPrompt = customPrompt,
            )
        }

        fun deleteMedia(id: String) {
            mediaActionsCoordinator.deleteMedia(id)
        }

        fun onToggleSaveBottomSheet() {
            albumSelectionCoordinator.onToggleSaveBottomSheet()
        }

        fun onAddAlbum(name: String) {
            albumSelectionCoordinator.onAddAlbum(viewModelScope, name)
        }

        fun toggleMediaSelection(id: String) {
            albumSelectionCoordinator.toggleMediaSelection(id)
        }

        fun clearMediaSelection() {
            albumSelectionCoordinator.clearMediaSelection()
        }

        fun onSaveSelectedMediaToAlbum(albumId: String) {
            albumSelectionCoordinator.onSaveSelectedMediaToAlbum(viewModelScope, albumId)
        }

        fun clearSession() {
            overrideCoordinator.clearSession()
            promptCoordinator.clearSession(viewModelScope, albumSelectionCoordinator)
        }

        fun clearError() {
            generationCoordinator.clearError(viewModelScope)
        }


        fun generate() {
            if (generationCoordinator.isGenerating.value || generationCoordinator.isContinualGenerationActive.value) {
                generationAttemptInFlight.set(false)
                generationCoordinator.stopGeneration()
                return
            }

            if (generationAttemptInFlight.get()) {
                generationAttemptInFlight.set(false)
                return
            }

            val submittedPrompt = promptCoordinator.prompt.value
            if (submittedPrompt.isBlank()) return

            if (!generationAttemptInFlight.compareAndSet(false, true)) {
                return
            }

            viewModelScope.launch {
                try {
                    if (!session.isImageGenerationConfiguredFlow.first()) {
                        return@launch
                    }
                    val baselineMediaCountForPrompt =
                        uiState.value.groupedGallery
                            .find { group -> group.prompt == submittedPrompt }
                            ?.mediaItems
                            ?.size
                            ?: 0
                    generationCoordinator.beginGenerationAttempt(
                        submittedPrompt = submittedPrompt,
                        mediaType = promptCoordinator.mediaType.value,
                        continualMode = promptCoordinator.continualMode.value,
                        settings = promptCoordinator.settings.value,
                        baselineMediaCountForPrompt = baselineMediaCountForPrompt,
                        override = overrideCoordinator.state.value.committedOverride,
                    )
                    promptCoordinator.prompt.update { "" }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorHandler.handleExpected(
                        operationName = "studio.generation.begin",
                        userMessage = "Failed to start generation. Please try again.",
                        cause = e,
                    )
                    loggingPort.error("MultimodalViewModel", "Failed to begin generation", e)
                    generationCoordinator.rejectPrompt("Failed to start generation. Please try again.")
                } finally {
                    generationAttemptInFlight.set(false)
                }
            }
        }

        fun onGenerativeScrollThresholdVisible(anchorAssetId: String) {
            generationCoordinator.onGenerativeScrollThresholdVisible(
                anchorAssetId = anchorAssetId,
                mediaType = promptCoordinator.mediaType.value,
            )
        }

        override fun onCleared() {
            super.onCleared()
            overrideCoordinator.clearSession()
            speechCoordinator.onCleared()
            playbackCoordinator.onCleared()
        }
    }

private fun studioResolvedModelType(
    resolvedModelCoordinator: StudioResolvedModelCoordinator,
    promptCoordinator: StudioPromptCoordinator,
): ModelType =
    resolvedModelCoordinator.resolveModelType(
        promptCoordinator.mediaType.value,
        promptCoordinator.settings.value,
    )
