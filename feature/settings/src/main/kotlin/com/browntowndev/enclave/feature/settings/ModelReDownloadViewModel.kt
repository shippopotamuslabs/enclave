package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelPackUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelUseCase
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelErrorRequest
import com.browntowndev.enclave.domain.model.download.DownloadWorkLifecycle
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.download.DownloadWorkSnapshot
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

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

        fun reDownloadModel(modelId: String) {
            viewModelScope.launch {
                _uiState.update { it.copy(modelStates = it.modelStates + (modelId to ReDownloadProgressUi.Preparing)) }

                reDownloadModelUseCase(LocalModelId(modelId))
                    .onSuccess {
                        observeDownloadProgress(modelId)
                    }.onFailure { error ->
                        errorHandler.handleError(
                            ViewModelErrorRequest(
                                operationName = "settings.redownload.model",
                                classification = FailureClassification.EXPECTED,
                                userMessage = "",
                                cause = error,
                                devMessage = error.message,
                            ),
                        )
                        _uiState.update {
                            it.copy(
                                modelStates =
                                    it.modelStates + (modelId to ReDownloadProgressUi.Failed("Download failed")),
                            )
                        }
                        delay(FAILURE_DELAY_MS)
                        _uiState.update { it.copy(modelStates = it.modelStates - modelId) }
                    }
            }
        }

        fun reDownloadPack(packId: String) {
            viewModelScope.launch {
                _uiState.update { it.copy(packStates = it.packStates + (packId to ReDownloadProgressUi.Preparing)) }

                reDownloadModelPackUseCase(packId)
                    .onSuccess { scheduled ->
                        if (scheduled.isEmpty()) {
                            _uiState.update { it.copy(packStates = it.packStates - packId) }
                        } else {
                            observePackDownloadProgress(packId)
                        }
                    }.onFailure { error ->
                        errorHandler.handleError(
                            ViewModelErrorRequest(
                                operationName = "settings.redownload.pack",
                                classification = FailureClassification.EXPECTED,
                                userMessage = "",
                                cause = error,
                                devMessage = error.message,
                            ),
                        )
                        _uiState.update {
                            it.copy(packStates = it.packStates + (packId to ReDownloadProgressUi.Failed("Download failed")))
                        }
                        delay(FAILURE_DELAY_MS)
                        _uiState.update { it.copy(packStates = it.packStates - packId) }
                    }
            }
        }

        private fun observePackDownloadProgress(packId: String) {
            viewModelScope.launch {
                var awaitingFinalizer = false
                observeDownloadWorkUseCase()
                    .takeWhile { workInfo ->
                        if (workInfo == null) {
                            if (awaitingFinalizer) {
                                markPackComplete(packId)
                            } else {
                                _uiState.update { it.copy(packStates = it.packStates - packId) }
                            }
                            return@takeWhile false
                        }

                        when {
                            workInfo.isTerminalSuccess -> {
                                markPackComplete(packId)
                                return@takeWhile false
                            }
                            workInfo.isTerminalFailure -> {
                                markPackFailed(packId)
                                return@takeWhile false
                            }
                            workInfo.isIntermediateDownloadSuccess -> {
                                awaitingFinalizer = true
                                updatePackFinalizing(workInfo, packId)
                            }
                            workInfo.isFinalizing -> {
                                awaitingFinalizer = true
                                updatePackFinalizing(workInfo, packId)
                            }
                            workInfo.lifecycle == DownloadWorkLifecycle.RUNNING ||
                                workInfo.lifecycle == DownloadWorkLifecycle.ENQUEUED ||
                                workInfo.lifecycle == DownloadWorkLifecycle.BLOCKED -> {
                                updatePackDownloading(workInfo, packId)
                            }
                        }
                        true
                    }.collect()
            }
        }

        private fun observeDownloadProgress(modelId: String) {
            viewModelScope.launch {
                var awaitingFinalizer = false
                observeDownloadWorkUseCase()
                    .takeWhile { workInfo ->
                        if (workInfo == null) {
                            if (awaitingFinalizer) {
                                markModelComplete(modelId)
                            } else {
                                _uiState.update { it.copy(modelStates = it.modelStates - modelId) }
                            }
                            return@takeWhile false
                        }

                        when {
                            workInfo.isTerminalSuccess -> {
                                markModelComplete(modelId)
                                return@takeWhile false
                            }
                            workInfo.isTerminalFailure -> {
                                markModelFailed(modelId)
                                return@takeWhile false
                            }
                            workInfo.isIntermediateDownloadSuccess ||
                                workInfo.isFinalizing -> {
                                awaitingFinalizer = true
                                val extractProgress = workInfo.postProcessProgress
                                _uiState.update {
                                    it.copy(modelStates = it.modelStates + (modelId to ReDownloadProgressUi.Finalizing(extractProgress)))
                                }
                            }
                            workInfo.totalBytes > 0 -> {
                                val progress = workInfo.downloadedBytes.toFloat() / workInfo.totalBytes.toFloat()
                                _uiState.update {
                                    it.copy(modelStates = it.modelStates + (modelId to ReDownloadProgressUi.Downloading(progress)))
                                }
                            }
                        }
                        true
                    }.collect()
            }
        }

        private suspend fun markPackComplete(packId: String) {
            _uiState.update { it.copy(packStates = it.packStates + (packId to ReDownloadProgressUi.Complete)) }
            delay(SUCCESS_DELAY_MS)
            _uiState.update { it.copy(packStates = it.packStates - packId) }
        }

        private suspend fun markPackFailed(packId: String) {
            _uiState.update { it.copy(packStates = it.packStates + (packId to ReDownloadProgressUi.Failed("Download failed"))) }
            delay(FAILURE_DELAY_MS)
            _uiState.update { it.copy(packStates = it.packStates - packId) }
        }

        private suspend fun markModelComplete(modelId: String) {
            _uiState.update { it.copy(modelStates = it.modelStates + (modelId to ReDownloadProgressUi.Complete)) }
            delay(SUCCESS_DELAY_MS)
            _uiState.update { it.copy(modelStates = it.modelStates - modelId) }
        }

        private suspend fun markModelFailed(modelId: String) {
            _uiState.update {
                it.copy(modelStates = it.modelStates + (modelId to ReDownloadProgressUi.Failed("Download failed")))
            }
            delay(FAILURE_DELAY_MS)
            _uiState.update { it.copy(modelStates = it.modelStates - modelId) }
        }

        private fun updatePackDownloading(
            workInfo: DownloadWorkSnapshot,
            packId: String,
        ) {
            val aggregate = workInfo.aggregateProgress ?: return
            _uiState.update { it.copy(packStates = it.packStates + (packId to ReDownloadProgressUi.Downloading(aggregate))) }
        }

        private fun updatePackFinalizing(
            workInfo: DownloadWorkSnapshot,
            packId: String,
        ) {
            val extractProgress = workInfo.postProcessProgress
            _uiState.update { it.copy(packStates = it.packStates + (packId to ReDownloadProgressUi.Finalizing(extractProgress))) }
        }
    }
