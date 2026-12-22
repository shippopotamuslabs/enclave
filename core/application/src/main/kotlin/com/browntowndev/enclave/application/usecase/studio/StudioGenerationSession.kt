package com.browntowndev.enclave.application.usecase.studio

import com.browntowndev.enclave.application.port.media.StudioGenerationDispatcherPort
import com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration
import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.application.port.repository.StudioPort
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.ImageGenerationProgress
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.StudioModelOverride
import com.browntowndev.enclave.domain.model.media.withClampedGenerationCount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject

/**
 * Application-layer generation session state and workflow (ENC-228).
 *
 * Owns the active-generation claim/dispatch/stop lifecycle and the
 * generation observation flows behind [StudioPort] /
 * [StudioGenerationDispatcherPort] so presentation coordinators never
 * inject ports directly. Presentation mapping (error strings,
 * moderation events, video-detail UI state) stays in
 * :feature:studio's adapter coordinator.
 */
// ENC-943 (TooManyFunctions, 13 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
class StudioGenerationSession
    @Inject
    constructor(
        private val studioRepository: StudioPort,
        private val dispatcher: StudioGenerationDispatcherPort,
    ) {
        sealed interface StartOutcome {
            data object Started : StartOutcome

            data object AlreadyActive : StartOutcome

            data class DispatchFailed(
                val message: String?,
            ) : StartOutcome
        }

        private val _isGenerating = MutableStateFlow(false)
        val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

        private val _isContinualGenerationActive = MutableStateFlow(false)
        val isContinualGenerationActive: StateFlow<Boolean> = _isContinualGenerationActive.asStateFlow()

        private val _lastSubmittedPrompt = MutableStateFlow<String?>(null)
        val lastSubmittedPrompt: StateFlow<String?> = _lastSubmittedPrompt.asStateFlow()

        private val _lastSubmittedSettings = MutableStateFlow<GenerationSettings?>(null)
        val lastSubmittedSettings: StateFlow<GenerationSettings?> = _lastSubmittedSettings.asStateFlow()

        private var lastOverride: StudioModelOverride? = null

        private val _generationError = MutableStateFlow<String?>(null)
        val generationError: StateFlow<String?> = _generationError.asStateFlow()

        private val _generationProgress = MutableStateFlow<ImageGenerationProgress?>(null)
        val generationProgress: StateFlow<ImageGenerationProgress?> = _generationProgress.asStateFlow()

        private val _activeGenerationExpectedCount = MutableStateFlow(1)
        val activeGenerationExpectedCount: StateFlow<Int> = _activeGenerationExpectedCount.asStateFlow()

        private val _activeGenerationBaselineMediaCount = MutableStateFlow(0)
        val activeGenerationBaselineMediaCount: StateFlow<Int> = _activeGenerationBaselineMediaCount.asStateFlow()

        val ephemeralMedia: Flow<List<StudioMediaAsset>> = studioRepository.observeEphemeralMedia()

        fun startObservers(
            scope: CoroutineScope,
            onActiveGeneration: (ActiveStudioGeneration) -> Unit = {},
        ) {
            studioRepository
                .observeActiveGeneration()
                .onEach { activeGeneration ->
                    _isGenerating.value = activeGeneration != null
                    if (activeGeneration == null) {
                        clearActiveGenerationTracking()
                    } else {
                        _lastSubmittedPrompt.value = activeGeneration.prompt
                        onActiveGeneration(activeGeneration)
                    }
                }.launchIn(scope)

            studioRepository
                .observeGenerationError()
                .onEach { generationError ->
                    _generationError.value = generationError
                    if (generationError != null) {
                        _isGenerating.value = false
                        _isContinualGenerationActive.value = false
                    }
                }.launchIn(scope)

            studioRepository
                .observeGenerationProgress()
                .onEach { progress ->
                    _generationProgress.value = progress
                }.launchIn(scope)
        }

        fun startGeneration(
            prompt: String,
            mediaType: MediaCapability,
            settings: GenerationSettings,
            override: StudioModelOverride? = null,
        ): StartOutcome {
            val generationId =
                java.util.UUID
                    .randomUUID()
                    .toString()
            val claimedGeneration =
                studioRepository.reportActiveGeneration(
                    ActiveStudioGeneration(
                        id = generationId,
                        prompt = prompt,
                        mediaType = mediaType,
                        settings = settings,
                        override = override,
                    ),
                )
            if (!claimedGeneration) {
                _isContinualGenerationActive.value = false
                return StartOutcome.AlreadyActive
            }
            return try {
                dispatcher.startGeneration(prompt, mediaType, settings, generationId, override)
                StartOutcome.Started
            } catch (error: IllegalStateException) {
                studioRepository.clearActiveGenerationIfOwned(generationId)
                _isContinualGenerationActive.value = false
                _isGenerating.value = false
                StartOutcome.DispatchFailed(error.message)
            }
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
        ): StartOutcome {
            _lastSubmittedPrompt.value = submittedPrompt
            _lastSubmittedSettings.value = settings
            lastOverride = override
            _activeGenerationExpectedCount.value =
                (settings as? ImageGenerationSettings)
                    ?.withClampedGenerationCount()
                    ?.generationCount
                    ?: 1
            _activeGenerationBaselineMediaCount.value = baselineMediaCountForPrompt
            if (continualMode && mediaType == MediaCapability.IMAGE) {
                _isContinualGenerationActive.value = true
            }
            return startGeneration(submittedPrompt, mediaType, settings, override)
        }

        /** Continues the last submitted generation when session state allows; null when it cannot. */
        fun continueLastGeneration(mediaType: MediaCapability): StartOutcome? {
            if (!canContinueGeneration(mediaType)) {
                return null
            }
            return startGeneration(
                requireNotNull(_lastSubmittedPrompt.value),
                mediaType,
                requireNotNull(_lastSubmittedSettings.value),
                lastOverride,
            )
        }

        private fun canContinueGeneration(mediaType: MediaCapability): Boolean {
            if (mediaType != MediaCapability.IMAGE) return false
            if (!_isContinualGenerationActive.value) return false
            if (_lastSubmittedPrompt.value.isNullOrBlank()) return false
            if (_lastSubmittedSettings.value == null) return false
            return !_isGenerating.value
        }

        fun stopGeneration() {
            _isContinualGenerationActive.value = false
            _isGenerating.value = false
            clearActiveGenerationTracking()
            studioRepository.clearGenerationProgress()
            studioRepository.clearActiveGeneration()
            dispatcher.stopGeneration()
        }

        suspend fun isGenerationActive(): Boolean = studioRepository.observeActiveGeneration().first() != null

        fun rejectPrompt() {
            _isGenerating.value = false
            _isContinualGenerationActive.value = false
        }

        fun resetGeneratingFlags() {
            _isGenerating.value = false
        }

        fun clearLastSubmittedPrompt() {
            _lastSubmittedPrompt.value = null
        }

        suspend fun clearGenerationError() {
            _generationError.value = null
            studioRepository.clearGenerationError()
        }

        suspend fun clearGenerationState() {
            studioRepository.clearActiveGeneration()
            studioRepository.clearGenerationError()
            studioRepository.clearEphemeralCache()
        }

        private fun clearActiveGenerationTracking() {
            _activeGenerationExpectedCount.value = 1
            _activeGenerationBaselineMediaCount.value = 0
        }
    }
