package com.browntowndev.enclave.feature.studio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackActions
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackCoordinator
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.download.FeaturePackScope
import com.browntowndev.enclave.domain.model.inference.ModelType

import com.browntowndev.enclave.application.usecase.studio.GetSelectedStudioMediaTypeUseCase
import com.browntowndev.enclave.application.usecase.studio.SetSelectedStudioMediaTypeUseCase

import com.browntowndev.enclave.feature.studio.coordinators.StudioAlbumSelectionCoordinator
import com.browntowndev.enclave.feature.studio.coordinators.StudioMediaAlbumActions
import com.browntowndev.enclave.feature.studio.coordinators.StudioPromptSettingsActions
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
import kotlinx.coroutines.CoroutineScope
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

@HiltViewModel
class MultimodalViewModel
    @Inject
    constructor(
        internal val sessionInputs: StudioSessionInputs,
        private val sessionCoordinators: MultimodalSessionCoordinators,
        private val actionCoordinators: MultimodalActionCoordinators,
        private val mediaTypeUseCases: MultimodalMediaTypeUseCases,
        internal val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        private val generationCoordinator: StudioGenerationCoordinator
            get() = sessionCoordinators.generationCoordinator
        internal val albumSelectionCoordinator: StudioAlbumSelectionCoordinator
            get() = sessionCoordinators.albumSelectionCoordinator
        internal val speechCoordinator: StudioSpeechCoordinator
            get() = sessionCoordinators.speechCoordinator
        private val playbackCoordinator: StudioPlaybackCoordinator
            get() = sessionCoordinators.playbackCoordinator
        private val capabilitiesCoordinator: StudioCapabilitiesCoordinator
            get() = sessionCoordinators.capabilitiesCoordinator
        private val remoteCapabilitiesCoordinator: StudioRemoteCapabilitiesCoordinator
            get() = sessionCoordinators.remoteCapabilitiesCoordinator
        internal val promptCoordinator: StudioPromptCoordinator
            get() = actionCoordinators.promptCoordinator
        internal val mediaActionsCoordinator: StudioMediaActionsCoordinator
            get() = actionCoordinators.mediaActionsCoordinator
        private val getSelectedStudioMediaType: GetSelectedStudioMediaTypeUseCase
            get() = mediaTypeUseCases.getSelectedStudioMediaType
        internal val setSelectedStudioMediaType: SetSelectedStudioMediaTypeUseCase
            get() = mediaTypeUseCases.setSelectedStudioMediaType
        internal val overrideCoordinator: StudioModelOverrideCoordinator
            get() = actionCoordinators.overrideCoordinator
        internal val resolvedModelCoordinator: StudioResolvedModelCoordinator
            get() = actionCoordinators.resolvedModelCoordinator
        private val optionalPackCoordinator: InFeatureOptionalPackCoordinator
            get() = actionCoordinators.optionalPackCoordinator
        internal val vmScope: CoroutineScope
            get() = viewModelScope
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

        internal val promptSettingsActions =
            StudioPromptSettingsActions(
                actionCoordinators = actionCoordinators,
                speechCoordinator = speechCoordinator,
                mediaTypeUseCases = mediaTypeUseCases,
                sessionInputs = sessionInputs,
                errorHandler = errorHandler,
                scope = viewModelScope,
            )
        val mediaAlbumActions =
            StudioMediaAlbumActions(
                actionCoordinators = actionCoordinators,
                albumSelectionCoordinator = albumSelectionCoordinator,
                scope = viewModelScope,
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

        fun onPlayTts(text: String) {
            playbackCoordinator.onPlayTts(
                text = text,
                scope = viewModelScope,
                hasTtsProviderAssigned = { session.hasTtsProviderAssignedFlow.first() },
            )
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
                    MediaRehydrateRequest(
                        assetId = arguments.editAssetId,
                        rehydrateIds = arguments.rehydrateIds ?: emptyList(),
                        rehydrateUris = arguments.rehydrateUris ?: emptyList(),
                        rehydrateTypes = arguments.rehydrateTypes ?: emptyList(),
                        rehydratePrompts = arguments.rehydratePrompts ?: emptyList(),
                    ),
                )
            } else if (arguments.animateAssetId != null) {
                mediaAlbumActions.onAnimateMedia(
                    assetId = arguments.animateAssetId,
                    autoAnimate = arguments.autoAnimate,
                    customPrompt = arguments.animatePrompt,
                )
            } else if (!studioRouteInitialized && !generationCoordinator.isGenerationActive()) {
                clearSession()
            }
            studioRouteInitialized = true
        }

    fun onEditMedia(request: MediaRehydrateRequest) {
            mediaActionsCoordinator.onEditMedia(
                prompt = promptCoordinator,
                assetId = request.assetId,
                rehydrateIds = request.rehydrateIds,
                rehydrateUris = request.rehydrateUris,
                rehydrateTypes = request.rehydrateTypes,
                rehydratePrompts = request.rehydratePrompts,
                fromUserAction = request.fromUserAction,
            )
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
                    errorHandler.handleStudioFailure(
                        operationName = "studio.generation.begin",
                        userMessage = "Failed to start generation. Please try again.",
                        cause = e,
                        devMessage = "studio_generation_begin_failed",
                    )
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

internal fun studioResolvedModelType(
    resolvedModelCoordinator: StudioResolvedModelCoordinator,
    promptCoordinator: StudioPromptCoordinator,
): ModelType =
    resolvedModelCoordinator.resolveModelType(
        promptCoordinator.mediaType.value,
        promptCoordinator.settings.value,
    )
