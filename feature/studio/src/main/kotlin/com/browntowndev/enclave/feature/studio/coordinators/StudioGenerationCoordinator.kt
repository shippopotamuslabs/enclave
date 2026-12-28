package com.browntowndev.enclave.feature.studio.coordinators

import com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.usecase.studio.StudioGenerationSession
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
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
import com.browntowndev.enclave.feature.studio.handleStudioFailure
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
// ENC-943 (TooManyFunctions, 24 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
class StudioGenerationCoordinator
    @Inject
    constructor(
        private val session: StudioGenerationSession,
        private val errorHandler: ViewModelErrorHandler,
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

        fun startObservers(
            scope: CoroutineScope,
            onActiveGeneration: (ActiveStudioGeneration) -> Unit = {},
        ) {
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
                // ENC-1188: one EXPECTED outcome per generation attempt; the
                // recorder drops repeat renders of the same attempt. The raw
                // error string never becomes the reason code — only the
                // bounded moderation token does.
                generationFailureRecorder.runOnce {
                    errorHandler.handleStudioFailure(
                        operationName = "studio.generation.runtime",
                        userMessage = MODERATION_REJECTED_MESSAGE,
                        cause = IllegalArgumentException("studio_generation_moderation_blocked"),
                        devMessage = "studio_generation_moderation_blocked",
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
                // ENC-1188: one EXPECTED outcome per generation attempt (see
                // the moderation branch); engine failures carry the bounded
                // generation-failed token, never the raw error string.
                generationFailureRecorder.runOnce {
                    errorHandler.handleStudioFailure(
                        operationName = "studio.generation.runtime",
                        userMessage = snackbarMessage,
                        cause = IllegalStateException("studio_generation_failed"),
                        devMessage = "studio_generation_failed",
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
                    // ENC-1188: a started attempt re-arms the once-per-attempt
                    // runtime-failure recorder.
                    generationFailureRecorder.reset()
                }
                StudioGenerationSession.StartOutcome.AlreadyActive -> {
                    _error.value = GENERATION_ALREADY_ACTIVE_MESSAGE
                }
                is StudioGenerationSession.StartOutcome.DispatchFailed -> {
                    // No throwable survives the session boundary (ENC-1184): the
                    // dispatch outcome kind itself maps to the bounded upstream bucket.
                    errorHandler.handleError(
                        ViewModelErrorRequest(
                            operationName = "studio.generation.dispatch",
                            classification = FailureClassification.EXPECTED,
                            userMessage = GENERATION_START_FAILED_MESSAGE,
                            cause = null,
                            errorType = OperationErrorType.HTTP_5XX,
                            devMessage = "studio_generation_dispatch_failed",
                        ),
                    )
                    _error.value = GENERATION_START_FAILED_MESSAGE
                }
            }
        }

        suspend fun isGenerationActive(): Boolean = session.isGenerationActive()

        fun setVideoGenerationError(
            sourceAssetId: String?,
            message: String,
        ) {
            _videoGenerationState.value = VideoGenerationState.Error(sourceAssetId, message)
        }

        fun startDetailVideoGeneration(
            asset: StudioMediaAsset,
            customPrompt: String? = null,
            hasImageToVideoModel: Boolean = true,
        ) {
            // ENC-1188: each detail-video tap is its own attempt scope for
            // the once-per-attempt failure recorder.
            generationFailureRecorder.reset()
            if (!hasImageToVideoModel) {
                generationFailureRecorder.runOnce {
                    errorHandler.handleStudioFailure(
                        operationName = "studio.generation.detail_video",
                        userMessage = STUDIO_ANIMATE_I2V_UNAVAILABLE,
                        cause = NoSuchElementException("studio_detail_video_missing_i2v_model"),
                        devMessage = "studio_detail_video_missing_i2v_model",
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

        // ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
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
            private const val DEFAULT_DETAIL_VIDEO_DURATION_SECONDS = 5
            private const val DEFAULT_DETAIL_VIDEO_RESOLUTION = "480p"
            private const val GENERATION_ALREADY_ACTIVE_MESSAGE = "Another media generation is already in progress."
            private const val GENERATION_START_FAILED_MESSAGE = "Failed to start generation. Please try again."
        }
    }

/**
 * ENC-1188: once-per-attempt gate for generation runtime failure
 * outcomes. [runOnce] executes its block only for the first failure
 * signal of an attempt, so repeated renders of the same generation
 * error cannot double-record one attempt; [reset] re-arms it per
 * attempt (started outcomes and detail-video taps). Mirrors
 * `ProfileAnalysisFailureRecorder` (ENC-1185).
 */
private class StudioGenerationFailureRecorder {
    private var recorded = false

    fun reset() {
        recorded = false
    }

    fun runOnce(record: () -> Unit) {
        if (recorded) return
        recorded = true
        record()
    }
}
