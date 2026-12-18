package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import com.browntowndev.enclave.domain.model.profile.ProfileAnalysisProgress
import com.browntowndev.enclave.domain.model.profile.ProfileCostEstimate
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.math.BigDecimal

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileBuilderViewModelTest {
    private val apiModelRepository = com.browntowndev.enclave.core.testing.FakeApiModelPort()
    private val ingestionPort = com.browntowndev.enclave.core.testing.FakeProfileExportIngestionPort()
    private val analysisPort = com.browntowndev.enclave.core.testing.FakeProfileAnalysisPort()
    private val memoriesRepository = com.browntowndev.enclave.core.testing.FakeMemoriesPort()
    private val errorHandler = FakeViewModelErrorHandler()

    private val progressFlow = analysisPort.progressFlow

    // ENC-27: recorded invocations replace MockK coVerify; the fakes record them (ENC-28).
    private val startAnalysisCalls get() = analysisPort.startAnalysisCalls
    private val observeProgressCalls get() = analysisPort.observeProgressCalls
    private val insertMemoryCalls get() = memoriesRepository.insertCalls
    private val updateMemoryCalls get() = memoriesRepository.updateCalls
    private val clearAllCalls get() = ingestionPort.clearAllCalls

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
                applicationScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO),
            )
    }

    @Test
    fun `initial state loads configurations`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
            val config =
                ApiModelConfiguration(
                    id = ApiModelConfigurationId("config-1"),
                    apiCredentialsId = ApiCredentialsId("cred-1"),
                    modelId = "gpt-test",
                    displayName = "Test Config",
                )
            apiModelRepository.seedConfigurations(listOf(config))
            advanceUntilIdle()

            assertEquals(listOf(config.toUi()), viewModel.uiState.value.configuredModels)
        }

    @Test
    fun `onProceedFromFiles invokes prepareCorpus and updates estimate`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
            val uris = listOf("file://export.zip")
            val names = listOf("export.zip")
            viewModel.onFilesSelected(uris, names)

            val estimate =
                ProfileCostEstimate(
                    estimatedInputTokens = 50000,
                    estimatedOutputTokens = 3200,
                    estimatedCostUsd = BigDecimal("0.75"),
                    selectedConversationCount = 10,
                    totalConversationCount = 20,
                )
            analysisPort.prepareCorpusResult = estimate

            viewModel.onProceedFromFiles()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isPreparingCorpus)
            assertEquals(estimate.toUi(), state.costEstimate)
            assertEquals(PROFILE_BUILDER_STEP_COST, state.currentStep)
        }

    @Test
    fun `startAnalysis starts analysis and registers observer`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
            val configId = ApiModelConfigurationId("config-abc")
            viewModel.onModelSelected(configId.value)

            viewModel.startAnalysis()
            advanceUntilIdle()

            val runId = viewModel.uiState.value.corpusRunId
            assertEquals(listOf(runId to configId), startAnalysisCalls)
            assertTrue(observeProgressCalls.contains(runId))
            assertTrue(viewModel.uiState.value.isAnalysisRunning)
            assertEquals(PROFILE_BUILDER_STEP_PROGRESS, viewModel.uiState.value.currentStep)
        }

    @Test
    fun `double-start is protected by run guard`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
            val configId = ApiModelConfigurationId("config-abc")
            viewModel.onModelSelected(configId.value)

            // Set analysis running state manually
            viewModel.startAnalysis()
            advanceUntilIdle()

            // Verify start called once
            assertEquals(1, startAnalysisCalls.size)

            // Start again
            viewModel.startAnalysis()
            advanceUntilIdle()

            // Should not call startAnalysis again
            assertEquals(1, startAnalysisCalls.size)
        }

    @Test
    fun `progress updates are collected and fetch synthesis on complete`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
            val configId = ApiModelConfigurationId("config-abc")
            viewModel.onModelSelected(configId.value)

            analysisPort.latestSynthesis = "Tends toward extreme focus."

            viewModel.startAnalysis()
            advanceUntilIdle()

            // Emit pass progress
            progressFlow.value =
                ProfileAnalysisProgress(
                    currentPass = 2,
                    totalPasses = 4,
                    isRunning = true,
                    isComplete = false,
                    error = null,
                )
            advanceUntilIdle()

            var state = viewModel.uiState.value
            assertEquals(2, state.currentPass)
            assertTrue(state.isAnalysisRunning)
            assertFalse(state.isAnalysisComplete)

            // Emit completion
            progressFlow.value =
                ProfileAnalysisProgress(
                    currentPass = 4,
                    totalPasses = 4,
                    isRunning = false,
                    isComplete = true,
                    error = null,
                )
            advanceUntilIdle()

            state = viewModel.uiState.value
            assertFalse(state.isAnalysisRunning)
            assertTrue(state.isAnalysisComplete)
            assertEquals("Tends toward extreme focus.", state.profileContent)
            assertEquals(PROFILE_BUILDER_STEP_REVIEW, state.currentStep)
        }

    @Test
    fun `saveProfile upserts core memory and purges raw data`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
            viewModel.onProfileContentEdited("Refined profile content.")

            // 1. Test Insert (no core memories seeded)

            viewModel.saveProfile()
            advanceUntilIdle()

            assertEquals(listOf(MemoryCategory.PSYCH_PROFILE to "Refined profile content."), insertMemoryCalls)
            assertEquals(1, clearAllCalls.size)
            assertTrue(viewModel.uiState.value.saved)

            // 2. Test Update
            val existing = Memory(id = "mem-123", category = MemoryCategory.PSYCH_PROFILE, content = "Old content", createdAt = 0L, updatedAt = 0L)
            memoriesRepository.seed(listOf(existing))

            viewModel.saveProfile()
            advanceUntilIdle()

            assertEquals(listOf(Triple("mem-123", "Refined profile content.", MemoryCategory.PSYCH_PROFILE)), updateMemoryCalls)
        }

    @Test
    fun `onProceedFromFiles failure clears loading, returns to files step, and records handler error`() =
        runTest {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
            viewModel.onFilesSelected(listOf("file://export.zip"), listOf("export.zip"))
            analysisPort.prepareCorpusFailure = IllegalStateException("corpus boom")

            viewModel.onProceedFromFiles()
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isPreparingCorpus)
            assertEquals(PROFILE_BUILDER_STEP_FILES, state.currentStep)
            assertEquals("Failed to prepare corpus", state.errorMessage)
            assertEquals(listOf("profile.corpus.prepare"), errorHandler.handledOperationNames)
            assertEquals(listOf(FailureClassification.EXPECTED), errorHandler.handledClassifications)
            assertEquals(listOf("corpus boom"), errorHandler.handledMessages)
            assertEquals(listOf("Failed to prepare corpus"), errorHandler.handledUserMessages)
        }
}
