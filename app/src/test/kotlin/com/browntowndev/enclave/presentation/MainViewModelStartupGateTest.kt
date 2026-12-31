package com.browntowndev.enclave.presentation

import kotlinx.coroutines.Dispatchers

import androidx.lifecycle.viewModelScope
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.browntowndev.enclave.application.port.device.SnapdragonTierPort
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.usecase.FakeUtilityModelPort
import com.browntowndev.enclave.application.usecase.download.CheckModelEligibilityUseCase
import com.browntowndev.enclave.application.usecase.download.CheckModelsUseCase
import com.browntowndev.enclave.application.usecase.download.InitializeModelsUseCase
import com.browntowndev.enclave.application.usecase.download.ResolveSd15QnnPackCatalogAssetUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncLocalModelRegistryUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncUtilityModelRegistryUseCase
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeGpuCapability
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeModelFileScanner
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.FakeQnnPackInstaller
import com.browntowndev.enclave.core.testing.FakeTransactionProvider
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.device.SnapdragonTier
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.presentation.navigation.Routes
import com.browntowndev.enclave.testing.MainViewModelTestFixture
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelStartupGateTest {
    @Test
    fun `returning launch with API image slots and absent local image pack routes into app`() =
        runTest {
            val whisper = ModelPackTestFixtures.whisperAsset()
            val activeModelProvider =
                FakeActiveModelProvider().apply {
                    configurationsByType[ModelType.IMAGE_GENERATION] = apiConfig("api-img-gen")
                    configurationsByType[ModelType.IMAGE_EDIT] = apiConfig("api-img-edit")
                }

            val viewModel =
                createMainViewModel(
                    activeModelProvider = activeModelProvider,
                    presentFileNames = setOf(whisper.metadata.localFileName),
                )

            try {
                viewModel.startupState.test {
                    val ready = awaitReady()
                    assertEquals(Routes.CHAT, ready.initialRoute)
                    assertTrue(ready.modelsResult?.modelsToDownload?.isEmpty() == true)
                    cancelAndIgnoreRemainingEvents()
                }
            } finally {
                viewModel.viewModelScope.cancel()
            }
        }

    @Test
    fun `returning launch with unconfigured image slots and absent local image pack routes into app`() =
        runTest {
            val whisper = ModelPackTestFixtures.whisperAsset()
            val activeModelProvider = FakeActiveModelProvider()

            val viewModel =
                createMainViewModel(
                    activeModelProvider = activeModelProvider,
                    presentFileNames = setOf(whisper.metadata.localFileName),
                )

            try {
                viewModel.startupState.test {
                    val ready = awaitReady()
                    assertEquals(Routes.CHAT, ready.initialRoute)
                    assertTrue(ready.modelsResult?.modelsToDownload?.isEmpty() == true)
                    cancelAndIgnoreRemainingEvents()
                }
            } finally {
                viewModel.viewModelScope.cancel()
            }
        }

    @Test
    fun `returning launch with absent essential asset routes to model download screen`() =
        runTest {
            val whisper = ModelPackTestFixtures.whisperAsset()
            val activeModelProvider =
                FakeActiveModelProvider().apply {
                    configurationsByType[ModelType.IMAGE_GENERATION] = apiConfig("api-img-gen")
                    configurationsByType[ModelType.IMAGE_EDIT] = apiConfig("api-img-edit")
                }

            val viewModel =
                createMainViewModel(
                    activeModelProvider = activeModelProvider,
                    presentFileNames = emptySet(),
                )

            try {
                viewModel.startupState.test {
                    val ready = awaitReady()
                    assertEquals(Routes.MODEL_DOWNLOAD, ready.initialRoute)
                    assertEquals(
                        listOf(whisper.metadata.sha256),
                        ready.modelsResult?.modelsToDownload?.map { it.metadata.sha256 },
                    )
                    cancelAndIgnoreRemainingEvents()
                }
            } finally {
                viewModel.viewModelScope.cancel()
            }
        }

    @Test
    fun `declined optional pack on cold start never prompts or schedules download`() =
        runTest {
            val whisper = ModelPackTestFixtures.whisperAsset()
            val decisionPort =
                FakeOptionalPackDecisionPort(
                    mapOf(ModelPackTestFixtures.JUGGERNAUT_PACK_ID to OptionalPackDecision.DECLINED),
                )
            assertEquals(
                OptionalPackDecision.DECLINED,
                decisionPort.getDecision(ModelPackTestFixtures.JUGGERNAUT_PACK_ID),
            )

            val orchestrator = FakeModelDownloadOrchestrator()

            val viewModel =
                createMainViewModel(
                    activeModelProvider = FakeActiveModelProvider(),
                    presentFileNames = setOf(whisper.metadata.localFileName),
                    modelDownloadOrchestrator = orchestrator,
                    optionalPackDecisionPort = decisionPort,
                )

            try {
                viewModel.startupState.test {
                    val ready = awaitReady()
                    assertEquals(Routes.CHAT, ready.initialRoute)
                    assertTrue(ready.modelsResult?.modelsToDownload?.isEmpty() == true)
                    assertTrue(ready.modelsResult?.allModels?.isEmpty() == true)
                    assertEquals(listOf(whisper), ready.modelsResult?.utilityAssets)
                    assertTrue(orchestrator.startCalls.isEmpty())
                    cancelAndIgnoreRemainingEvents()
                }
            } finally {
                viewModel.viewModelScope.cancel()
            }
        }

    private suspend fun ReceiveTurbine<AppStartupState>.awaitReady(): AppStartupState.Ready {
        while (true) {
            when (val item = awaitItem()) {
                is AppStartupState.Ready -> return item
                AppStartupState.Loading -> Unit
            }
        }
    }

    private suspend fun createMainViewModel(
        activeModelProvider: FakeActiveModelProvider,
        presentFileNames: Set<String>,
        modelDownloadOrchestrator: FakeModelDownloadOrchestrator = FakeModelDownloadOrchestrator(),
        optionalPackDecisionPort: OptionalPackDecisionPort = FakeOptionalPackDecisionPort(),
    ): MainViewModel {
        val whisper = ModelPackTestFixtures.whisperAsset()
        val juggernautDiffusion = ModelPackTestFixtures.juggernautDiffusionAsset()
        val juggernautQnn = ModelPackTestFixtures.juggernautQnnPackUtilityAsset()
        val catalog =
            ParsedModelCatalog(
                assets = listOf(whisper, juggernautDiffusion, juggernautQnn),
                packs = listOf(ModelPackTestFixtures.juggernautPack()),
            )
        val modelConfigFetcher =
            FakeModelConfigFetcher().apply {
                parsedCatalogResult = Result.success(catalog)
            }
        val localModelPort = FakeLocalModelPort()
        val utilityModelPort = FakeUtilityModelPort()
        val gpuCapabilityPort = FakeGpuCapability().apply { localImageGenerationSupported = true }
        val capabilityPort =
            FakeLocalImageGenerationCapability().apply {
                capabilities =
                    LocalImageGenerationCapabilities(
                        snapdragonTier = SnapdragonTier.GEN3_PLUS,
                        npuAvailable = LocalImageGenTriState.YES,
                        sd15NpuSupported = LocalImageGenTriState.NO,
                        sd15CpuSupported = LocalImageGenTriState.NO,
                        sdxlNpuSupported = LocalImageGenTriState.NO,
                        juggernautXlNpuSupported = LocalImageGenTriState.YES,
                        recommendedBackend = LocalImageGenerationBackendKind.QNN_NPU,
                        recommendedModelId = LocalImageGenerationModelId.JUGGERNAUT_XL_QNN,
                        diagnostics = emptyList(),
                    )
            }
        val initializeModelsUseCase =
            InitializeModelsUseCase(
                modelConfigFetcher = modelConfigFetcher,
                activeModelProvider = activeModelProvider,
                syncLocalModelRegistryUseCase =
                    SyncLocalModelRegistryUseCase(
                        localModelPort,
                        FakeDefaultModelPort(),
                        FakeTransactionProvider(),
                        FakeLocalEnabledModelsPort(),
                    ),
                localModelRepository = localModelPort,
                modelDownloadOrchestrator = modelDownloadOrchestrator,
                checkModelsUseCase =
                    CheckModelsUseCase(
                        FakeModelFileScanner().apply { this.presentFileNames = presentFileNames },
                        CheckModelEligibilityUseCase(),
                    ),
                syncUtilityModelRegistryUseCase = SyncUtilityModelRegistryUseCase(utilityModelPort),
                gpuCapabilityPort = gpuCapabilityPort,
                capabilityPort = capabilityPort,
                resolveSd15QnnPackCatalogAssetUseCase =
                    ResolveSd15QnnPackCatalogAssetUseCase(
                        object : SnapdragonTierPort {
                            override fun currentTier(): SnapdragonTier = SnapdragonTier.GEN3_PLUS
                        },
                    ),
                qnnPackInstaller = FakeQnnPackInstaller().apply { installResult = true },
                optionalPackDecisionPort = optionalPackDecisionPort,
                pruneStaleLocalModelsUseCase =
                    com.browntowndev.enclave.application.usecase.modelconfig.PruneStaleLocalModelsUseCase(
                        localModelPort,
                        FakeDefaultModelPort(),
                        FakeModelFileScanner(),
                    ),
            ioDispatcher = Dispatchers.IO,
            )

        val fixture =
            MainViewModelTestFixture().apply {
                this.initializeModelsUseCase = initializeModelsUseCase
                cryptoManager.isDeviceKeyAvailableValue = true
                settingsPort.updateOnboardingCompleted(true)
            }
        return fixture.createViewModel()
    }

    private fun apiConfig(id: String): ActiveModelConfiguration =
        ActiveModelConfiguration(
            id = ApiModelConfigurationId(id),
            isLocal = false,
            name = "Cloud Model",
            modelId = "cloud-model",
            systemPrompt = null,
            temperature = null,
            topK = null,
            topP = null,
            maxTokens = null,
            minP = null,
            repetitionPenalty = null,
            contextWindow = null,
            thinkingEnabled = false,
        )
}
