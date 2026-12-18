package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.profile.ProfileAnalysisPort
import com.browntowndev.enclave.application.port.profile.ProfileExportIngestionPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.MemoriesPort
import com.browntowndev.enclave.application.usecase.profile.ClearProfileCorpusUseCase
import com.browntowndev.enclave.application.usecase.profile.GetLatestProfileSynthesisUseCase
import com.browntowndev.enclave.application.usecase.profile.ObserveApiModelConfigurationsUseCase
import com.browntowndev.enclave.application.usecase.profile.ObserveProfileAnalysisProgressUseCase
import com.browntowndev.enclave.application.usecase.profile.PrepareProfileCorpusUseCase
import com.browntowndev.enclave.application.usecase.profile.SavePsychProfileUseCase
import com.browntowndev.enclave.application.usecase.profile.StartProfileAnalysisUseCase
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeMemoriesPort
import com.browntowndev.enclave.core.testing.FakeProfileAnalysisPort
import com.browntowndev.enclave.core.testing.FakeProfileExportIngestionPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.profile.ProfileAnalysisProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    private val apiModelRepository: ApiModelPort = FakeApiModelPort()
    private val ingestionPort: ProfileExportIngestionPort = FakeProfileExportIngestionPort()
    private val analysisPort: ProfileAnalysisPort = FakeProfileAnalysisPort()
    private val memoriesRepository: MemoriesPort = FakeMemoriesPort()
    private val errorHandler = FakeViewModelErrorHandler()

    private val fakeApiModel get() = apiModelRepository as FakeApiModelPort
    private val fakeAnalysis get() = analysisPort as FakeProfileAnalysisPort

    private lateinit var viewModel: ProfileBuilderViewModel

    @BeforeEach
    fun setup() {
        viewModel =
            ProfileBuilderViewModel(
                observeApiModelConfigurations = ObserveApiModelConfigurationsUseCase(apiModelRepository),
                clearProfileCorpus = ClearProfileCorpusUseCase(ingestionPort),
                prepareProfileCorpus = PrepareProfileCorpusUseCase(analysisPort),
                startProfileAnalysis = StartProfileAnalysisUseCase(analysisPort),
                observeProfileAnalysisProgress = ObserveProfileAnalysisProgressUseCase(analysisPort),
                getLatestProfileSynthesis = GetLatestProfileSynthesisUseCase(analysisPort),
                savePsychProfile = SavePsychProfileUseCase(memoriesRepository),
                errorHandler = errorHandler,
                applicationScope = CoroutineScope(Dispatchers.IO),
            )
    }

    private fun config(id: String) =
        ApiModelConfiguration(
            id = ApiModelConfigurationId(id),
            apiCredentialsId = ApiCredentialsId("cred-1"),
            modelId = "gpt-$id",
            displayName = "Config $id",
        )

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
