package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadViewModelActionsTest {
    private val orchestrator = FakeModelDownloadOrchestrator()
    private val refreshDownloadPlan = RecordingDownloadPlanRefresher()
    private val errorHandler = FakeViewModelErrorHandler()
    private val downloadStateFlow = orchestrator.downloadStateFlow

    private val testMetadata =
        LocalModelMetadata(
            id = LocalModelId("model-1"),
            huggingFaceModelName = "test/model",
            remoteFileName = "model.bin",
            localFileName = "model.bin",
            sha256 = "abc123",
            sizeInBytes = 1_000_000L,
            modelFileFormat = ModelFileFormat.GGUF,
            requirement = CatalogAssetRequirement.ESSENTIAL,
        )

    private val testModelAsset =
        LocalModelAsset(
            metadata = testMetadata,
            configurations = emptyList(),
        )

    private val testModelsResult =
        DownloadModelsResult(
            allModels = emptyMap(),
            modelsToDownload = listOf(testModelAsset),
            scanResult =
                ModelScanResult(
                    missingModels = listOf(testModelAsset),
                    partialDownloads = emptyMap(),
                    allValid = false,
                ),
        )

    private val optionalPackDecisionPort = FakeOptionalPackDecisionPort()

    private fun createViewModel(
        modelsResult: DownloadModelsResult = testModelsResult,
        initialErrorMessage: String? = null,
        autoStartDownloads: Boolean = false,
        refreshPlan: DownloadPlanRefresher? = refreshDownloadPlan,
    ): DownloadViewModel =
        DownloadViewModel(
            orchestratorDeps = DownloadOrchestratorDeps(
            modelDownloadOrchestrator = orchestrator,
            observeDownloadWork =
                com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase(
                    com.browntowndev.enclave.core.testing.download
                        .FakeDownloadWorkObserverPort(),
                ),
            parseDownloadProgress =
                com.browntowndev.enclave.application.usecase.download.ParseDownloadProgressUseCase(
                    object : com.browntowndev.enclave.application.port.download.DownloadProgressParserPort {
                        override suspend fun parseProgress(currentDownloads: List<com.browntowndev.enclave.domain.model.download.FileProgress>) =
                            null
                    },
                ),
            ),
            optionalPackDeps = DownloadOptionalPackDeps(
            observeOptionalPackDecisions =
                com.browntowndev.enclave.application.usecase.download
                    .ObserveOptionalPackDecisionsUseCase(optionalPackDecisionPort),
            setOptionalPackDecision =
                com.browntowndev.enclave.application.usecase.download
                    .SetOptionalPackDecisionUseCase(optionalPackDecisionPort),
            errorHandler = errorHandler,
            loggingPort = FakeLoggingPort(),
            ),
            modelsResult = modelsResult,
            initialErrorMessage = initialErrorMessage,
            autoStartDownloads = autoStartDownloads,
            refreshDownloadPlan = refreshPlan,
        )

    @Test
    fun `startDownloads calls orchestrator with modelsResult`() =
        runTest {
            val viewModel = createViewModel(autoStartDownloads = false)
            advanceUntilIdle()

            viewModel.startDownloads()
            advanceUntilIdle()

            assertEquals(listOf(testModelsResult to true), orchestrator.startCalls)
        }

    @Test
    fun `startDownloads skips duplicate calls`() =
        runTest {
            val viewModel = createViewModel(autoStartDownloads = false)
            advanceUntilIdle()

            viewModel.startDownloads()
            viewModel.startDownloads()
            advanceUntilIdle()

            assertEquals(listOf(testModelsResult to true), orchestrator.startCalls)
        }

    @Test
    fun `pauseDownloads calls orchestrator and resets downloadsStarted`() =
        runTest {
            val viewModel = createViewModel(autoStartDownloads = false)
            advanceUntilIdle()

            viewModel.startDownloads()
            advanceUntilIdle()

            viewModel.pauseDownloads()

            assertEquals(1, orchestrator.pauseCount)

            // The reset of the downloadsStarted guard is observable: starting
            // again after a pause must reach the orchestrator a second time.
            viewModel.startDownloads()
            advanceUntilIdle()
            assertEquals(2, orchestrator.startCalls.size)
        }

    @Test
    fun `resumeDownloads calls orchestrator`() =
        runTest {
            val viewModel = createViewModel(autoStartDownloads = false)
            advanceUntilIdle()

            viewModel.resumeDownloads()
            advanceUntilIdle()

            assertEquals(1, orchestrator.resumeCount)
        }

    @Test
    fun `cancelDownloads calls orchestrator`() =
        runTest {
            val viewModel = createViewModel(autoStartDownloads = false)
            advanceUntilIdle()

            viewModel.cancelDownloads()
            advanceUntilIdle()

            assertEquals(1, orchestrator.cancelCount)
        }

    @Test
    fun `retryFailed refreshes catalog then calls orchestrator and resets downloadsStarted`() =
        runTest {
            val viewModel = createViewModel(autoStartDownloads = false)
            advanceUntilIdle()

            viewModel.startDownloads()
            advanceUntilIdle()

            viewModel.retryFailed()
            advanceUntilIdle()

            assertEquals(1, refreshDownloadPlan.refreshCount)
            assertEquals(1, orchestrator.pauseCount)
            assertEquals(1, orchestrator.retryCount)

            // retryFailed resets the downloadsStarted guard (its name's claim):
            // a later start must reach the orchestrator again.
            viewModel.startDownloads()
            advanceUntilIdle()
            assertEquals(2, orchestrator.startCalls.size)
        }

    @Test
    fun `downloadOnMobileData sets wifiOnly to false and calls orchestrator`() =
        runTest {
            val viewModel = createViewModel(autoStartDownloads = false)
            collectDownloadUiState(viewModel)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.wifiOnly)

            viewModel.downloadOnMobileData()
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.wifiOnly)
            assertEquals(1, orchestrator.downloadOnMobileDataCount)
        }

    @Test
    fun `setWifiOnly updates wifiOnly state`() =
        runTest {
            val viewModel = createViewModel(autoStartDownloads = false)
            collectDownloadUiState(viewModel)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.wifiOnly)

            viewModel.setWifiOnly(false)
            assertEquals(false, viewModel.uiState.value.wifiOnly)

            viewModel.setWifiOnly(true)
            assertEquals(true, viewModel.uiState.value.wifiOnly)
        }

    @Test
    fun `initial error message sets error on orchestrator`() =
        runTest {
            val viewModel =
                createViewModel(
                    initialErrorMessage = "Initialization failed",
                    autoStartDownloads = false,
                )
            advanceUntilIdle()

            assertEquals(listOf("Initialization failed"), orchestrator.setErrorCalls)
            assertEquals(1, errorHandler.handledRequests.size)
            val request = errorHandler.handledRequests.single()
            assertEquals("model.download.init", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("App initialization failed", request.devMessage)
            assertEquals("Initialization failed", request.userMessage)
        }

    @Test
    fun `autoStartDownloads triggers startDownloads when models present`() =
        runTest {
            val viewModel = createViewModel(autoStartDownloads = true)
            advanceUntilIdle()

            assertEquals(listOf(testModelsResult to true), orchestrator.startCalls)
        }

    @Test
    fun `autoStartDownloads does not trigger when no models to download`() =
        runTest {
            val emptyResult =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    modelsToDownload = emptyList(),
                    scanResult =
                        ModelScanResult(
                            missingModels = emptyList(),
                            partialDownloads = emptyMap(),
                            allValid = true,
                        ),
                )
            val viewModel =
                createViewModel(
                    modelsResult = emptyResult,
                    autoStartDownloads = true,
                )
            advanceUntilIdle()

            assertTrue(orchestrator.startCalls.isEmpty())
        }

    @Test
    fun `checkModels starts downloads when models are missing`() =
        runTest {
            val viewModel = createViewModel(autoStartDownloads = false)
            advanceUntilIdle()

            viewModel.checkModels()
            advanceUntilIdle()

            assertEquals(listOf(testModelsResult to true), orchestrator.startCalls)
        }

    @Test
    fun `downloadState reflects orchestrator state`() =
        runTest {
            val viewModel = createViewModel(autoStartDownloads = false)
            collectDownloadUiState(viewModel)
            advanceUntilIdle()

            assertEquals(DownloadStatusUi.IDLE, viewModel.uiState.value.status)

            downloadStateFlow.value =
                downloadStateFlow.value.copy(
                    status = DownloadStatus.DOWNLOADING,
                    overallProgress = 0.5f,
                )
            advanceUntilIdle()

            assertEquals(DownloadStatusUi.DOWNLOADING, viewModel.uiState.value.status)
            assertEquals(0.5f, viewModel.uiState.value.overallProgress)
        }

    @Test
    fun `fileProgressList maps FileProgress to UiModel with display names`() =
        runTest {
            val fileProgress =
                FileProgress(
                    filename = "model.bin",
                    sha256 = "abc123",
                    bytesDownloaded = 500,
                    totalBytes = 1000,
                    status = FileStatus.DOWNLOADING,
                    modelTypes = listOf(ModelType.DEFAULT),
                )
            downloadStateFlow.value =
                downloadStateFlow.value.copy(
                    currentDownloads = listOf(fileProgress),
                )

            val viewModel = createViewModel(autoStartDownloads = false)
            collectDownloadUiState(viewModel)
            advanceUntilIdle()

            assertEquals(1, viewModel.uiState.value.files.size)
            assertEquals(
                "Default",
                viewModel.uiState.value.files[0]
                    .displayName,
            )
            assertEquals(
                0.5f,
                viewModel.uiState.value.files[0]
                    .progress,
            )
        }

    @Test
    fun `pending download check runs when app is foregrounded`() =
        runTest {
            val viewModel = createViewModel(autoStartDownloads = false)
            advanceUntilIdle()

            // Scheduled while backgrounded: the check is deferred, nothing starts.
            viewModel.schedulePendingDownloadCheck()
            advanceUntilIdle()
            assertTrue(orchestrator.startCalls.isEmpty())

            viewModel.onAppBackgrounded()
            advanceUntilIdle()
            assertTrue(orchestrator.startCalls.isEmpty())

            // Foregrounding consumes the pending check and starts downloads.
            viewModel.onAppForegrounded()
            advanceUntilIdle()
            assertEquals(listOf(testModelsResult to true), orchestrator.startCalls)
        }
}
