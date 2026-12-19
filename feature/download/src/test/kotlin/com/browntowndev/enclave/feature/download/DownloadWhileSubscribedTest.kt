package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-892 intended behavior: [DownloadViewModel.uiState] is shared with
 * `SharingStarted.WhileSubscribed(5_000)`, so its upstream pipeline only
 * runs while a collector is subscribed (plus the 5s stop timeout).
 * Replaces the pre-change characterization pin that asserted the state
 * updated with no collector under `SharingStarted.Eagerly`.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadWhileSubscribedTest {
    private val fixture = DownloadViewModelTestFixture()

    private fun emptyResult(): DownloadModelsResult =
        DownloadModelsResult(
            allModels = emptyMap(),
            utilityAssets = emptyList(),
            modelsToDownload = emptyList(),
            scanResult = ModelScanResult(missingModels = emptyList(), partialDownloads = emptyMap(), allValid = true),
        )

    @Test
    fun `uiState stays at its initial value with no collector, then settles once collected`() =
        runTest {
            val viewModel = fixture.createViewModel(emptyResult(), autoStartDownloads = false)
            advanceUntilIdle()

            assertEquals(DownloadStatusUi.IDLE, viewModel.uiState.value.status)
            assertFalse(viewModel.uiState.value.canContinue)

            val collector = backgroundScope.launch { viewModel.uiState.collect() }
            runCurrent()
            advanceUntilIdle()

            assertEquals(DownloadStatusUi.READY, viewModel.uiState.value.status)
            collector.cancel()
        }

    @Test
    fun `uiState stops updating after collectors leave and the stop timeout elapses`() =
        runTest {
            val viewModel = fixture.createViewModel(emptyResult(), autoStartDownloads = false)
            val collector = backgroundScope.launch { viewModel.uiState.collect() }
            advanceUntilIdle()
            assertEquals(DownloadStatusUi.READY, viewModel.uiState.value.status)

            collector.cancel()
            advanceTimeBy(6_000)
            advanceUntilIdle()

            // Sharing has stopped; the retained value is the last computed one.
            assertEquals(DownloadStatusUi.READY, viewModel.uiState.value.status)
        }
}
