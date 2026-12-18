package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.application.port.download.DownloadProgressParserPort
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.download.ObserveOptionalPackDecisionsUseCase
import com.browntowndev.enclave.application.usecase.download.ParseDownloadProgressUseCase
import com.browntowndev.enclave.application.usecase.download.SetOptionalPackDecisionUseCase
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.download.FakeDownloadWorkObserverPort
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.DownloadState
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-895 characterization pins for [DownloadViewModel]'s manual collects
 * (orchestrator-state forwarding, work-progress forwarding) and for
 * [OptionalPackBatchCoordinator.optionalPacks]' manual mirroring into a
 * StateFlow, written before converting them to derived pipelines.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
@Tag("characterization")
class DownloadFlowCharacterizationTest {
    private val orchestrator = FakeModelDownloadOrchestrator()
    private val decisionPort = FakeOptionalPackDecisionPort()
    private val errorHandler = FakeViewModelErrorHandler()
    private val workObserver = FakeDownloadWorkObserverPort()
    private var scriptedUpdate: DownloadProgressUpdate? = null

    private fun createViewModel(modelsResult: DownloadModelsResult): DownloadViewModel =
        DownloadViewModel(
            modelDownloadOrchestrator = orchestrator,
            observeDownloadWork = ObserveDownloadWorkUseCase(workObserver),
            parseDownloadProgress =
                ParseDownloadProgressUseCase(
                    object : DownloadProgressParserPort {
                        override suspend fun parseProgress(currentDownloads: List<FileProgress>): DownloadProgressUpdate? =
                            scriptedUpdate
                    },
                ),
            observeOptionalPackDecisions = ObserveOptionalPackDecisionsUseCase(decisionPort),
            setOptionalPackDecision = SetOptionalPackDecisionUseCase(decisionPort),
            errorHandler = errorHandler,
            loggingPort = FakeLoggingPort(),
            modelsResult = modelsResult,
            initialErrorMessage = null,
            autoStartDownloads = false,
        )

    private fun optionalSdxlAsset(): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("sdxl-qnn"),
                    displayName = "Stable Diffusion XL (NPU)",
                    huggingFaceModelName = "xororz/sdxl-qnn",
                    remoteFileName = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                    localFileName = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                    sha256 = "sdxl-zip-sha",
                    sizeInBytes = 3_504_486_107L,
                    modelFileFormat = ModelFileFormat.BIN,
                    utilityType = UtilityType.SDXL_QNN_PACK,
                    requirement = CatalogAssetRequirement.OPTIONAL,
                ),
            configurations = emptyList(),
        )

    private fun optionalOnlyResult(): DownloadModelsResult {
        val sdxl = optionalSdxlAsset()
        return DownloadModelsResult(
            allModels = emptyMap(),
            utilityAssets = listOf(sdxl),
            modelsToDownload = listOf(sdxl),
            scanResult = ModelScanResult(missingModels = listOf(sdxl), partialDownloads = emptyMap(), allValid = false),
        )
    }

    @Test
    fun `optional packs are derived from runtime state and decisions, starting with the planned pack idle`() =
        runTest {
            val viewModel = createViewModel(optionalOnlyResult())
            advanceUntilIdle()

            val packs = viewModel.uiState.value.optionalPacks
            assertEquals(listOf(LocalImagePackIds.SDXL), packs.map { it.packId })
            assertEquals(OptionalPackStatusUi.IDLE, packs.single().status)
            assertEquals(3_504_486_107L, packs.single().totalBytes)
        }

    @Test
    fun `rapid orchestrator emissions settle on the latest essentials state`() =
        runTest {
            val whisper =
                LocalModelAsset(
                    metadata =
                        LocalModelMetadata(
                            id = LocalModelId("whisper"),
                            displayName = "Speech Recognition",
                            huggingFaceModelName = "ggerganov/whisper.cpp",
                            remoteFileName = "ggml-base.en.bin",
                            localFileName = "ggml-base.en.bin",
                            sha256 = "whisper-sha",
                            sizeInBytes = 147_964_211L,
                            modelFileFormat = ModelFileFormat.BIN,
                            utilityType = UtilityType.WHISPER,
                            requirement = CatalogAssetRequirement.ESSENTIAL,
                        ),
                    configurations = emptyList(),
                )
            val essentialOnly =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = listOf(whisper),
                    modelsToDownload = listOf(whisper),
                    scanResult =
                        ModelScanResult(missingModels = listOf(whisper), partialDownloads = emptyMap(), allValid = false),
                )
            val viewModel = createViewModel(essentialOnly)
            advanceUntilIdle()

            orchestrator.downloadStateFlow.value =
                DownloadState(status = DownloadStatus.DOWNLOADING, overallProgress = 0.25f, modelsTotal = 2, modelsComplete = 0)
            orchestrator.downloadStateFlow.value =
                DownloadState(status = DownloadStatus.DOWNLOADING, overallProgress = 0.75f, modelsTotal = 2, modelsComplete = 1)
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals(DownloadStatusUi.DOWNLOADING, state.status)
            assertEquals(0.75f, state.overallProgress)
            assertEquals(1, state.modelsComplete)
        }

    @Test
    fun `null work snapshots are ignored and never reach the progress parser pipeline`() =
        runTest {
            scriptedUpdate = DownloadProgressUpdate(status = DownloadStatus.DOWNLOADING)
            val viewModel = createViewModel(optionalOnlyResult())
            advanceUntilIdle()

            // The work observer's initial (and only) snapshot is null: the
            // collector must skip it instead of forwarding a progress update.
            assertTrue(orchestrator.progressUpdates.isEmpty())
            assertEquals(DownloadStatusUi.READY, viewModel.uiState.value.status)
        }
}
