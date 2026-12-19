package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-892 characterization pins for [DownloadViewModel.uiState]'s sharing
 * strategy, written before replacing `SharingStarted.Eagerly` with
 * `SharingStarted.WhileSubscribed(5_000)`.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
@Tag("characterization")
class DownloadEagerSharingCharacterizationTest {
    private val fixture = DownloadViewModelTestFixture()

    private fun emptyResult(): DownloadModelsResult =
        DownloadModelsResult(
            allModels = emptyMap(),
            utilityAssets = emptyList(),
            modelsToDownload = emptyList(),
            scanResult = ModelScanResult(missingModels = emptyList(), partialDownloads = emptyMap(), allValid = true),
        )

    @Test
    fun `uiState placeholder defaults to wifi only`() =
        runTest {
            // The declared initial value is DownloadUiState(wifiOnly = true);
            // under the Unconfined test main dispatcher the eager pipeline
            // settles inline, so only the wifiOnly default remains observable.
            val viewModel = fixture.createViewModel(emptyResult(), autoStartDownloads = false)

            assertTrue(viewModel.uiState.value.wifiOnly)
        }

    @Test
    fun `uiState updates with no collector because sharing is eager`() =
        runTest {
            val viewModel = fixture.createViewModel(emptyResult(), autoStartDownloads = false)
            advanceUntilIdle()

            // No subscriber exists, yet the derived state has left its initial
            // value: the upstream pipeline runs eagerly.
            assertEquals(DownloadStatusUi.READY, viewModel.uiState.value.status)
            assertTrue(viewModel.uiState.value.canContinue)
        }

    @Test
    fun `uiState reflects orchestrator state while collected`() =
        runTest {
            val viewModel = fixture.createViewModel(emptyResult(), autoStartDownloads = false)
            val collector = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()

            assertEquals(DownloadStatusUi.READY, viewModel.uiState.value.status)
            collector.cancel()
        }

    @Test
    fun `uiState keeps its last value shortly after the last collector leaves`() =
        runTest {
            val viewModel = fixture.createViewModel(emptyResult(), autoStartDownloads = false)
            val collector = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()
            assertEquals(DownloadStatusUi.READY, viewModel.uiState.value.status)

            collector.cancel()
            advanceTimeBy(1_000)
            assertEquals(DownloadStatusUi.READY, viewModel.uiState.value.status)
        }
}
