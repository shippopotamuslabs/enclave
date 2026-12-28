package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelPackUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelUseCase
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.DownloadWorkLifecycle
import com.browntowndev.enclave.domain.model.download.DownloadWorkSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private data class ObserveDownloadProgressArgs(
    val key: String,
    val observerJobs: MutableMap<String, Job>,
    val readStates: (ReDownloadUiState) -> Map<String, ReDownloadProgressUi>,
    val updateState: (ReDownloadUiState, String, ReDownloadProgressUi?) -> ReDownloadUiState,
    val progressOf: (DownloadWorkSnapshot) -> Float?,
    val onCleared: (String) -> Unit,
)

@HiltViewModel
class ModelReDownloadViewModel
    @Inject
    constructor(
        private val reDownloadModelUseCase: ReDownloadModelUseCase,
        private val reDownloadModelPackUseCase: ReDownloadModelPackUseCase,
        private val observeDownloadWorkUseCase: ObserveDownloadWorkUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        private companion object {
            const val SUCCESS_DELAY_MS = 2000L
            const val FAILURE_DELAY_MS = 3000L
        }

        private val _uiState = MutableStateFlow(ReDownloadUiState())
        val uiState: StateFlow<ReDownloadUiState> = _uiState.asStateFlow()

        // Synchronous in-flight markers + observer jobs, keyed by model/pack id,
        // so a re-tap or re-observation dedupes instead of enqueueing twice (ENC-911).
        private val activeModelIds = mutableSetOf<String>()
        private val activePackIds = mutableSetOf<String>()
        private val modelObserverJobs = mutableMapOf<String, Job>()
        private val packObserverJobs = mutableMapOf<String, Job>()

        fun reDownloadModel(modelId: String) {
            if (modelId in activeModelIds || _uiState.value.modelStates.containsKey(modelId)) {
                return
            }
            activeModelIds += modelId
            viewModelScope.launch {
                _uiState.update { it.copy(modelStates = it.modelStates + (modelId to ReDownloadProgressUi.Preparing)) }

                reDownloadModelUseCase(LocalModelId(modelId))
                    .onSuccess {
                        observeDownloadProgress(
                            observeDownloadProgressArgs =
                                ObserveDownloadProgressArgs(
                                    key = modelId,
                                    observerJobs = modelObserverJobs,
                                    readStates = { it.modelStates },
                                    updateState = ::withModelState,
                                    progressOf = { workInfo ->
                                        if (workInfo.totalBytes > 0) {
                                            workInfo.downloadedBytes.toFloat() / workInfo.totalBytes.toFloat()
                                        } else {
                                            null
                                        }
                                    },
                                    onCleared = { activeModelIds -= it },
                                ),
                        )
                    }.onFailure { error ->
                        errorHandler.handleExpected(
                            operationName = "settings.redownload.model",
                            userMessage = "",
                            cause = error,
                            errorType = settingsFailureErrorType(error),
                            devMessage = "settings_redownload_model_failed",
                        )
                        _uiState.update {
                            it.copy(
                                modelStates =
                                    it.modelStates + (modelId to ReDownloadProgressUi.Failed("Download failed")),
                            )
                        }
                        delay(FAILURE_DELAY_MS)
                        _uiState.update { it.copy(modelStates = it.modelStates - modelId) }
                        activeModelIds -= modelId
                    }
            }
        }

        fun reDownloadPack(packId: String) {
            if (packId in activePackIds || _uiState.value.packStates.containsKey(packId)) {
                return
            }
            activePackIds += packId
            viewModelScope.launch {
                _uiState.update { it.copy(packStates = it.packStates + (packId to ReDownloadProgressUi.Preparing)) }

                reDownloadModelPackUseCase(packId)
                    .onSuccess { scheduled ->
                        if (scheduled.isEmpty()) {
                            _uiState.update { it.copy(packStates = it.packStates - packId) }
                            activePackIds -= packId
                        } else {
                            observeDownloadProgress(
                                observeDownloadProgressArgs =
                                    ObserveDownloadProgressArgs(
                                        key = packId,
                                        observerJobs = packObserverJobs,
                                        readStates = { it.packStates },
                                        updateState = ::withPackState,
                                        progressOf = { workInfo -> workInfo.aggregateProgress },
                                        onCleared = { activePackIds -= it },
                                    ),
                            )
                        }
                    }.onFailure { error ->
                        errorHandler.handleExpected(
                            operationName = "settings.redownload.pack",
                            userMessage = "",
                            cause = error,
                            errorType = settingsFailureErrorType(error),
                            devMessage = "settings_redownload_pack_failed",
                        )
                        _uiState.update {
                            it.copy(packStates = it.packStates + (packId to ReDownloadProgressUi.Failed("Download failed")))
                        }
                        delay(FAILURE_DELAY_MS)
                        _uiState.update { it.copy(packStates = it.packStates - packId) }
                        activePackIds -= packId
                    }
            }
        }

        /**
         * Single download-progress state machine for packs and standalone models
         * (ENC-911). The only per-target difference is [progressOf] and which
         * state map [updateState] writes. ENQUEUED/BLOCKED keeps a [ReDownloadProgressUi.Queued]
         * marker — never Downloading without live RUNNING work — so re-taps dedupe
         * while the row still offers its download action.
         */
        private class ProgressTracker {
            var awaitingFinalizer: Boolean = false
            var seenLiveWork: Boolean = false
        }

        private fun observeDownloadProgress(observeDownloadProgressArgs: ObserveDownloadProgressArgs) {
            observeDownloadProgressArgs.observerJobs[observeDownloadProgressArgs.key]?.cancel()
            val job =
                viewModelScope.launch {
                    val tracker = ProgressTracker()
                    try {
                        observeDownloadWorkUseCase()
                            .takeWhile { workInfo ->
                                handleProgressSnapshot(
                                    handleProgressSnapshotArgs =
                                        HandleProgressSnapshotArgs(
                                            workInfo = workInfo,
                                            tracker = tracker,
                                            key = observeDownloadProgressArgs.key,
                                            updateState = observeDownloadProgressArgs.updateState,
                                            progressOf = observeDownloadProgressArgs.progressOf,
                                            onCleared = observeDownloadProgressArgs.onCleared,
                                        ),
                                )
                            }.collect()
                        // Flow ended without a terminal snapshot: the download was
                        // interrupted, never leave a stale Downloading entry (ENC-911).
                        if (_uiState.value.let(observeDownloadProgressArgs.readStates).containsKey(observeDownloadProgressArgs.key)) {
                            markTerminal(
                                observeDownloadProgressArgs.key,
                                failedProgress(),
                                FAILURE_DELAY_MS,
                                observeDownloadProgressArgs
                                    .updateState,
                                observeDownloadProgressArgs.onCleared,
                            )
                        }
                    } finally {
                        if (observeDownloadProgressArgs.observerJobs[observeDownloadProgressArgs.key] === currentCoroutineContext()[Job]) {
                            observeDownloadProgressArgs.observerJobs.remove(observeDownloadProgressArgs.key)
                        }
                    }
                }
            observeDownloadProgressArgs.observerJobs[observeDownloadProgressArgs.key] = job
        }

        private data class HandleProgressSnapshotArgs(
            val workInfo: DownloadWorkSnapshot?,
            val tracker: ProgressTracker,
            val key: String,
            val updateState: (ReDownloadUiState, String, ReDownloadProgressUi?) -> ReDownloadUiState,
            val progressOf: (DownloadWorkSnapshot) -> Float?,
            val onCleared: (String) -> Unit,
        )

        private suspend fun handleProgressSnapshot(handleProgressSnapshotArgs: HandleProgressSnapshotArgs): Boolean {
            if (handleProgressSnapshotArgs.workInfo == null) {
                return handleMissingWork(
                    handleProgressSnapshotArgs.tracker,
                    handleProgressSnapshotArgs.key,
                    handleProgressSnapshotArgs
                        .updateState,
                    handleProgressSnapshotArgs.onCleared,
                )
            }
            return when {
                handleProgressSnapshotArgs.workInfo.isTerminalSuccess -> {
                    markTerminal(
                        handleProgressSnapshotArgs.key,
                        ReDownloadProgressUi.Complete,
                        SUCCESS_DELAY_MS,
                        handleProgressSnapshotArgs
                            .updateState,
                        handleProgressSnapshotArgs.onCleared,
                    )
                    false
                }
                isFailedWork(handleProgressSnapshotArgs.workInfo) -> {
                    markTerminal(
                        handleProgressSnapshotArgs.key,
                        failedProgress(),
                        FAILURE_DELAY_MS,
                        handleProgressSnapshotArgs
                            .updateState,
                        handleProgressSnapshotArgs.onCleared,
                    )
                    false
                }
                handleProgressSnapshotArgs.workInfo.isIntermediateDownloadSuccess || handleProgressSnapshotArgs.workInfo.isFinalizing ->
                    handleFinalizing(
                        handleProgressSnapshotArgs,
                        handleProgressSnapshotArgs.workInfo.postProcessProgress,
                    )
                isQueuedWork(handleProgressSnapshotArgs.workInfo) -> handleQueued(handleProgressSnapshotArgs)
                handleProgressSnapshotArgs.workInfo.lifecycle == DownloadWorkLifecycle.RUNNING ->
                    handleRunning(handleProgressSnapshotArgs)
                else -> true
            }
        }

        private fun handleFinalizing(
            handleProgressSnapshotArgs: HandleProgressSnapshotArgs,
            postProcessProgress: Float?,
        ): Boolean {
            handleProgressSnapshotArgs.tracker.awaitingFinalizer = true
            handleProgressSnapshotArgs.tracker.seenLiveWork = true
            _uiState.update {
                handleProgressSnapshotArgs.updateState(
                    it,
                    handleProgressSnapshotArgs.key,
                    ReDownloadProgressUi.Finalizing(postProcessProgress),
                )
            }
            return true
        }

        private fun handleQueued(handleProgressSnapshotArgs: HandleProgressSnapshotArgs): Boolean {
            // Not running yet (e.g. waiting on wifi): keep
            // the queued marker, never render Downloading.
            _uiState.update {
                handleProgressSnapshotArgs.updateState(
                    it,
                    handleProgressSnapshotArgs.key,
                    ReDownloadProgressUi.Queued,
                )
            }
            return true
        }

        private fun handleRunning(handleProgressSnapshotArgs: HandleProgressSnapshotArgs): Boolean {
            handleProgressSnapshotArgs.tracker.seenLiveWork = true
            handleProgressSnapshotArgs.workInfo?.let { workInfo ->
                handleProgressSnapshotArgs.progressOf(workInfo)?.let { progress ->
                    _uiState.update {
                        handleProgressSnapshotArgs.updateState(
                            it,
                            handleProgressSnapshotArgs.key,
                            ReDownloadProgressUi.Downloading(progress),
                        )
                    }
                }
            }
            return true
        }

        private suspend fun handleMissingWork(
            tracker: ProgressTracker,
            key: String,
            updateState: (ReDownloadUiState, String, ReDownloadProgressUi?) -> ReDownloadUiState,
            onCleared: (String) -> Unit,
        ): Boolean {
            // No live work: interrupted unless the finalizer
            // already landed. Before any live work was seen this
            // is the enqueue race, so keep waiting (ENC-911).
            return when {
                tracker.awaitingFinalizer -> {
                    markTerminal(key, ReDownloadProgressUi.Complete, SUCCESS_DELAY_MS, updateState, onCleared)
                    false
                }
                tracker.seenLiveWork -> {
                    markTerminal(key, failedProgress(), FAILURE_DELAY_MS, updateState, onCleared)
                    false
                }
                else -> true
            }
        }

        private suspend fun markTerminal(
            key: String,
            terminal: ReDownloadProgressUi,
            delayMs: Long,
            updateState: (ReDownloadUiState, String, ReDownloadProgressUi?) -> ReDownloadUiState,
            onCleared: (String) -> Unit,
        ) {
            _uiState.update { updateState(it, key, terminal) }
            delay(delayMs)
            _uiState.update { updateState(it, key, null) }
            onCleared(key)
        }
    }
