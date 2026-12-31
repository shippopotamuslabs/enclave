package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import com.browntowndev.enclave.application.usecase.profile.ClearProfileCorpusUseCase
import com.browntowndev.enclave.application.usecase.profile.GetLatestProfileSynthesisUseCase
import com.browntowndev.enclave.application.usecase.profile.ObserveApiModelConfigurationsUseCase
import com.browntowndev.enclave.application.usecase.profile.ObserveProfileAnalysisProgressUseCase
import com.browntowndev.enclave.application.usecase.profile.PrepareProfileCorpusUseCase
import com.browntowndev.enclave.application.usecase.profile.SavePsychProfileUseCase
import com.browntowndev.enclave.application.usecase.profile.StartProfileAnalysisUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.profile.AnalysisPass
import com.browntowndev.enclave.domain.util.suspendRunCatching
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ProfileBuilderViewModel
    @Inject
    constructor(
        private val corpusDeps: ProfileCorpusDeps,
        private val analysisDeps: ProfileAnalysisDeps,
        private val errorHandler: ViewModelErrorHandler,
        // ENC-780: onCleared cleanup outlives viewModelScope, so it runs on the
        // application scope instead of a raw CoroutineScope.
        @ApplicationScope private val applicationScope: CoroutineScope,
    ) : ViewModel() {
        private val observeApiModelConfigurations: ObserveApiModelConfigurationsUseCase
            get() = corpusDeps.observeApiModelConfigurations
        private val clearProfileCorpus: ClearProfileCorpusUseCase
            get() = corpusDeps.clearProfileCorpus
        private val prepareProfileCorpus: PrepareProfileCorpusUseCase
            get() = corpusDeps.prepareProfileCorpus
        private val startProfileAnalysis: StartProfileAnalysisUseCase
            get() = corpusDeps.startProfileAnalysis
        private val observeProfileAnalysisProgress: ObserveProfileAnalysisProgressUseCase
            get() = analysisDeps.observeProfileAnalysisProgress
        private val getLatestProfileSynthesis: GetLatestProfileSynthesisUseCase
            get() = analysisDeps.getLatestProfileSynthesis
        private val savePsychProfile: SavePsychProfileUseCase
            get() = analysisDeps.savePsychProfile
        private val initialState = ProfileBuilderInternalState()
        private val _uiState = MutableStateFlow(initialState)

        val uiState: StateFlow<ProfileBuilderUiState> =
            combine(
                _uiState,
                observeApiModelConfigurations().map { configs -> configs.map { config -> config.toUi() } },
            ) { state, configs ->
                state.toUiState(configs)
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = initialState.toUiState(emptyList()),
            )

        private var progressJob: Job? = null

        // ENC-1185: one surface failure outcome per analysis attempt;
        // reset by startAnalysis, claimed by the recorder's runOnce.
        private val analysisFailureRecorder = ProfileAnalysisFailureRecorder()

        fun onModelSelected(configId: String) {
            _uiState.update { it.copy(selectedConfigId = configId) }
        }

        fun onFilesSelected(
            uris: List<String>,
            names: List<String>,
        ) {
            val nonZip =
                names.filterNot { name ->
                    name
                        .substringAfterLast('/')
                        .substringAfterLast(':')
                        .lowercase()
                        .endsWith(".zip")
                }
            if (nonZip.isNotEmpty()) {
                val names =
                    nonZip.joinToString { n ->
                        n.substringAfterLast('/').substringAfterLast(':')
                    }
                // ENC-1185: one EXPECTED outcome; the dev message stays the
                // bounded reason (file names never reach telemetry).
                errorHandler.handleSettingsFailure(
                    operationName = "profile.files.select",
                    userMessage = "Only .zip export files are supported",
                    cause = IllegalArgumentException("profile_files_non_zip_rejected"),
                    devMessage = "profile_files_non_zip_rejected",
                )
                _uiState.update {
                    it.copy(errorMessage = "Only .zip export files are supported. Unsupported: $names")
                }
                return
            }
            _uiState.update {
                it.copy(selectedFileUris = uris, selectedFileNames = names, errorMessage = null)
            }
        }

        fun goToStep(step: Int) {
            _uiState.update { it.copy(currentStep = step, errorMessage = null) }
        }

        fun onProceedFromFiles() {
            val state = _uiState.value
            if (state.selectedFileUris.isEmpty()) return
            _uiState.update { it.copy(isPreparingCorpus = true, currentStep = PROFILE_BUILDER_STEP_COST) }
            viewModelScope.launch {
                try {
                    val corpusRunId = state.corpusRunId
                    val estimate =
                        prepareProfileCorpus(
                            corpusRunId = corpusRunId,
                            fileUris = state.selectedFileUris,
                            configId = state.selectedConfigId?.let { ApiModelConfigurationId(it) },
                        )
                    _uiState.update { it.copy(isPreparingCorpus = false, costEstimate = estimate.toUi()) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorHandler.handleSettingsFailure(
                        operationName = "profile.corpus.prepare",
                        userMessage = "Failed to prepare corpus",
                        cause = e,
                        devMessage = "profile_corpus_prepare_failed",
                    )
                    _uiState.update {
                        it.copy(
                            isPreparingCorpus = false,
                            errorMessage = "Failed to prepare corpus",
                            currentStep = PROFILE_BUILDER_STEP_FILES,
                        )
                    }
                }
            }
        }

        fun startAnalysis() {
            val state = _uiState.value
            val configId = state.selectedConfigId ?: return

            // Double-start protection guard
            if (state.isAnalysisRunning) return

            // ENC-1185: a new attempt records its own first failure signal.
            analysisFailureRecorder.reset()
            _uiState.update {
                it.copy(
                    isAnalysisRunning = true,
                    currentStep = PROFILE_BUILDER_STEP_PROGRESS,
                )
            }

            viewModelScope.launch {
                try {
                    startProfileAnalysis(state.corpusRunId, ApiModelConfigurationId(configId))
                    observeWorkProgress()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorHandler.handleSettingsFailure(
                        operationName = "profile.analysis.start",
                        userMessage = "Failed to start analysis",
                        cause = e,
                        devMessage = "profile_analysis_start_failed",
                    )
                    _uiState.update {
                        it.copy(
                            isAnalysisRunning = false,
                            analysisError = "Failed to start analysis",
                        )
                    }
                }
            }
        }

        private fun observeWorkProgress() {
            // Cancel prior job to prevent stacking collectors
            progressJob?.cancel()
            progressJob =
                observeProfileAnalysisProgress(_uiState.value.corpusRunId)
                    .onEach { progress ->
                        val progressError = progress.error
                        _uiState.update {
                            it.copy(
                                currentPass = progress.currentPass,
                                currentPassName = AnalysisPass.fromIndex(progress.currentPass - 1)?.displayName,
                                totalPasses = progress.totalPasses,
                                isAnalysisRunning = progress.isRunning,
                                isAnalysisComplete = progress.isComplete,
                                analysisError = progress.error,
                            )
                        }

                        // ENC-1185: the first progress error of an attempt
                        // records one surface EXPECTED outcome via the
                        // recorder; repeated emissions of
                        // the same error state record nothing more, and the
                        // worker's own profile.analysis outcome stays a
                        // distinct operation series.
                        if (progressError != null) {
                            analysisFailureRecorder.runOnce {
                                errorHandler.handleSettingsFailure(
                                    operationName = "profile.analysis.progress",
                                    userMessage = progressError,
                                    cause = IllegalStateException("profile_analysis_progress_failed"),
                                    devMessage = "profile_analysis_progress_failed",
                                )
                            }
                        }

                        if (progress.isComplete) {
                            loadProfileContent()
                        }
                    }.launchIn(viewModelScope)
        }

        private fun loadProfileContent() {
            viewModelScope.launch {
                val profileText =
                    try {
                        getLatestProfileSynthesis(_uiState.value.corpusRunId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val claimed =
                            analysisFailureRecorder.runOnce {
                                errorHandler.handleSettingsFailure(
                                    operationName = "profile.analysis.load",
                                    userMessage = "Failed to load profile",
                                    cause = e,
                                    devMessage = "profile_analysis_load_failed",
                                )
                            }
                        if (claimed) {
                            _uiState.update {
                                it.copy(
                                    isAnalysisComplete = false,
                                    analysisError = "Failed to load profile",
                                )
                            }
                        }
                        return@launch
                    }
                if (profileText != null) {
                    _uiState.update {
                        it.copy(
                            profileContent = profileText,
                            currentStep = PROFILE_BUILDER_STEP_REVIEW,
                        )
                    }
                } else {
                    // ENC-1185: complete-but-no-profile records one surface
                    // EXPECTED outcome unless the progress-error branch
                    // already recorded this attempt.
                    analysisFailureRecorder.runOnce {
                        errorHandler.handleSettingsFailure(
                            operationName = "profile.analysis.complete",
                            userMessage = "Analysis completed but no profile was generated. Please try again.",
                            cause = IllegalStateException("profile_analysis_no_profile"),
                            devMessage = "profile_analysis_no_profile",
                        )
                    }
                    _uiState.update {
                        it.copy(
                            isAnalysisComplete = false,
                            analysisError = "Analysis completed but no profile was generated. Please try again.",
                        )
                    }
                }
            }
        }

        fun onProfileContentEdited(content: String) {
            _uiState.update { it.copy(profileContent = content) }
        }

        fun saveProfile() {
            val state = _uiState.value
            val content = state.profileContent.trim()
            if (content.isBlank()) return
            _uiState.update { it.copy(isSaving = true) }
            viewModelScope.launch {
                try {
                    savePsychProfile(content)
                    _uiState.update { it.copy(isSaving = false, saved = true) }
                    // Purge raw corpus data in the background — does not block navigation
                    launch { suspendRunCatching { clearProfileCorpus(state.corpusRunId) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorHandler.handleSettingsFailure(
                        operationName = "profile.save",
                        userMessage = "Save failed",
                        cause = e,
                        devMessage = "profile_save_failed",
                    )
                    _uiState.update { it.copy(isSaving = false, errorMessage = "Save failed") }
                }
            }
        }

        override fun onCleared() {
            super.onCleared()
            val state = _uiState.value
            if (!state.saved) {
                // Purge transient data if flow was cancelled or abandoned before saving
                applicationScope.launch(Dispatchers.IO) {
                    suspendRunCatching { clearProfileCorpus(state.corpusRunId) }
                }
            }
        }
    }

/**
 * ENC-1185: once-per-attempt gate for surface analysis failure outcomes.
 * [runOnce] executes its block only for the first failure signal of an
 * attempt, so the progress-error and complete-without-profile signals
 * cannot double-record one attempt; [reset] re-arms it per attempt
 * ([ProfileBuilderViewModel.startAnalysis]). Kept outside the ViewModel:
 * complexity suppression on a ViewModel is allowlist-only (ENC-897).
 */
private class ProfileAnalysisFailureRecorder {
    private var recorded = false

    fun reset() {
        recorded = false
    }

    fun runOnce(record: () -> Unit): Boolean {
        if (recorded) return false
        recorded = true
        record()
        return true
    }
}

/**
 * Internal mutable state for [ProfileBuilderViewModel]: every
 * [ProfileBuilderUiState] field except `configuredModels`, which is derived
 * from the configurations flow in the single public `uiState` pipeline and
 * is never written here.
 */
private data class ProfileBuilderInternalState(
    val currentStep: Int = 0,
    val selectedConfigId: String? = null,
    val selectedFileUris: List<String> = emptyList(),
    val selectedFileNames: List<String> = emptyList(),
    val isPreparingCorpus: Boolean = false,
    val costEstimate: ProfileCostEstimateUi? = null,
    val corpusRunId: String =
        java.util.UUID
            .randomUUID()
            .toString(),
    val analysisWorkId: String? = null,
    val currentPass: Int = 0,
    val currentPassName: String? = null,
    val totalPasses: Int = 4,
    val isAnalysisRunning: Boolean = false,
    val isAnalysisComplete: Boolean = false,
    val analysisError: String? = null,
    val profileContent: String = "",
    val isSaving: Boolean = false,
    val saved: Boolean = false,
    val errorMessage: String? = null,
) {
    fun toUiState(configuredModels: List<ConfiguredModelUi>): ProfileBuilderUiState =
        ProfileBuilderUiState(
            currentStep = currentStep,
            configuredModels = configuredModels,
            selectedConfigId = selectedConfigId,
            selectedFileUris = selectedFileUris,
            selectedFileNames = selectedFileNames,
            isPreparingCorpus = isPreparingCorpus,
            costEstimate = costEstimate,
            corpusRunId = corpusRunId,
            analysisWorkId = analysisWorkId,
            currentPass = currentPass,
            currentPassName = currentPassName,
            totalPasses = totalPasses,
            isAnalysisRunning = isAnalysisRunning,
            isAnalysisComplete = isAnalysisComplete,
            analysisError = analysisError,
            profileContent = profileContent,
            isSaving = isSaving,
            saved = saved,
            errorMessage = errorMessage,
        )
}
