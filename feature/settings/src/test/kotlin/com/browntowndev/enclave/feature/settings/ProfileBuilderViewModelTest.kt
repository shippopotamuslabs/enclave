package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import com.browntowndev.enclave.domain.model.profile.ProfileAnalysisProgress
import com.browntowndev.enclave.domain.model.profile.ProfileCostEstimate
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
    private val fixture = ProfileBuilderTestFixture()
    private val apiModelRepository get() = fixture.apiModelRepository
    private val ingestionPort get() = fixture.ingestionPort
    private val analysisPort get() = fixture.analysisPort
    private val memoriesRepository get() = fixture.memoriesRepository
    private val errorHandler get() = fixture.errorHandler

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
        viewModel = fixture.createViewModel()
    }

    @Test
    fun `initial state loads configurations`() =
        runTest {
            collectUiState(viewModel)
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
            collectUiState(viewModel)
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
            collectUiState(viewModel)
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
            collectUiState(viewModel)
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
            collectUiState(viewModel)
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
            collectUiState(viewModel)
            viewModel.onProfileContentEdited("Refined profile content.")

            // 1. Test Insert (no core memories seeded)

            viewModel.saveProfile()
            advanceUntilIdle()

            assertEquals(listOf(MemoryCategory.PSYCH_PROFILE to "Refined profile content."), insertMemoryCalls)
            assertEquals(1, clearAllCalls.size)
            assertTrue(viewModel.uiState.value.saved)

            // 2. Test Update
            val existing =
                Memory(id = "mem-123", category = MemoryCategory.PSYCH_PROFILE, content = "Old content", createdAt = 0L, updatedAt = 0L)
            memoriesRepository.seed(listOf(existing))

            viewModel.saveProfile()
            advanceUntilIdle()

            assertEquals(listOf(Triple("mem-123", "Refined profile content.", MemoryCategory.PSYCH_PROFILE)), updateMemoryCalls)
        }

    @Test
    fun `onProceedFromFiles failure clears loading, returns to files step, and records handler error`() =
        runTest {
            collectUiState(viewModel)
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
            assertEquals(listOf("profile_corpus_prepare_failed"), errorHandler.handledMessages)
            assertEquals(listOf(OperationErrorType.HTTP_5XX), errorHandler.handledRequests.map { it.errorType })
            assertEquals(listOf("Failed to prepare corpus"), errorHandler.handledUserMessages)
        }

    @Test
    fun `startAnalysis failure records bounded error context (ENC-1184)`() =
        runTest {
            viewModel.onModelSelected(ApiModelConfigurationId("config-abc").value)
            analysisPort.startAnalysisFailure = IllegalStateException("start boom")

            viewModel.startAnalysis()
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("profile.analysis.start", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("profile_analysis_start_failed", request.devMessage)
        }

    @Test
    fun `saveProfile failure records bounded error context (ENC-1184)`() =
        runTest {
            memoriesRepository.seed(
                listOf(Memory(id = "mem-123", category = MemoryCategory.PSYCH_PROFILE, content = "Old", createdAt = 0L, updatedAt = 0L)),
            )
            memoriesRepository.updateFailure = IllegalStateException("save boom")
            viewModel.onProfileContentEdited("Refined profile content.")

            viewModel.saveProfile()
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("profile.save", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("profile_save_failed", request.devMessage)
        }

    @Test
    fun `non-zip file selection records one expected outcome with bounded reason (ENC-1185)`() =
        runTest {
            collectUiState(viewModel)

            viewModel.onFilesSelected(listOf("file://export.txt"), listOf("export.txt"))
            advanceUntilIdle()

            assertEquals(
                "Only .zip export files are supported. Unsupported: export.txt",
                viewModel.uiState.value.errorMessage,
            )
            val request = errorHandler.handledRequests.single()
            assertEquals("profile.files.select", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.VALIDATION_FAILED, request.errorType)
            assertEquals("profile_files_non_zip_rejected", request.devMessage)
        }

    @Test
    fun `progress error records one expected outcome (ENC-1185)`() =
        runTest {
            collectUiState(viewModel)
            viewModel.onModelSelected("config-abc")
            viewModel.startAnalysis()
            advanceUntilIdle()

            progressFlow.value =
                ProfileAnalysisProgress(
                    currentPass = 1,
                    totalPasses = 4,
                    isRunning = false,
                    isComplete = false,
                    error = "pass failed",
                )
            advanceUntilIdle()

            assertEquals("pass failed", viewModel.uiState.value.analysisError)
            val request = errorHandler.handledRequests.single()
            assertEquals("profile.analysis.progress", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("profile_analysis_progress_failed", request.devMessage)
        }

    @Test
    fun `complete without profile records one expected outcome (ENC-1185)`() =
        runTest {
            collectUiState(viewModel)
            viewModel.onModelSelected("config-abc")
            viewModel.startAnalysis()
            advanceUntilIdle()

            progressFlow.value =
                ProfileAnalysisProgress(
                    currentPass = 4,
                    totalPasses = 4,
                    isRunning = false,
                    isComplete = true,
                    error = null,
                )
            advanceUntilIdle()

            assertEquals(
                "Analysis completed but no profile was generated. Please try again.",
                viewModel.uiState.value.analysisError,
            )
            val request = errorHandler.handledRequests.single()
            assertEquals("profile.analysis.complete", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("profile_analysis_no_profile", request.devMessage)
        }

    @Test
    fun `progress error with completion records exactly one surface outcome (ENC-1185)`() =
        runTest {
            collectUiState(viewModel)
            viewModel.onModelSelected("config-abc")
            viewModel.startAnalysis()
            advanceUntilIdle()

            progressFlow.value =
                ProfileAnalysisProgress(
                    currentPass = 4,
                    totalPasses = 4,
                    isRunning = false,
                    isComplete = true,
                    error = "pass failed",
                )
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("profile.analysis.progress", request.operationName)
            assertEquals("profile_analysis_progress_failed", request.devMessage)
        }

    @Test
    fun `progress error records once per attempt across restart (ENC-1185)`() =
        runTest {
            collectUiState(viewModel)
            viewModel.onModelSelected("config-abc")
            viewModel.startAnalysis()
            advanceUntilIdle()

            progressFlow.value =
                ProfileAnalysisProgress(
                    currentPass = 1,
                    totalPasses = 4,
                    isRunning = false,
                    isComplete = false,
                    error = "pass failed",
                )
            advanceUntilIdle()
            assertEquals(1, errorHandler.handledRequests.count { it.operationName == "profile.analysis.progress" })

            // A repeated emission within the same attempt records nothing more.
            progressFlow.value =
                ProfileAnalysisProgress(
                    currentPass = 2,
                    totalPasses = 4,
                    isRunning = false,
                    isComplete = false,
                    error = "pass failed",
                )
            advanceUntilIdle()
            assertEquals(1, errorHandler.handledRequests.count { it.operationName == "profile.analysis.progress" })

            // Restart: the new attempt records its own progress outcome even
            // though the stale error string is still on screen.
            viewModel.startAnalysis()
            advanceUntilIdle()

            progressFlow.value =
                ProfileAnalysisProgress(
                    currentPass = 1,
                    totalPasses = 4,
                    isRunning = false,
                    isComplete = false,
                    error = "pass failed again",
                )
            advanceUntilIdle()

            assertEquals("pass failed again", viewModel.uiState.value.analysisError)
            assertEquals(
                2,
                errorHandler.handledRequests.count { it.operationName == "profile.analysis.progress" },
            )
        }

    @Test
    fun `synthesis load failure records one expected outcome and surfaces analysis error`() =
        runTest {
            collectUiState(viewModel)
            viewModel.onModelSelected("config-abc")
            analysisPort.getLatestSynthesisFailure = IllegalStateException("load boom")
            viewModel.startAnalysis()
            advanceUntilIdle()

            progressFlow.value =
                ProfileAnalysisProgress(
                    currentPass = 4,
                    totalPasses = 4,
                    isRunning = false,
                    isComplete = true,
                    error = null,
                )
            advanceUntilIdle()

            val state = viewModel.uiState.value
            assertFalse(state.isAnalysisComplete)
            assertEquals("Failed to load profile", state.analysisError)
            assertEquals(PROFILE_BUILDER_STEP_PROGRESS, state.currentStep)
            val request = errorHandler.handledRequests.single()
            assertEquals("profile.analysis.load", request.operationName)
            assertEquals(FailureClassification.EXPECTED, request.classification)
            assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
            assertEquals("profile_analysis_load_failed", request.devMessage)
            assertEquals("Failed to load profile", request.userMessage)
        }

    @Test
    fun `progress error with synthesis load failure records exactly one surface outcome`() =
        runTest {
            collectUiState(viewModel)
            viewModel.onModelSelected("config-abc")
            analysisPort.getLatestSynthesisFailure = IllegalStateException("load boom")
            viewModel.startAnalysis()
            advanceUntilIdle()

            progressFlow.value =
                ProfileAnalysisProgress(
                    currentPass = 4,
                    totalPasses = 4,
                    isRunning = false,
                    isComplete = true,
                    error = "pass failed",
                )
            advanceUntilIdle()

            val request = errorHandler.handledRequests.single()
            assertEquals("profile.analysis.progress", request.operationName)
            assertEquals("Failed to load profile", viewModel.uiState.value.analysisError)
            assertFalse(viewModel.uiState.value.isAnalysisComplete)
        }
}
