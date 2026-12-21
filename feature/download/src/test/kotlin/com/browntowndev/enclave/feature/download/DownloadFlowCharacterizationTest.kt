package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadProgressUpdate
import com.browntowndev.enclave.domain.model.download.DownloadState
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.ModelScanResult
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
    private val fixture = DownloadViewModelTestFixture()
    private val orchestrator get() = fixture.orchestrator
    private var scriptedUpdate: DownloadProgressUpdate?
        get() = fixture.scriptedUpdate
        set(value) {
            fixture.scriptedUpdate = value
        }

    private fun createViewModel(modelsResult: DownloadModelsResult): DownloadViewModel =
        fixture.createViewModel(modelsResult, autoStartDownloads = false)

    private fun optionalOnlyResult(): DownloadModelsResult {
        val sdxl = ModelPackTestFixtures.optionalSdxlAsset()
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
            collectDownloadUiState(viewModel)
            advanceUntilIdle()

            val packs = viewModel.uiState.value.optionalPacks
            assertEquals(listOf(LocalImagePackIds.SDXL), packs.map { it.packId })
            assertEquals(OptionalPackStatusUi.IDLE, packs.single().status)
            assertEquals(3_504_486_107L, packs.single().totalBytes)
        }

    @Test
    fun `rapid orchestrator emissions settle on the latest essentials state`() =
        runTest {
            val whisper = ModelPackTestFixtures.essentialWhisperAsset()
            val essentialOnly =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = listOf(whisper),
                    modelsToDownload = listOf(whisper),
                    scanResult =
                        ModelScanResult(missingModels = listOf(whisper), partialDownloads = emptyMap(), allValid = false),
                )
            val viewModel = createViewModel(essentialOnly)
            collectDownloadUiState(viewModel)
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
            collectDownloadUiState(viewModel)
            advanceUntilIdle()

            // The work observer's initial (and only) snapshot is null: the
            // collector must skip it instead of forwarding a progress update.
            assertTrue(orchestrator.progressUpdates.isEmpty())
            assertEquals(DownloadStatusUi.READY, viewModel.uiState.value.status)
        }
}
