package com.browntowndev.enclave.presentation

import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.device.SnapdragonTierPort
import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.application.usecase.FakeSettingsPort
import com.browntowndev.enclave.application.usecase.FakeUtilityModelPort
import com.browntowndev.enclave.application.usecase.auth.GetAuthStateUseCase
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
import com.browntowndev.enclave.application.usecase.download.CheckModelEligibilityUseCase
import com.browntowndev.enclave.application.usecase.download.CheckModelsUseCase
import com.browntowndev.enclave.application.usecase.download.InitializeModelsUseCase
import com.browntowndev.enclave.application.usecase.download.ResolveSd15QnnPackCatalogAssetUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncLocalModelRegistryUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.SyncUtilityModelRegistryUseCase
import com.browntowndev.enclave.application.usecase.security.DecryptBiometricDekUseCase
import com.browntowndev.enclave.application.usecase.security.GetBiometricDecryptCipherUseCase
import com.browntowndev.enclave.application.usecase.security.GetBiometricEncryptCipherUseCase
import com.browntowndev.enclave.application.usecase.security.StoreBiometricDekUseCase
import com.browntowndev.enclave.application.usecase.security.VaultSessionInteractor
import com.browntowndev.enclave.application.usecase.update.CheckForAppUpdateUseCase
import com.browntowndev.enclave.application.usecase.update.DismissAppUpdateUseCase
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeBiometricPort
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeGpuCapability
import com.browntowndev.enclave.core.testing.FakeInstalledAppVersionPort
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeQnnPackInstaller
import com.browntowndev.enclave.core.testing.FakeSyncOrchestrator
import com.browntowndev.enclave.core.testing.FakeTransactionProvider
import com.browntowndev.enclave.core.testing.FakeUpdateCheckPreferencesPort
import com.browntowndev.enclave.core.testing.FakeUpdateMetadataPort
import com.browntowndev.enclave.core.testing.FakeVaultMetadataPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.device.SnapdragonTier
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.presentation.navigation.Routes
import com.browntowndev.enclave.testing.FakeAdoptCloudVaultUseCase
import com.browntowndev.enclave.testing.FakeBiometricCipherPort
import com.browntowndev.enclave.testing.FakeBootstrapCloudVaultFromLocalUseCase
import com.browntowndev.enclave.testing.FakeCreateVaultUseCase
import com.browntowndev.enclave.testing.FakeDetectVaultReconciliationStateUseCase
import com.browntowndev.enclave.testing.FakeUnlockVaultUseCase
import com.browntowndev.enclave.testing.FakeViewModelErrorHandler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelStartupGateTest {
    private val testDispatcher = StandardTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainDispatcherRule = MainDispatcherRule(testDispatcher)

    private class PresentFileSetScanner(
        private val presentFileNames: Set<String>,
    ) : ModelFileScannerPort {
        override suspend fun scanAndCreateDirIfNotExist(
            expectedModels: Map<ModelType, LocalModelAsset>,
            utilityAssets: List<LocalModelAsset>,
        ): ModelScanResult {
            val allExpected = (expectedModels.values + utilityAssets).distinctBy { it.metadata.sha256 }
            val missing = allExpected.filter { it.metadata.localFileName !in presentFileNames }
            return ModelScanResult(
                missingModels = missing,
                partialDownloads = emptyMap(),
                allValid = missing.isEmpty(),
            )
        }

        override suspend fun deleteModelFile(localModelId: LocalModelId) = Unit

        override suspend fun deleteModelFileByLocalFileName(localFileName: String) = Unit
    }

    @Test
    fun `returning launch with API image slots and absent local image pack routes into app`() =
        runTest(testDispatcher) {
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
                val ready =
                    viewModel.startupState.first { it is AppStartupState.Ready } as AppStartupState.Ready
                assertEquals(Routes.CHAT, ready.initialRoute)
                assertTrue(ready.modelsResult?.modelsToDownload?.isEmpty() == true)
            } finally {
                viewModel.viewModelScope.cancel()
            }
        }

    @Test
    fun `returning launch with unconfigured image slots and absent local image pack routes into app`() =
        runTest(testDispatcher) {
            val whisper = ModelPackTestFixtures.whisperAsset()
            val activeModelProvider = FakeActiveModelProvider()

            val viewModel =
                createMainViewModel(
                    activeModelProvider = activeModelProvider,
                    presentFileNames = setOf(whisper.metadata.localFileName),
                )

            try {
                val ready =
                    viewModel.startupState.first { it is AppStartupState.Ready } as AppStartupState.Ready
                assertEquals(Routes.CHAT, ready.initialRoute)
                assertTrue(ready.modelsResult?.modelsToDownload?.isEmpty() == true)
            } finally {
                viewModel.viewModelScope.cancel()
            }
        }

    @Test
    fun `returning launch with absent essential asset routes to model download screen`() =
        runTest(testDispatcher) {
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
                val ready =
                    viewModel.startupState.first { it is AppStartupState.Ready } as AppStartupState.Ready
                assertEquals(Routes.MODEL_DOWNLOAD, ready.initialRoute)
                assertEquals(
                    listOf(whisper.metadata.sha256),
                    ready.modelsResult?.modelsToDownload?.map { it.metadata.sha256 },
                )
            } finally {
                viewModel.viewModelScope.cancel()
            }
        }

    private suspend fun createMainViewModel(
        activeModelProvider: FakeActiveModelProvider,
        presentFileNames: Set<String>,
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
                    ),
                localModelRepository = localModelPort,
                modelDownloadOrchestrator = FakeModelDownloadOrchestrator(),
                checkModelsUseCase =
                    CheckModelsUseCase(
                        PresentFileSetScanner(presentFileNames),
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
            )

        val settingsPort =
            FakeSettingsPort().apply {
                updateOnboardingCompleted(true)
            }
        val authManager = FakeAuthManager()
        val cipherPort = FakeBiometricCipherPort()

        return MainViewModel(
            getAuthStateUseCase = GetAuthStateUseCase(authManager),
            loginWithGoogleUseCase = LoginWithGoogleUseCase(authManager),
            initializeModelsUseCase = initializeModelsUseCase,
            vaultSession =
                VaultSessionInteractor(
                    cryptoManager = FakeCryptoManagerPort().apply { hasCachedKeyValue = true },
                    cloudSyncPort = FakeCloudSyncPort(),
                    vaultMetadataPort = FakeVaultMetadataPort(),
                    biometricPort = FakeBiometricPort(),
                    settingsRepository = settingsPort,
                    syncOrchestrator = FakeSyncOrchestrator(),
                ),
            getBiometricEncryptCipherUseCase = GetBiometricEncryptCipherUseCase(cipherPort),
            getBiometricDecryptCipherUseCase = GetBiometricDecryptCipherUseCase(cipherPort),
            storeBiometricDekUseCase = StoreBiometricDekUseCase(cipherPort),
            decryptBiometricDekUseCase = DecryptBiometricDekUseCase(cipherPort),
            createVaultUseCase = FakeCreateVaultUseCase(),
            unlockVaultUseCase = FakeUnlockVaultUseCase(),
            detectVaultReconciliationStateUseCase = FakeDetectVaultReconciliationStateUseCase(),
            adoptCloudVaultUseCase = FakeAdoptCloudVaultUseCase(),
            bootstrapCloudVaultFromLocalUseCase = FakeBootstrapCloudVaultFromLocalUseCase(),
            loggingPort = FakeLoggingPort(),
            errorHandler = FakeViewModelErrorHandler(),
            checkForAppUpdateUseCase =
                CheckForAppUpdateUseCase(
                    FakeUpdateMetadataPort(),
                    FakeInstalledAppVersionPort(),
                    FakeUpdateCheckPreferencesPort(),
                    TestClock(),
                ),
            dismissAppUpdateUseCase = DismissAppUpdateUseCase(FakeUpdateCheckPreferencesPort()),
        )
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
