package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.profile.ProfileAnalysisProgress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-895 characterization pins for [ProfileBuilderViewModel]'s two manual
 * flow-mirroring sites (configured-models collect and analysis-progress
 * collect), written before converting them to derived pipelines.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
@Tag("characterization")
class ProfileBuilderFlowCharacterizationTest {
    private val fixture = ProfileBuilderTestFixture()
    private val fakeApiModel get() = fixture.apiModelRepository
    private val fakeAnalysis get() = fixture.analysisPort

    private lateinit var viewModel: ProfileBuilderViewModel

    @BeforeEach
    fun setup() {
        viewModel = fixture.createViewModel()
    }

    private fun config(id: String) = fixture.config(id)

    @Test
    fun `configured models start empty, appear on emission, and latest emission replaces the list`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
            advanceUntilIdle()
            assertEquals(emptyList<ConfiguredModelUi>(), viewModel.uiState.value.configuredModels)

            fakeApiModel.seedConfigurations(listOf(config("config-1")))
            advanceUntilIdle()
            assertEquals(listOf(config("config-1").toUi()), viewModel.uiState.value.configuredModels)

            // Rapid successive emissions settle on the latest list (no accumulation).
            fakeApiModel.seedConfigurations(listOf(config("config-1"), config("config-2")))
            fakeApiModel.seedConfigurations(listOf(config("config-2")))
            advanceUntilIdle()
            assertEquals(listOf(config("config-2").toUi()), viewModel.uiState.value.configuredModels)
        }

    @Test
    fun `analysis progress is not observed before startAnalysis and its initial emission is applied on start`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
            advanceUntilIdle()

            // The progress flow already holds a running emission, but nothing
            // subscribes to it until an analysis is started.
            assertTrue(fakeAnalysis.observeProgressCalls.isEmpty())
            assertFalse(viewModel.uiState.value.isAnalysisRunning)

            viewModel.onModelSelected("config-abc")
            viewModel.startAnalysis()
            advanceUntilIdle()

            assertEquals(listOf(viewModel.uiState.value.corpusRunId), fakeAnalysis.observeProgressCalls)
            // The fake's initial progress (pass 0 of 4, running) is mirrored.
            assertTrue(viewModel.uiState.value.isAnalysisRunning)
            assertEquals(0, viewModel.uiState.value.currentPass)
            assertEquals(4, viewModel.uiState.value.totalPasses)
        }

    @Test
    fun `progress error emission is mirrored into analysisError and clears the running flag`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
            viewModel.onModelSelected("config-abc")
            viewModel.startAnalysis()
            advanceUntilIdle()

            fakeAnalysis.progressFlow.value =
                ProfileAnalysisProgress(
                    currentPass = 1,
                    totalPasses = 4,
                    isRunning = false,
                    isComplete = false,
                    error = "pass failed",
                )
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertEquals("pass failed", state.analysisError)
            assertFalse(state.isAnalysisRunning)
            assertFalse(state.isAnalysisComplete)
            assertNull(state.profileContent.takeIf { it.isNotEmpty() })
        }
}
