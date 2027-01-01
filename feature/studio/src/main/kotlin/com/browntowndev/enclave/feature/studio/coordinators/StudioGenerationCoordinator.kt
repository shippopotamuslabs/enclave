package com.browntowndev.enclave.feature.studio.coordinators

import com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.usecase.studio.StudioGenerationSession
import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.GenerationQuality
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.ImageGenerationProgress
import com.browntowndev.enclave.core.ui.model.presentationLabel
import com.browntowndev.enclave.domain.model.media.StudioModelOverride
import com.browntowndev.enclave.domain.model.media.VideoGenerationSettings
import com.browntowndev.enclave.feature.studio.MODERATION_REJECTED_MESSAGE
import com.browntowndev.enclave.feature.studio.ModerationEvent
import com.browntowndev.enclave.feature.studio.STUDIO_ANIMATE_I2V_UNAVAILABLE
import com.browntowndev.enclave.feature.studio.StudioGenerationErrorMessages
import com.browntowndev.enclave.feature.studio.VideoGenerationState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Presentation adapter over [StudioGenerationSession] (ENC-228): owns
 * video-detail UI state, moderation/snackbar mapping, and scroll-anchor
 * dedupe; the generation workflow itself lives in the application
 * session interactor.
 */
// ENC-1439 keep (TooManyFunctions): the 24 functions are the single generation-coordinator surface MultimodalViewModel and StudioSessionReadModel consume; extracting the clear/reset group would need pass-through wrappers or retarget every caller to a second object.
@Suppress("TooManyFunctions")
class StudioGenerationCoordinator
    @Inject
    constructor(
        private val session: StudioGenerationSession,
        private val operationOutcomeEmitter: OperationOutcomeEmitter,
    ) {
        val isGenerating: StateFlow<Boolean> = session.isGenerating
        val isContinualGenerationActive: StateFlow<Boolean> = session.isContinualGenerationActive
        val lastSubmittedPrompt: StateFlow<String?> = session.lastSubmittedPrompt
        val activeGenerationExpectedCount: StateFlow<Int> = session.activeGenerationExpectedCount
        val activeGenerationBaselineMediaCount: StateFlow<Int> = session.activeGenerationBaselineMediaCount

        private val _error = MutableStateFlow<String?>(null)
        val error: StateFlow<String?> = _error.asStateFlow()

        private val _generationProgressLabel = MutableStateFlow<String?>(null)
        val generationProgressLabel: StateFlow<String?> = _generationProgressLabel.asStateFlow()

        private val _videoGenerationState = MutableStateFlow<VideoGenerationState>(VideoGenerationState.Idle)
        val videoGenerationState: StateFlow<VideoGenerationState> = _videoGenerationState.asStateFlow()

        private val _moderationEvents = Channel<ModerationEvent>(Channel.BUFFERED)
        val moderationEvents: Flow<ModerationEvent> = _moderationEvents.receiveAsFlow()

        private val consumedScrollAnchors = mutableSetOf<String>()

        private val generationFailureRecorder = StudioGenerationFailureRecorder()

        var lastProcessedEditAssetId: String? = null
        var lastProcessedAnimateAssetId: String? = null

        private var pendingDetailVideoSourceAssetId: String? = null
        private var pendingDetailVideoSourceCreatedAt: Long? = null

        // Stored scope: the non-suspend start path launches outcomes here.
        private var observerScope: CoroutineScope? = null

        fun startObservers(
            scope: CoroutineScope,
            onActiveGeneration: (ActiveStudioGeneration) -> Unit = {},
        ) {
            observerScope = scope
            session.startObservers(scope, onActiveGeneration)
            session.ephemeralMedia
                .onEach { media -> resolveDetailVideoGeneration(media) }
                .launchIn(scope)
            session.generationError
                .onEach { generationError ->
                    if (generationError != null) {
                        handleGenerationError(generationError)
                    }
                }.launchIn(scope)
            session.generationProgress
                .onEach { progress ->
                    _generationProgressLabel.value = progress?.presentationLabel()
                }.launchIn(scope)
        }

        private suspend fun handleGenerationError(generationError: String) {
            if (StudioGenerationErrorMessages.isModerationError(generationError)) {
                // One outcome per attempt; repeat renders record nothing more.
                // The raw error string never becomes the reason code.
                generationFailureRecorder.runOnce {
                    operationOutcomeEmitter.emitFailure(
                        tag = TAG,
                        warningPrefix = "Failed to emit operation outcome studio.generation.runtime",
                        operationName = "studio.generation.runtime",
                        errorType = OperationErrorType.VALIDATION_FAILED,
                    )
                }
                _moderationEvents.send(
                    ModerationEvent.Blocked(
                        prompt = session.lastSubmittedPrompt.value.orEmpty(),
                    ),
                )
                pendingDetailVideoSourceAssetId?.let { sourceAssetId ->
                    _videoGenerationState.value =
                        VideoGenerationState.Error(
                            sourceAssetId = sourceAssetId,
                            message = MODERATION_REJECTED_MESSAGE,
                        )
                    clearPendingDetailVideoGeneration()
                }
            } else {
                val snackbarMessage = StudioGenerationErrorMessages.toSnackbarMessage(generationError)
                // One outcome per attempt; engine failures carry the bounded
                // generation-failed token, never the raw error string.
                generationFailureRecorder.runOnce {
                    operationOutcomeEmitter.emitFailure(
                        tag = TAG,
                        warningPrefix = "Failed to emit operation outcome studio.generation.runtime",
                        operationName = "studio.generation.runtime",
                        errorType = OperationErrorType.HTTP_5XX,
                    )
                }
                _error.value = snackbarMessage
                pendingDetailVideoSourceAssetId?.let { sourceAssetId ->
                    _videoGenerationState.value =
                        VideoGenerationState.Error(
                            sourceAssetId = sourceAssetId,
                            message = snackbarMessage,
                        )
                    clearPendingDetailVideoGeneration()
                }
            }
        }

        fun stopGeneration() {
            session.stopGeneration()
        }

        fun startGeneration(
            prompt: String,
            mediaType: MediaCapability,
            settings: GenerationSettings,
            override: StudioModelOverride? = null,
        ) {
            _generationProgressLabel.value = null
            handleStartOutcome(session.startGeneration(prompt, mediaType, settings, override))
        }

        private fun handleStartOutcome(outcome: StudioGenerationSession.StartOutcome) {
            when (outcome) {
                StudioGenerationSession.StartOutcome.Started -> {
                    // A started attempt re-arms the once-per-attempt recorder.
                    generationFailureRecorder.reset()
                }
                StudioGenerationSession.StartOutcome.AlreadyActive -> {
                    // Bounded token studio_generation_already_active (emitFailure has no devMessage).
                    reportRejectedStart(
                        operationName = "studio.generation.start",
                        message = GENERATION_ALREADY_ACTIVE_MESSAGE,
                        errorType = OperationErrorType.VALIDATION_FAILED,
                        warningPrefix = "Failed to emit operation outcome studio.generation.start",
                    )
                }
                is StudioGenerationSession.StartOutcome.DispatchFailed -> {
                    // No throwable survives the session boundary (ENC-1184): the
                    // dispatch outcome kind itself maps to the bounded upstream bucket.
                    // Bounded token: studio_generation_dispatch_failed.
                    reportRejectedStart(
                        operationName = "studio.generation.dispatch",
                        message = GENERATION_START_FAILED_MESSAGE,
                        errorType = OperationErrorType.HTTP_5XX,
                        warningPrefix = "Failed to emit operation outcome studio.generation.dispatch",
                    )
                }
            }
        }

        // Telemetry-only outcome plus the single _error surfacing; also clears
        // an armed detail-video pending entry so a rejected start cannot strand
        // the video state on Loading or misattribute a later video.
        private fun reportRejectedStart(
            operationName: String,
            message: String,
            errorType: OperationErrorType,
            warningPrefix: String,
        ) {
            observerScope?.launch {
                operationOutcomeEmitter.emitFailure(
                    tag = TAG,
                    warningPrefix = warningPrefix,
                    operationName = operationName,
                    errorType = errorType,
                )
            }
            _error.value = message
            pendingDetailVideoSourceAssetId?.let { sourceAssetId ->
                _videoGenerationState.value =
                    VideoGenerationState.Error(sourceAssetId = sourceAssetId, message = message)
                clearPendingDetailVideoGeneration()
            }
        }

        suspend fun isGenerationActive(): Boolean = session.isGenerationActive()

        suspend fun startDetailVideoGeneration(
            asset: StudioMediaAsset,
            customPrompt: String? = null,
            hasImageToVideoModel: Boolean = true,
        ) {
            // Each detail-video tap is its own recorder scope.
            generationFailureRecorder.reset()
            if (!hasImageToVideoModel) {
                generationFailureRecorder.runOnce {
                    operationOutcomeEmitter.emitFailure(
                        tag = TAG,
                        warningPrefix = "Failed to emit operation outcome studio.generation.detail_video",
                        operationName = "studio.generation.detail_video",
                        errorType = OperationErrorType.RESOURCE_NOT_FOUND,
                    )
                }
                _videoGenerationState.value =
                    VideoGenerationState.Error(
                        sourceAssetId = asset.id,
                        message = STUDIO_ANIMATE_I2V_UNAVAILABLE,
                    )
                return
            }
            val prompt = customPrompt ?: asset.prompt
            pendingDetailVideoSourceAssetId = asset.id
            pendingDetailVideoSourceCreatedAt = asset.createdAt
            _videoGenerationState.value = VideoGenerationState.Loading(asset.id)
            handleStartOutcome(
                session.startGeneration(
                    prompt = prompt,
                    mediaType = MediaCapability.VIDEO,
                    settings =
                        VideoGenerationSettings(
                            aspectRatio = AspectRatio.ONE_ONE,
                            quality = GenerationQuality.SPEED,
                            videoDuration = DEFAULT_DETAIL_VIDEO_DURATION_SECONDS,
                            videoResolution = DEFAULT_DETAIL_VIDEO_RESOLUTION,
                            referenceImageUri = asset.localUri,
                        ),
                ),
            )
        }

        // ENC-1439 keep (LongParameterList): mirrors the 6-input StudioGenerationSession.beginGenerationAttempt port in core:application that it forwards to; a coordinator-local holder would diverge from that session contract.
        @Suppress("LongParameterList")
        fun beginGenerationAttempt(
            submittedPrompt: String,
            mediaType: MediaCapability,
            continualMode: Boolean,
            settings: GenerationSettings,
            baselineMediaCountForPrompt: Int = 0,
            override: StudioModelOverride? = null,
        ) {
            lastProcessedEditAssetId = null
            lastProcessedAnimateAssetId = null
            handleStartOutcome(
                session.beginGenerationAttempt(
                    submittedPrompt = submittedPrompt,
                    mediaType = mediaType,
                    continualMode = continualMode,
                    settings = settings,
                    baselineMediaCountForPrompt = baselineMediaCountForPrompt,
                    override = override,
                ),
            )
        }

        fun onContinualModeDisabled() {
            stopGeneration()
            clearScrollAnchors()
        }

        fun clearScrollAnchors() {
            consumedScrollAnchors.clear()
        }

        fun resetVideoGenerationState() {
            clearPendingDetailVideoGeneration()
            _videoGenerationState.value = VideoGenerationState.Idle
        }

        private fun resolveDetailVideoGeneration(media: List<StudioMediaAsset>) {
            val sourceAssetId = pendingDetailVideoSourceAssetId ?: return
            val sourceCreatedAt = pendingDetailVideoSourceCreatedAt ?: return
            val generatedVideo =
                media
                    .filter { asset ->
                        asset.mediaType == MediaCapability.VIDEO.name &&
                            asset.createdAt > sourceCreatedAt
                    }.maxByOrNull { it.createdAt }
                    ?: return

            _videoGenerationState.value =
                VideoGenerationState.Success(
                    sourceAssetId = sourceAssetId,
                    localUri = generatedVideo.localUri,
                )
            clearPendingDetailVideoGeneration()
        }

        private fun clearPendingDetailVideoGeneration() {
            pendingDetailVideoSourceAssetId = null
            pendingDetailVideoSourceCreatedAt = null
        }

        fun onGenerativeScrollThresholdVisible(
            anchorAssetId: String,
            mediaType: MediaCapability,
        ) {
            val cannotContinueGeneration =
                mediaType != MediaCapability.IMAGE ||
                    !session.isContinualGenerationActive.value ||
                    session.lastSubmittedPrompt.value.isNullOrBlank() ||
                    session.lastSubmittedSettings.value == null ||
                    session.isGenerating.value
            if (cannotContinueGeneration || !consumedScrollAnchors.add(anchorAssetId)) {
                return
            }
            session.continueLastGeneration(mediaType)?.let { handleStartOutcome(it) }
        }

        fun clearError(scope: CoroutineScope) {
            _error.value = null
            scope.launch {
                session.clearGenerationError()
            }
        }

        fun clearLocalError() {
            _error.value = null
        }

        fun rejectPrompt(message: String) {
            _error.value = message
            session.rejectPrompt()
        }

        fun resetGeneratingFlags() {
            session.resetGeneratingFlags()
        }

        fun clearLastSubmittedPrompt() {
            session.clearLastSubmittedPrompt()
        }

        fun resetProcessedAssetIds() {
            lastProcessedEditAssetId = null
            lastProcessedAnimateAssetId = null
        }

        fun clearEditAssetId(id: String) {
            if (id == lastProcessedEditAssetId) {
                lastProcessedEditAssetId = null
            }
        }

        fun clearAnimateAssetId(id: String) {
            if (id == lastProcessedAnimateAssetId) {
                lastProcessedAnimateAssetId = null
            }
        }

        fun clearGenerationState(scope: CoroutineScope) {
            scope.launch {
                session.clearGenerationState()
            }
        }

        private companion object {
            private const val TAG = "StudioGenerationCoordinator"
            private const val DEFAULT_DETAIL_VIDEO_DURATION_SECONDS = 5
            private const val DEFAULT_DETAIL_VIDEO_RESOLUTION = "480p"
            private const val GENERATION_ALREADY_ACTIVE_MESSAGE = "Another media generation is already in progress."
            private const val GENERATION_START_FAILED_MESSAGE = "Failed to start generation. Please try again."
        }
    }

/** Records at most one failure per attempt; [reset] re-arms it. */
private class StudioGenerationFailureRecorder {
    private var recorded = false

    fun reset() {
        recorded = false
    }

    suspend fun runOnce(record: suspend () -> Unit) {
        if (recorded) return
        recorded = true
        record()
    }
}
