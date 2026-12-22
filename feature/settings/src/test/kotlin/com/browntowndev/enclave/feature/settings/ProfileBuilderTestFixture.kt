package com.browntowndev.enclave.feature.settings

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
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher

/**
 * Shared scaffolding for [ProfileBuilderViewModel] test suites (ENC-895):
 * holds the fakes every suite wires the same way and builds the ViewModel
 * from them, so suites share one construction instead of copy-pasting it.
 */
class ProfileBuilderTestFixture {
    val apiModelRepository = FakeApiModelPort()
    val ingestionPort = FakeProfileExportIngestionPort()
    val analysisPort = FakeProfileAnalysisPort()
    val memoriesRepository = FakeMemoriesPort()
    val errorHandler = FakeViewModelErrorHandler()

    fun createViewModel(): ProfileBuilderViewModel =
        ProfileBuilderViewModel(
            corpusDeps =
                ProfileCorpusDeps(
                    observeApiModelConfigurations = ObserveApiModelConfigurationsUseCase(apiModelRepository),
                    clearProfileCorpus = ClearProfileCorpusUseCase(ingestionPort),
                    prepareProfileCorpus = PrepareProfileCorpusUseCase(analysisPort),
                    startProfileAnalysis = StartProfileAnalysisUseCase(analysisPort),
                ),
            analysisDeps =
                ProfileAnalysisDeps(
                    observeProfileAnalysisProgress = ObserveProfileAnalysisProgressUseCase(analysisPort),
                    getLatestProfileSynthesis = GetLatestProfileSynthesisUseCase(analysisPort),
                    savePsychProfile = SavePsychProfileUseCase(memoriesRepository),
                ),
            errorHandler = errorHandler,
            applicationScope = CoroutineScope(Dispatchers.IO),
        )

    fun config(id: String): ApiModelConfiguration =
        ApiModelConfiguration(
            id = ApiModelConfigurationId(id),
            apiCredentialsId = ApiCredentialsId("cred-1"),
            modelId = "gpt-$id",
            displayName = "Config $id",
        )
}

/**
 * Shared uiState subscription for [ProfileBuilderViewModel] tests: collects
 * the state flow in the background so its derived pipelines stay active for
 * the duration of the test, mirroring [subscribeSettingsUiState].
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun TestScope.collectUiState(viewModel: ProfileBuilderViewModel): Job =
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
