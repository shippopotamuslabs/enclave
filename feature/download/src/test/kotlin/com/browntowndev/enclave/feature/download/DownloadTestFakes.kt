package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.application.port.download.DownloadProgressParserPort
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.download.ObserveOptionalPackDecisionsUseCase
import com.browntowndev.enclave.application.usecase.download.ParseDownloadProgressUseCase
import com.browntowndev.enclave.application.usecase.download.SetOptionalPackDecisionUseCase
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.download.FakeDownloadWorkObserverPort
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.download.FileProgress
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent

/**
 * Keeps [DownloadViewModel.uiState] subscribed for the duration of a test
 * (ENC-892: `uiState` is shared with `WhileSubscribed(5_000)`, so it only
 * computes while collected).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
fun kotlinx.coroutines.test.TestScope.collectDownloadUiState(viewModel: DownloadViewModel) {
    backgroundScope.launch { viewModel.uiState.collect() }
    runCurrent()
}

/** Recording [ViewModelErrorHandler] fake for the download test suites: the canonical :core:support:testing fake. */
typealias FakeViewModelErrorHandler = com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler

/** Recording [DownloadPlanRefresher] for the download test suites (ENC-28). */
class RecordingDownloadPlanRefresher : DownloadPlanRefresher {
    var refreshCount = 0
        private set

    override suspend fun refresh() {
        refreshCount++
    }
}

/**
 * Shared scaffolding for [DownloadViewModel] test suites (ENC-895): holds the
 * fakes every suite wires the same way and builds the ViewModel from them, so
 * suites share one construction instead of copy-pasting it.
 */
class DownloadViewModelTestFixture {
    val orchestrator = FakeModelDownloadOrchestrator()
    val decisionPort = FakeOptionalPackDecisionPort()
    val errorHandler = FakeViewModelErrorHandler()
    val workObserver = FakeDownloadWorkObserverPort()
    var scriptedUpdate: DownloadProgressUpdate? = null

    fun createViewModel(
        modelsResult: DownloadModelsResult,
        autoStartDownloads: Boolean = true,
        initialErrorMessage: String? = null,
        refreshDownloadPlan: DownloadPlanRefresher? = null,
    ): DownloadViewModel =
        DownloadViewModel(
            orchestratorDeps =
                DownloadOrchestratorDeps(
                    modelDownloadOrchestrator = orchestrator,
                    observeDownloadWork = ObserveDownloadWorkUseCase(workObserver),
                    parseDownloadProgress =
                        ParseDownloadProgressUseCase(
                            object : DownloadProgressParserPort {
                                override suspend fun parseProgress(currentDownloads: List<FileProgress>): DownloadProgressUpdate? =
                                    scriptedUpdate
                            },
                        ),
                ),
            optionalPackDeps =
                DownloadOptionalPackDeps(
                    observeOptionalPackDecisions = ObserveOptionalPackDecisionsUseCase(decisionPort),
                    setOptionalPackDecision = SetOptionalPackDecisionUseCase(decisionPort),
                    errorHandler = errorHandler,
                    loggingPort = FakeLoggingPort(),
                ),
            modelsResult = modelsResult,
            initialErrorMessage = initialErrorMessage,
            autoStartDownloads = autoStartDownloads,
            refreshDownloadPlan = refreshDownloadPlan,
        )
}

/** Shared empty download result used by the download ViewModel suites. */
fun emptyResult(): DownloadModelsResult =
    DownloadModelsResult(
        allModels = emptyMap(),
        utilityAssets = emptyList(),
        modelsToDownload = emptyList(),
        scanResult = ModelScanResult(missingModels = emptyList(), partialDownloads = emptyMap(), allValid = true),
    )
