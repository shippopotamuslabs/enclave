package com.browntowndev.enclave.application.usecase.download

import kotlinx.coroutines.Dispatchers

import com.browntowndev.enclave.application.usecase.FakeUtilityModelPort
import com.browntowndev.enclave.application.usecase.modelconfig.PruneStaleLocalModelsUseCase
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
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.ModelConfigurationId
import com.browntowndev.enclave.domain.model.config.SlotResolvedLocalModel
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.device.SnapdragonTier
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.device.SnapdragonTierPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** Recording [CheckModelsUseCase] fake (ENC-28): captures arguments, returns [result]. */
private class FakeCheckModelsUseCase :
    CheckModelsUseCase(
        FakeModelFileScanner(),
        CheckModelEligibilityUseCase(),
    ) {
    data class Call(
        val expectedModels: Map<ModelType, LocalModelAsset>,
        val utilityAssets: List<LocalModelAsset>,
    )

    val calls = mutableListOf<Call>()

    var result: DownloadModelsResult =
        DownloadModelsResult(
            allModels = emptyMap(),
            modelsToDownload = emptyList(),
            scanResult = ModelScanResult(emptyList(), emptyMap(), true),
            availableToRedownload = emptyList(),
        )

    override suspend fun invoke(
        expectedModels: Map<ModelType, LocalModelAsset>,
        utilityAssets: List<LocalModelAsset>,
    ): DownloadModelsResult {
        calls += Call(expectedModels, utilityAssets)
        return result
    }
}

/** Recording [SyncLocalModelRegistryUseCase] fake (ENC-28): captures calls, performs no registry writes. */
private class FakeSyncLocalModelRegistryUseCase :
    SyncLocalModelRegistryUseCase(
        FakeLocalModelPort(),
        FakeDefaultModelPort(),
        FakeTransactionProvider(),
        FakeLocalEnabledModelsPort(),
    ) {
    data class Call(
        val modelType: ModelType,
        val asset: LocalModelAsset,
        val assignAsDefault: Boolean,
    )

    val calls = mutableListOf<Call>()

    override suspend fun invoke(
        modelType: ModelType,
        asset: LocalModelAsset,
        assignAsDefault: Boolean,
    ): SlotResolvedLocalModel {
        calls += Call(modelType, asset, assignAsDefault)
        return SlotResolvedLocalModel(
            modelType = modelType,
            asset = asset,
            selectedConfig =
                asset.configurations.firstOrNull()
                    ?: LocalModelConfiguration(
                        localModelId = asset.metadata.id,
                        displayName = "Fake Config",
                        maxTokens = 2048,
                        contextWindow = 2048,
                        temperature = 0.7,
                        topP = 0.9,
                        topK = 40,
                        repetitionPenalty = 1.0,
                        systemPrompt = "",
                    ),
        )
    }
}

class InitializeModelsUseCaseTest {
    private lateinit var modelConfigFetcher: FakeModelConfigFetcher
    private lateinit var activeModelProvider: FakeActiveModelProvider
    private lateinit var syncLocalModelRegistryUseCase: FakeSyncLocalModelRegistryUseCase
    private lateinit var localModelRepository: FakeLocalModelPort
    private lateinit var modelDownloadOrchestrator: FakeModelDownloadOrchestrator
    private lateinit var checkModelsUseCase: FakeCheckModelsUseCase
    private lateinit var syncUtilityModelRegistryUseCase: SyncUtilityModelRegistryUseCase
    private lateinit var utilityModelRepository: FakeUtilityModelPort
    private lateinit var gpuCapabilityPort: FakeGpuCapability
    private lateinit var capabilityPort: FakeLocalImageGenerationCapability
    private lateinit var resolveSd15QnnPackCatalogAssetUseCase: ResolveSd15QnnPackCatalogAssetUseCase
    private lateinit var qnnPackInstaller: FakeQnnPackInstaller
    private lateinit var optionalPackDecisionPort: FakeOptionalPackDecisionPort
    private lateinit var defaultModelPort: FakeDefaultModelPort
    private lateinit var modelFileScanner: FakeModelFileScanner
    private lateinit var useCase: InitializeModelsUseCase

    @BeforeEach
    fun setup() {
        modelConfigFetcher = FakeModelConfigFetcher()
        activeModelProvider = FakeActiveModelProvider()
        syncLocalModelRegistryUseCase = FakeSyncLocalModelRegistryUseCase()
        localModelRepository = FakeLocalModelPort()
        modelDownloadOrchestrator = FakeModelDownloadOrchestrator()
        checkModelsUseCase = FakeCheckModelsUseCase()
        utilityModelRepository = FakeUtilityModelPort()
        gpuCapabilityPort = FakeGpuCapability()
        capabilityPort = FakeLocalImageGenerationCapability()
        syncUtilityModelRegistryUseCase =
            SyncUtilityModelRegistryUseCase(utilityModelRepository)

        // Default: no active config for any slot — treated as "include for local download"
        activeModelProvider.configuration = null
        gpuCapabilityPort.localImageGenerationSupported = true
        capabilityPort.capabilities =
            com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities(
                npuAvailable = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                sd15NpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                sd15CpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                sdxlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                recommendedBackend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                recommendedModelId = com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId.SD15_QNN,
                diagnostics = emptyList(),
            )
        resolveSd15QnnPackCatalogAssetUseCase =
            ResolveSd15QnnPackCatalogAssetUseCase(
                object : SnapdragonTierPort {
                    override fun currentTier(): SnapdragonTier = SnapdragonTier.GEN1
                },
            )
        qnnPackInstaller = FakeQnnPackInstaller()
        qnnPackInstaller.installResult = true
        optionalPackDecisionPort = FakeOptionalPackDecisionPort()
        defaultModelPort = FakeDefaultModelPort()
        modelFileScanner = FakeModelFileScanner()

        useCase =
            InitializeModelsUseCase(
                modelConfigFetcher,
                activeModelProvider,
                syncLocalModelRegistryUseCase,
                localModelRepository,
                modelDownloadOrchestrator,
                checkModelsUseCase,
                syncUtilityModelRegistryUseCase,
                gpuCapabilityPort,
                capabilityPort,
                resolveSd15QnnPackCatalogAssetUseCase,
                qnnPackInstaller,
                optionalPackDecisionPort,
                PruneStaleLocalModelsUseCase(
                    localModelPort = localModelRepository,
                    defaultModelPort = defaultModelPort,
                    modelFileScanner = modelFileScanner,
                ),
            ioDispatcher = Dispatchers.IO,
            )
    }

    private fun activeConfig(
        isLocal: Boolean,
        id: ModelConfigurationId = LocalModelConfigurationId("config-1"),
    ): ActiveModelConfiguration =
        ActiveModelConfiguration(
            id = id,
            isLocal = isLocal,
            name = "Test Config",
            modelId = "test-model",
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

    @Test
    fun invoke_reconcilesSoftDeletedModelSource() =
        runTest {
            // Given
            val sha = "sha256-hash"
            val fileName = "model.gguf"

            // Remote config says HF_PROXY
            val remoteAsset = createMockAsset(sha, fileName, source = DownloadSource.HUGGING_FACE_PROXY)
            val remoteAssets = listOf(remoteAsset)
            modelConfigFetcher.parsedCatalogResult = Result.success(catalogOf(remoteAssets))

            // Local DB has soft-deleted asset with default HF source
            val softDeletedAsset = createMockAsset(sha, fileName, source = DownloadSource.HUGGING_FACE)
            localModelRepository.registerSoftDeletedModel(softDeletedAsset.metadata.id, softDeletedAsset)

            // CheckModelsUseCase returns empty results for simplicity
            // Since the asset is soft-deleted, it will be filtered out of slot assignments
            val emptyResult =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    modelsToDownload = emptyList(),
                    scanResult = ModelScanResult(emptyList(), emptyMap(), true),
                    availableToRedownload = emptyList(),
                )
            checkModelsUseCase.result = emptyResult

            // When
            val result = useCase()

            // Then
            val reconciledAsset = result.availableToRedownload.find { it.metadata.sha256 == sha }
            assertEquals(DownloadSource.HUGGING_FACE_PROXY, reconciledAsset?.metadata?.source)
        }

    @Test
    fun invoke_acceptsUtilityAssetsWithoutCreatingSlotAssignments() =
        runTest {
            val assignedAsset =
                createMockAsset(
                    sha = "assigned-sha",
                    fileName = "assigned.gguf",
                    source = DownloadSource.HUGGING_FACE,
                )
            val utilityAsset =
                createMockAsset(
                    sha = "whisper-sha",
                    fileName = "ggml-base.en.bin",
                    source = DownloadSource.HUGGING_FACE,
                ).copy(
                    metadata =
                        LocalModelMetadata(
                            id = LocalModelId("utility"),
                            huggingFaceModelName = "ggerganov/whisper.cpp",
                            remoteFileName = "ggml-base.en.bin",
                            localFileName = "ggml-base.en.bin",
                            sha256 = "whisper-sha",
                            sizeInBytes = 147_964_211L,
                            modelFileFormat = ModelFileFormat.BIN,
                            source = DownloadSource.HUGGING_FACE,
                            utilityType = UtilityType.WHISPER,
                        ),
                    configurations = emptyList(),
                )
            modelConfigFetcher.parsedCatalogResult = Result.success(catalogOf(listOf(assignedAsset, utilityAsset)))

            val resultWithUtility =
                DownloadModelsResult(
                    allModels = mapOf(ModelType.MAIN to assignedAsset),
                    utilityAssets = listOf(utilityAsset),
                    modelsToDownload = listOf(utilityAsset),
                    scanResult = ModelScanResult(listOf(utilityAsset), emptyMap(), false),
                )
            checkModelsUseCase.result = resultWithUtility

            val result = useCase()

            assertEquals(listOf(utilityAsset), result.utilityAssets)
            assertTrue(
                checkModelsUseCase.calls.any {
                    it == FakeCheckModelsUseCase.Call(mapOf(ModelType.MAIN to assignedAsset), listOf(utilityAsset))
                },
            )
            assertTrue(syncLocalModelRegistryUseCase.calls.none { it.asset == utilityAsset })
        }

    @Test
    @DisplayName("SCN-INIT-001")
    fun scnInit001_persistsValidOnDiskUtility() =
        runTest {
            val utilityAsset =
                createMockAsset(
                    sha = "whisper-sha",
                    fileName = "ggml-base.en.bin",
                    source = DownloadSource.HUGGING_FACE,
                ).copy(
                    metadata =
                        LocalModelMetadata(
                            id = LocalModelId("utility"),
                            huggingFaceModelName = "ggerganov/whisper.cpp",
                            remoteFileName = "ggml-base.en.bin",
                            localFileName = "ggml-base.en.bin",
                            sha256 = "whisper-sha",
                            sizeInBytes = 4L,
                            modelFileFormat = ModelFileFormat.BIN,
                            source = DownloadSource.HUGGING_FACE,
                            utilityType = UtilityType.WHISPER,
                        ),
                    configurations = emptyList(),
                )
            modelConfigFetcher.parsedCatalogResult = Result.success(catalogOf(listOf(utilityAsset)))
            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = listOf(utilityAsset),
                    modelsToDownload = emptyList(),
                    scanResult = ModelScanResult(emptyList(), emptyMap(), true),
                )

            useCase()

            assertEquals(
                "whisper-sha",
                utilityModelRepository.getByUtilityType(UtilityType.WHISPER)?.sha256,
            )
            assertTrue(syncLocalModelRegistryUseCase.calls.isEmpty())
        }

    @Test
    @DisplayName("SCN-INIT-002")
    fun scnInit002_skipsUtilityStillInModelsToDownload() =
        runTest {
            val utilityAsset =
                createMockAsset(
                    sha = "missing-sha",
                    fileName = "ggml-base.en.bin",
                    source = DownloadSource.HUGGING_FACE,
                ).copy(
                    metadata =
                        LocalModelMetadata(
                            id = LocalModelId("utility"),
                            huggingFaceModelName = "ggerganov/whisper.cpp",
                            remoteFileName = "ggml-base.en.bin",
                            localFileName = "ggml-base.en.bin",
                            sha256 = "missing-sha",
                            sizeInBytes = 4L,
                            modelFileFormat = ModelFileFormat.BIN,
                            source = DownloadSource.HUGGING_FACE,
                            utilityType = UtilityType.WHISPER,
                        ),
                    configurations = emptyList(),
                )
            modelConfigFetcher.parsedCatalogResult = Result.success(catalogOf(listOf(utilityAsset)))
            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = listOf(utilityAsset),
                    modelsToDownload = listOf(utilityAsset),
                    scanResult = ModelScanResult(listOf(utilityAsset), emptyMap(), false),
                )

            useCase()

            assertNull(utilityModelRepository.getByUtilityType(UtilityType.WHISPER))
        }

    @Test
    @DisplayName("SCN-INIT-003")
    fun scnInit003_defersQnnUtilityRegistryWhenPackNotOnDisk() =
        runTest {
            val qnnUtility = ModelPackTestFixtures.sd15QnnPackUtilityAsset()
            modelConfigFetcher.parsedCatalogResult = Result.success(catalogOf(listOf(qnnUtility)))
            qnnPackInstaller.installResult = false
            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = listOf(qnnUtility),
                    modelsToDownload = emptyList(),
                    scanResult = ModelScanResult(emptyList(), emptyMap(), true),
                )

            useCase()

            assertNull(utilityModelRepository.getByUtilityType(UtilityType.SD15_QNN_PACK))
        }

    // -------- API slot filtering (SCN-INIT-API-*) --------

    @Test
    @DisplayName("SCN-INIT-API-01 — slot with API active config excluded from expectedModels")
    fun `scnInitApi01 slot configured as API is excluded from checkModelsUseCase expectedModels`() =
        runTest {
            val localAsset = createMockAsset("sha-main", "main.gguf", DownloadSource.HUGGING_FACE)
            modelConfigFetcher.parsedCatalogResult = Result.success(catalogOf(listOf(localAsset)))

            val apiConfig = activeConfig(isLocal = false)
            activeModelProvider.configurationsByType[ModelType.MAIN] = apiConfig

            checkModelsUseCase.result = emptyDownloadResult()

            useCase()

            assertTrue(
                checkModelsUseCase.calls.any {
                    it == FakeCheckModelsUseCase.Call(expectedModels = emptyMap(), utilityAssets = emptyList())
                },
            )
        }

    @Test
    @DisplayName("SCN-INIT-API-02 — slot with null active config is included in expectedModels")
    fun `scnInitApi02 slot with no active config is included in checkModelsUseCase expectedModels`() =
        runTest {
            val localAsset = createMockAsset("sha-main", "main.gguf", DownloadSource.HUGGING_FACE)
            modelConfigFetcher.parsedCatalogResult = Result.success(catalogOf(listOf(localAsset)))
            // activeModelProvider already returns null for all slots from @BeforeEach

            checkModelsUseCase.result = emptyDownloadResult()

            useCase()

            assertTrue(
                checkModelsUseCase.calls.any {
                    it ==
                        FakeCheckModelsUseCase.Call(
                            expectedModels = mapOf(ModelType.MAIN to localAsset),
                            utilityAssets = emptyList(),
                        )
                },
            )
        }

    @Test
    @DisplayName("SCN-INIT-API-03 — slot with local active config is included in expectedModels")
    fun `scnInitApi03 slot configured as local is included in checkModelsUseCase expectedModels`() =
        runTest {
            val localAsset = createMockAsset("sha-main", "main.gguf", DownloadSource.HUGGING_FACE)
            modelConfigFetcher.parsedCatalogResult = Result.success(catalogOf(listOf(localAsset)))

            val localConfig = activeConfig(isLocal = true)
            activeModelProvider.configurationsByType[ModelType.MAIN] = localConfig

            checkModelsUseCase.result = emptyDownloadResult()

            useCase()

            assertTrue(
                checkModelsUseCase.calls.any {
                    it ==
                        FakeCheckModelsUseCase.Call(
                            expectedModels = mapOf(ModelType.MAIN to localAsset),
                            utilityAssets = emptyList(),
                        )
                },
            )
        }

    @Test
    @DisplayName("SCN-INIT-API-04 — mixed slots: API MAIN excludes API-configured and unassigned VISION")
    fun `scnInitApi04 mixed slots only unconfigured slot passed to checkModelsUseCase`() =
        runTest {
            val mainAsset = createMockAsset("sha-main", "main.gguf", DownloadSource.HUGGING_FACE)
            val visionAsset =
                LocalModelAsset(
                    metadata =
                        mainAsset.metadata.copy(
                            id = LocalModelId("vision-id"),
                            sha256 = "sha-vision",
                            localFileName = "vision.gguf",
                            remoteFileName = "vision.gguf",
                        ),
                    configurations =
                        listOf(
                            LocalModelConfiguration(
                                id = LocalModelConfigurationId("config-vision"),
                                localModelId = LocalModelId("vision-id"),
                                displayName = "Vision Config",
                                maxTokens = 2048,
                                contextWindow = 4096,
                                temperature = 0.7,
                                topP = 0.95,
                                topK = 40,
                                repetitionPenalty = 1.1,
                                systemPrompt = "",
                                defaultAssignments = listOf(ModelType.VISION),
                            ),
                        ),
                )

            modelConfigFetcher.parsedCatalogResult =
                Result.success(catalogOf(listOf(mainAsset, visionAsset)))

            val apiConfig = activeConfig(isLocal = false)
            activeModelProvider.configurationsByType[ModelType.MAIN] = apiConfig
            // VISION returns null (unassigned). Under an API MAIN it is now excluded
            // (ENC-767): onboarding treats VISION as an API slot but never persists
            // an assignment, so including it would resurrect the local vision
            // download on refresh. An explicit local VISION assignment still wins
            // (covered by the ENC-767 local-VISION guard test).

            checkModelsUseCase.result = emptyDownloadResult()

            useCase()

            assertTrue(
                checkModelsUseCase.calls.any {
                    it ==
                        FakeCheckModelsUseCase.Call(
                            expectedModels = emptyMap(),
                            utilityAssets = emptyList(),
                        )
                },
            )
        }

    @Test
    @DisplayName("MPK-005 API IMAGE_GENERATION skips entire pack on InitializeModelsUseCase")
    fun mpk005_apiImageGenerationSkipsEntirePack() =
        runTest {
            modelConfigFetcher.parsedCatalogResult =
                Result.success(ModelPackTestFixtures.parsedCatalog())

            val apiConfig = activeConfig(isLocal = false)
            activeModelProvider.configurationsByType[ModelType.IMAGE_GENERATION] = apiConfig

            checkModelsUseCase.result = emptyDownloadResult()

            useCase()

            val call = checkModelsUseCase.calls.last()
            assertEquals(emptyMap<ModelType, LocalModelAsset>(), call.expectedModels)
            assertFalse(call.utilityAssets.any { it.metadata.sha256 in ModelPackTestFixtures.packMemberShas })
        }

    @Test
    @DisplayName("ENC-767 API MAIN with unassigned IMAGE_GENERATION skips entire pack")
    fun enc767_apiMainWithUnassignedImageGenerationSkipsPack() =
        runTest {
            modelConfigFetcher.parsedCatalogResult =
                Result.success(ModelPackTestFixtures.parsedCatalog())

            // API onboarding assigns only text slots; IMAGE_GENERATION stays unassigned
            // when the user skips media setup. A later InitializeModelsUseCase run
            // (e.g. download-screen refresh) must not resurrect the local image pack.
            activeModelProvider.configurationsByType[ModelType.MAIN] = activeConfig(isLocal = false)

            checkModelsUseCase.result = emptyDownloadResult()

            useCase()

            val call = checkModelsUseCase.calls.last()
            assertEquals(emptyMap<ModelType, LocalModelAsset>(), call.expectedModels)
            assertFalse(call.utilityAssets.any { it.metadata.sha256 in ModelPackTestFixtures.packMemberShas })
        }

    @Test
    @DisplayName("ENC-767 API MAIN with local IMAGE_GENERATION assignment still downloads pack")
    fun enc767_apiMainWithLocalImageGenerationDownloadsPack() =
        runTest {
            modelConfigFetcher.parsedCatalogResult =
                Result.success(ModelPackTestFixtures.parsedCatalog())

            activeModelProvider.configurationsByType[ModelType.MAIN] = activeConfig(isLocal = false)
            activeModelProvider.configurationsByType[ModelType.IMAGE_GENERATION] =
                activeConfig(
                    isLocal = true,
                    id = LocalModelConfigurationId("image-config"),
                )

            checkModelsUseCase.result = emptyDownloadResult()

            useCase()

            val call = checkModelsUseCase.calls.last()
            assertTrue(call.expectedModels.containsKey(ModelType.IMAGE_GENERATION))
        }

    private fun visionAsset(sha: String = "vision-sha"): LocalModelAsset =
        createMockAsset(sha, "vision.gguf", DownloadSource.HUGGING_FACE).copy(
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = LocalModelConfigurationId("vision-config"),
                        localModelId = LocalModelId("1"),
                        displayName = "Vision Config",
                        maxTokens = 2048,
                        contextWindow = 4096,
                        temperature = 0.7,
                        topP = 0.95,
                        topK = 40,
                        repetitionPenalty = 1.1,
                        systemPrompt = "You are helpful.",
                        defaultAssignments = listOf(ModelType.VISION),
                    ),
                ),
        )

    @Test
    @DisplayName("ENC-767 API MAIN with unassigned VISION skips local vision asset")
    fun enc767_apiMainWithUnassignedVisionSkipsVisionAsset() =
        runTest {
            modelConfigFetcher.parsedCatalogResult =
                Result.success(
                    ParsedModelCatalog(
                        assets = listOf(visionAsset()),
                        packs = emptyList(),
                    ),
                )

            activeModelProvider.configurationsByType[ModelType.MAIN] = activeConfig(isLocal = false)

            checkModelsUseCase.result = emptyDownloadResult()

            useCase()

            val call = checkModelsUseCase.calls.last()
            assertFalse(call.expectedModels.containsKey(ModelType.VISION))
        }

    @Test
    @DisplayName("ENC-767 API MAIN with local VISION assignment still downloads vision asset")
    fun enc767_apiMainWithLocalVisionDownloadsVisionAsset() =
        runTest {
            modelConfigFetcher.parsedCatalogResult =
                Result.success(
                    ParsedModelCatalog(
                        assets = listOf(visionAsset()),
                        packs = emptyList(),
                    ),
                )

            activeModelProvider.configurationsByType[ModelType.MAIN] = activeConfig(isLocal = false)
            activeModelProvider.configurationsByType[ModelType.VISION] =
                activeConfig(
                    isLocal = true,
                    id = LocalModelConfigurationId("vision-local-config"),
                )

            checkModelsUseCase.result = emptyDownloadResult()

            useCase()

            val call = checkModelsUseCase.calls.last()
            assertTrue(call.expectedModels.containsKey(ModelType.VISION))
        }

    private fun storedAsset(
        id: String,
        sha: String,
        configId: String,
        isSystemPreset: Boolean,
    ): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId(id),
                    displayName = id,
                    huggingFaceModelName = "user/repo",
                    remoteFileName = "$id.gguf",
                    localFileName = "$id.gguf",
                    sha256 = sha,
                    sizeInBytes = 1000L,
                    modelFileFormat = ModelFileFormat.GGUF,
                    source = DownloadSource.HUGGING_FACE,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = LocalModelConfigurationId(configId),
                        localModelId = LocalModelId(id),
                        displayName = configId,
                        maxTokens = 2048,
                        contextWindow = 4096,
                        temperature = 0.7,
                        topP = 0.95,
                        topK = 40,
                        repetitionPenalty = 1.1,
                        systemPrompt = "",
                        isSystemPreset = isSystemPreset,
                        defaultAssignments = listOf(ModelType.MAIN),
                    ),
                ),
        )

    @Test
    @DisplayName("ENC-1313 stale catalog entry is pruned on successful catalog load")
    fun enc1313_staleCatalogEntryPrunedOnSuccessfulLoad() =
        runTest {
            val stale = storedAsset("stale-id", "stale-sha", "stale-config", isSystemPreset = true)
            val userAdded = storedAsset("user-id", "user-sha", "user-config", isSystemPreset = false)
            val inCatalog = storedAsset("cat-id", "cat-sha", "cat-config", isSystemPreset = true)
            localModelRepository.setAssets(listOf(stale, userAdded, inCatalog))
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("stale-config"), stale)
            defaultModelPort.seed(
                com.browntowndev.enclave.domain.model.config.DefaultModelAssignment(
                    modelType = ModelType.MAIN,
                    localConfigId = LocalModelConfigurationId("stale-config"),
                ),
            )
            defaultModelPort.seed(
                com.browntowndev.enclave.domain.model.config.DefaultModelAssignment(
                    modelType = ModelType.VISION,
                    localConfigId = LocalModelConfigurationId("user-config"),
                ),
            )
            modelConfigFetcher.parsedCatalogResult =
                Result.success(ParsedModelCatalog(assets = listOf(inCatalog), packs = emptyList()))
            checkModelsUseCase.result = emptyDownloadResult()

            useCase()

            val remainingIds = localModelRepository.getAllLocalAssets().map { it.metadata.id }
            assertFalse(remainingIds.contains(LocalModelId("stale-id")))
            assertTrue(modelFileScanner.deletedModelIds.contains(LocalModelId("stale-id")))
            assertNull(defaultModelPort.getDefault(ModelType.MAIN))
            // User-added (non-catalog) entry survives, with its assignment intact.
            assertTrue(remainingIds.contains(LocalModelId("user-id")))
            assertEquals(
                LocalModelConfigurationId("user-config"),
                defaultModelPort.getDefault(ModelType.VISION)?.localConfigId,
            )
            // Downloaded model still in the catalog is untouched.
            assertTrue(remainingIds.contains(LocalModelId("cat-id")))
            assertFalse(modelFileScanner.deletedModelIds.contains(LocalModelId("cat-id")))
        }

    @Test
    @DisplayName("ENC-1313 failed catalog load prunes nothing")
    fun enc1313_failedCatalogLoadPrunesNothing() =
        runTest {
            val stale = storedAsset("stale-id", "stale-sha", "stale-config", isSystemPreset = true)
            localModelRepository.setAssets(listOf(stale))
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("stale-config"), stale)
            activeModelProvider.configurationsByType[ModelType.MAIN] =
                activeConfig(isLocal = true, id = LocalModelConfigurationId("stale-config"))
            modelConfigFetcher.parsedCatalogResult =
                Result.failure(IllegalStateException("offline"))
            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = mapOf(ModelType.MAIN to stale),
                    utilityAssets = emptyList(),
                    modelsToDownload = emptyList(),
                    scanResult = ModelScanResult(emptyList(), emptyMap(), false),
                )

            useCase()

            assertTrue(
                localModelRepository.getAllLocalAssets().map { it.metadata.id }
                    .contains(LocalModelId("stale-id")),
            )
            assertTrue(modelFileScanner.deletedModelIds.isEmpty())
        }

    @Test
    @DisplayName("ENC-1313 empty catalog prunes nothing")
    fun enc1313_emptyCatalogPrunesNothing() =
        runTest {
            val stale = storedAsset("stale-id", "stale-sha", "stale-config", isSystemPreset = true)
            localModelRepository.setAssets(listOf(stale))
            modelConfigFetcher.parsedCatalogResult =
                Result.success(ParsedModelCatalog(assets = emptyList(), packs = emptyList()))
            checkModelsUseCase.result = emptyDownloadResult()

            useCase()

            assertTrue(
                localModelRepository.getAllLocalAssets().map { it.metadata.id }
                    .contains(LocalModelId("stale-id")),
            )
            assertTrue(modelFileScanner.deletedModelIds.isEmpty())
        }

    @Test
    @DisplayName("ENC-1313 one stale asset's prune failure does not stop pruning the rest")
    fun enc1313_pruneFailureForOneStaleAssetDoesNotStopPruningOthers() =
        runTest {
            val firstStale = storedAsset("first-stale-id", "first-stale-sha", "first-stale-config", isSystemPreset = true)
            val secondStale = storedAsset("second-stale-id", "second-stale-sha", "second-stale-config", isSystemPreset = true)
            val inCatalog = storedAsset("cat-id", "cat-sha", "cat-config", isSystemPreset = true)
            localModelRepository.setAssets(listOf(firstStale, secondStale, inCatalog))
            modelFileScanner.deleteModelFileFailures =
                mapOf(LocalModelId("first-stale-id") to IllegalStateException("delete failed"))
            modelConfigFetcher.parsedCatalogResult =
                Result.success(ParsedModelCatalog(assets = listOf(inCatalog), packs = emptyList()))
            checkModelsUseCase.result = emptyDownloadResult()

            // Completing without throwing is part of the assertion: a prune
            // failure must not escape into catalog sync.
            useCase()

            val remainingIds = localModelRepository.getAllLocalAssets().map { it.metadata.id }
            // The failed asset keeps its metadata: its prune body aborted at
            // the delete step, before metadata deletion.
            assertTrue(remainingIds.contains(LocalModelId("first-stale-id")))
            assertFalse(localModelRepository.deletedMetadataIds.contains(LocalModelId("first-stale-id")))
            // The later stale asset is still pruned despite the earlier failure.
            assertFalse(remainingIds.contains(LocalModelId("second-stale-id")))
            assertTrue(modelFileScanner.deletedModelIds.contains(LocalModelId("second-stale-id")))
            assertTrue(localModelRepository.deletedMetadataIds.contains(LocalModelId("second-stale-id")))
        }

    @Test
    @DisplayName("MPK-025 Catalog failure still excludes pack for API IMAGE_GENERATION")
    fun mpk025_catalogFailureStillExcludesPackForApiImageGeneration() =
        runTest {
            val mainAsset = createMockAsset("main-sha", "main.gguf", DownloadSource.HUGGING_FACE)
            val localConfig =
                activeConfig(
                    isLocal = true,
                    id = LocalModelConfigurationId("main-config"),
                )
            modelConfigFetcher.parsedCatalogResult =
                Result.failure(IllegalStateException("offline"))
            localModelRepository.setAssets(
                listOf(
                    ModelPackTestFixtures.diffusionAsset(),
                ),
            )
            activeModelProvider.configurationsByType[ModelType.MAIN] = localConfig
            localModelRepository.seedAssetForConfig(LocalModelConfigurationId("main-config"), mainAsset)
            activeModelProvider.configurationsByType[ModelType.IMAGE_GENERATION] =
                activeConfig(isLocal = false)

            val packHeavy =
                DownloadModelsResult(
                    allModels = mapOf(ModelType.MAIN to mainAsset),
                    utilityAssets = emptyList(),
                    modelsToDownload =
                        listOf(
                            mainAsset,
                            ModelPackTestFixtures.diffusionAsset(),
                        ),
                    scanResult = ModelScanResult(emptyList(), emptyMap(), false),
                )
            checkModelsUseCase.result = packHeavy

            val result = useCase()

            assertEquals(mapOf(ModelType.MAIN to mainAsset), checkModelsUseCase.calls.last().expectedModels)
            // Optional local chat/image assets never gate startup or appear in startup modelsToDownload.
            assertTrue(result.modelsToDownload.isEmpty())
            assertFalse(result.hasMissingEssentials)
            assertTrue(result.utilityAssets.isEmpty())
            assertEquals(ModelPackTestFixtures.packMemberShas, result.imageGenerationPackMemberSha256s)
            assertTrue(
                modelDownloadOrchestrator.initializeCalls.any { startupResult ->
                    startupResult.modelsToDownload.isEmpty()
                },
            )
        }

    @Test
    @DisplayName("MPK-012 Whisper utility still downloads when IMAGE_GENERATION is API")
    fun mpk012_whisperStillDownloadsWhenImageGenerationApi() =
        runTest {
            val whisper = ModelPackTestFixtures.whisperAsset()
            modelConfigFetcher.parsedCatalogResult =
                Result.success(ModelPackTestFixtures.parsedCatalog(includeWhisper = true))

            val apiConfig = activeConfig(isLocal = false)
            activeModelProvider.configurationsByType[ModelType.IMAGE_GENERATION] = apiConfig

            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = listOf(whisper),
                    modelsToDownload = listOf(whisper),
                    scanResult = ModelScanResult(listOf(whisper), emptyMap(), false),
                )

            useCase()

            val capturedUtilityAssets = checkModelsUseCase.calls.last().utilityAssets
            assertEquals(1, capturedUtilityAssets.size)
            assertEquals(
                ModelPackTestFixtures.WHISPER_SHA,
                capturedUtilityAssets
                    .single()
                    .metadata.sha256,
            )
        }

    @Test
    @DisplayName("MPK-019 Lazy impl must not download SD15 pack utilities when IMAGE_GENERATION is API")
    fun mpk019_apiImageGenerationExcludesPackFromModelsToDownload() =
        runTest {
            val catalogAssets =
                listOf(
                    ModelPackTestFixtures.diffusionAsset(),
                )
            modelConfigFetcher.parsedCatalogResult =
                Result.success(ModelPackTestFixtures.parsedCatalog(includeWhisper = false))

            val apiConfig = activeConfig(isLocal = false)
            activeModelProvider.configurationsByType[ModelType.IMAGE_GENERATION] = apiConfig

            val packAssets =
                listOf(
                    ModelPackTestFixtures.diffusionAsset(),
                )
            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = catalogAssets.filter { it.metadata.utilityType != null },
                    modelsToDownload = packAssets,
                    scanResult = ModelScanResult(packAssets, emptyMap(), false),
                )

            val result = useCase()

            assertEquals(0, result.modelsToDownload.count { it.metadata.sha256 == ModelPackTestFixtures.DIFFUSION_SHA })
        }

    @Test
    fun `unsupported device excludes image generation pack before orchestrator initialization`() =
        runTest {
            gpuCapabilityPort.localImageGenerationSupported = false
            modelConfigFetcher.parsedCatalogResult =
                Result.success(ModelPackTestFixtures.parsedCatalog(includeWhisper = true))
            val diffusionAsset = ModelPackTestFixtures.diffusionAsset()
            localModelRepository.registerSoftDeletedModel(diffusionAsset.metadata.id, diffusionAsset)

            val packAssets =
                listOf(
                    ModelPackTestFixtures.diffusionAsset(),
                )
            val whisper = ModelPackTestFixtures.whisperAsset()
            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = mapOf(ModelType.IMAGE_GENERATION to ModelPackTestFixtures.diffusionAsset()),
                    utilityAssets = listOf(whisper),
                    modelsToDownload = packAssets + whisper,
                    scanResult = ModelScanResult(packAssets + whisper, emptyMap(), false),
                )

            val result = useCase()

            assertEquals(listOf(whisper), result.modelsToDownload)
            assertTrue(result.availableToRedownload.isEmpty())
            assertTrue(
                modelDownloadOrchestrator.initializeCalls.any { startupResult ->
                    startupResult.modelsToDownload == listOf(whisper)
                },
            )
        }

    @Test
    @DisplayName("SCN-INIT-API-05 — soft-deleted asset with API config excluded via soft-delete path")
    fun `scnInitApi05 soft-deleted asset is excluded regardless of API config`() =
        runTest {
            val localAsset = createMockAsset("sha-main", "main.gguf", DownloadSource.HUGGING_FACE)
            modelConfigFetcher.parsedCatalogResult = Result.success(catalogOf(listOf(localAsset)))
            localModelRepository.registerSoftDeletedModel(localAsset.metadata.id, localAsset)

            // API config set, but should never even be reached (soft-delete check is first)
            val apiConfig = activeConfig(isLocal = false)
            activeModelProvider.configurationsByType[ModelType.MAIN] = apiConfig

            checkModelsUseCase.result = emptyDownloadResult()

            useCase()

            assertTrue(
                checkModelsUseCase.calls.any {
                    it == FakeCheckModelsUseCase.Call(expectedModels = emptyMap(), utilityAssets = emptyList())
                },
            )
        }

    private fun catalogOf(assets: List<LocalModelAsset>): ParsedModelCatalog {
        val hasPackMembers = assets.any { it.metadata.sha256 in ModelPackTestFixtures.packMemberShas }
        return if (hasPackMembers) {
            ModelPackTestFixtures.parsedCatalog(
                includeWhisper = assets.any { it.metadata.sha256 == ModelPackTestFixtures.WHISPER_SHA },
            )
        } else {
            ParsedModelCatalog(assets = assets, packs = emptyList())
        }
    }

    private fun emptyDownloadResult() =
        DownloadModelsResult(
            allModels = emptyMap(),
            modelsToDownload = emptyList(),
            scanResult = ModelScanResult(emptyList(), emptyMap(), true),
            availableToRedownload = emptyList(),
        )

    private fun createMockAsset(
        sha: String,
        fileName: String,
        source: DownloadSource,
    ): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("1"),
                    huggingFaceModelName = "user/repo",
                    remoteFileName = fileName,
                    localFileName = fileName,
                    sha256 = sha,
                    sizeInBytes = 1000L,
                    modelFileFormat = ModelFileFormat.GGUF,
                    source = source,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        id = LocalModelConfigurationId("config-1"),
                        localModelId = LocalModelId("1"),
                        displayName = "Test Config",
                        maxTokens = 2048,
                        contextWindow = 4096,
                        temperature = 0.7,
                        topP = 0.95,
                        topK = 40,
                        repetitionPenalty = 1.1,
                        systemPrompt = "You are helpful.",
                        defaultAssignments = listOf(ModelType.MAIN),
                    ),
                ),
        )

    @Test
    fun `DL-002 Gen2 startup result includes SD15 and excludes SDXL and Juggernaut`() =
        runTest {
            capabilityPort.capabilities =
                com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities(
                    snapdragonTier = SnapdragonTier.GEN2,
                    npuAvailable = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15NpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15CpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    sdxlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    juggernautXlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    recommendedBackend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId.SD15_QNN,
                    diagnostics = emptyList(),
                )

            val parsedCatalog = ModelPackTestFixtures.parsedCatalogWithAllThreeImagePacks()

            modelConfigFetcher.parsedCatalogResult = Result.success(parsedCatalog)

            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = emptyList(),
                    modelsToDownload = listOf(ModelPackTestFixtures.diffusionAsset()),
                    scanResult = ModelScanResult(emptyList(), emptyMap(), false),
                )

            val result = useCase()

            val call = checkModelsUseCase.calls.last()
            val utilityTypes = call.utilityAssets.map { it.metadata.utilityType }.toSet()
            val utilityShas = call.utilityAssets.map { it.metadata.sha256 }.toSet()

            // Optional packs never gate startup (modelsToDownload contains essentials only).
            assertTrue(result.modelsToDownload.isEmpty())
            // checkModelsUseCase still scans only eligible tier packs for on-disk registry sync.
            assertTrue(UtilityType.SD15_QNN_PACK in utilityTypes)
            assertFalse(UtilityType.SDXL_QNN_PACK in utilityTypes)
            assertFalse(ModelPackTestFixtures.SDXL_QNN_PACK_SHA in utilityShas)
            assertFalse(UtilityType.JUGGERNAUT_XL_QNN_PACK in utilityTypes)
            assertFalse(ModelPackTestFixtures.JUGGERNAUT_QNN_PACK_SHA in utilityShas)
        }

    @Test
    fun `DL-003 Gen3+ startup result includes SD15 SDXL and Juggernaut eligible pack files`() =
        runTest {
            capabilityPort.capabilities =
                com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities(
                    snapdragonTier = SnapdragonTier.GEN3_PLUS,
                    npuAvailable = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15NpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15CpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    sdxlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    juggernautXlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    recommendedBackend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId.SD15_QNN,
                    diagnostics = emptyList(),
                )

            val parsedCatalog = ModelPackTestFixtures.parsedCatalogWithAllThreeImagePacks()

            modelConfigFetcher.parsedCatalogResult = Result.success(parsedCatalog)

            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = emptyList(),
                    modelsToDownload =
                        listOf(
                            ModelPackTestFixtures.diffusionAsset(),
                            ModelPackTestFixtures.sdxlDiffusionAsset(),
                            ModelPackTestFixtures.juggernautDiffusionAsset(),
                        ),
                    scanResult = ModelScanResult(emptyList(), emptyMap(), false),
                )

            val result = useCase()

            val utilityTypes =
                checkModelsUseCase.calls
                    .last()
                    .utilityAssets
                    .map { it.metadata.utilityType }
                    .toSet()

            // Optional image packs never enter the startup download queue.
            assertTrue(result.modelsToDownload.isEmpty())
            // checkModelsUseCase scans all three eligible packs on Gen3+ for on-disk sync.
            assertTrue(UtilityType.SD15_QNN_PACK in utilityTypes)
            assertTrue(UtilityType.SDXL_QNN_PACK in utilityTypes)
            assertTrue(UtilityType.JUGGERNAUT_XL_QNN_PACK in utilityTypes)
            assertTrue(capabilityPort.getCapabilitiesCallCount >= 1)
        }

    @Test
    fun `DL-017 diffusion member dropped from the slot map is still scanned for download`() =
        runTest {
            // Gen3+ device: SDXL wins the single IMAGE_GENERATION slot, so the SD15
            // diffusion GGUF must flow through the scan as a pack member asset.
            capabilityPort.capabilities =
                com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities(
                    snapdragonTier = SnapdragonTier.GEN3_PLUS,
                    npuAvailable = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15NpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15CpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    sdxlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    juggernautXlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    recommendedBackend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId.SD15_QNN,
                    diagnostics = emptyList(),
                )

            val parsedCatalog = ModelPackTestFixtures.parsedCatalogWithAllThreeImagePacks()

            modelConfigFetcher.parsedCatalogResult = Result.success(parsedCatalog)

            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = emptyList(),
                    modelsToDownload = listOf(ModelPackTestFixtures.diffusionAsset()),
                    scanResult = ModelScanResult(emptyList(), emptyMap(), false),
                )

            useCase()

            val call = checkModelsUseCase.calls.last()
            // SDXL holds the IMAGE_GENERATION slot.
            assertEquals(
                ModelPackTestFixtures.SDXL_DIFFUSION_SHA,
                call.expectedModels[ModelType.IMAGE_GENERATION]?.metadata?.sha256,
            )
            // The losing SD15 diffusion member is still passed to the scan.
            val scannedShas = call.utilityAssets.map { it.metadata.sha256 }.toSet()
            assertTrue(ModelPackTestFixtures.DIFFUSION_SHA in scannedShas)
        }

    @Test
    fun `DL-004 API IMAGE_GENERATION suppresses SD15 and SDXL but not Juggernaut`() =
        runTest {
            capabilityPort.capabilities =
                com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities(
                    snapdragonTier = SnapdragonTier.GEN3_PLUS,
                    npuAvailable = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15NpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15CpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    sdxlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    juggernautXlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    recommendedBackend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId.SD15_QNN,
                    diagnostics = emptyList(),
                )

            val apiConfig = activeConfig(isLocal = false)
            activeModelProvider.configurationsByType[ModelType.IMAGE_GENERATION] = apiConfig

            val parsedCatalog = ModelPackTestFixtures.parsedCatalogWithAllThreeImagePacks()

            modelConfigFetcher.parsedCatalogResult = Result.success(parsedCatalog)

            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = emptyList(),
                    modelsToDownload = listOf(ModelPackTestFixtures.juggernautDiffusionAsset()),
                    scanResult = ModelScanResult(emptyList(), emptyMap(), false),
                )

            val result = useCase()

            val call = checkModelsUseCase.calls.last()
            val utilityTypes = call.utilityAssets.map { it.metadata.utilityType }.toSet()
            val expectedShas =
                call.expectedModels.values
                    .map { it.metadata.sha256 }
                    .toSet()

            // Startup scan checks only the Juggernaut diffusion slot asset for on-disk sync.
            assertFalse(ModelPackTestFixtures.DIFFUSION_SHA in expectedShas)
            assertFalse(ModelPackTestFixtures.SDXL_DIFFUSION_SHA in expectedShas)
            assertTrue(ModelPackTestFixtures.JUGGERNAUT_DIFFUSION_SHA in expectedShas)
            // Optional packs never appear in startup modelsToDownload.
            assertTrue(result.modelsToDownload.isEmpty())
            // utilityAssets contains no SD15_QNN_PACK or SDXL_QNN_PACK but keeps JUGGERNAUT_XL_QNN_PACK.
            assertFalse(UtilityType.SD15_QNN_PACK in utilityTypes)
            assertFalse(UtilityType.SDXL_QNN_PACK in utilityTypes)
            assertTrue(UtilityType.JUGGERNAUT_XL_QNN_PACK in utilityTypes)
        }

    @Test
    fun `DL-014 API IMAGE_EDIT suppresses Juggernaut but not SD15 or SDXL`() =
        runTest {
            capabilityPort.capabilities =
                com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities(
                    snapdragonTier = SnapdragonTier.GEN3_PLUS,
                    npuAvailable = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15NpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15CpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    sdxlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    juggernautXlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    recommendedBackend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId.SD15_QNN,
                    diagnostics = emptyList(),
                )

            val apiConfig = activeConfig(isLocal = false)
            activeModelProvider.configurationsByType[ModelType.IMAGE_EDIT] = apiConfig

            val parsedCatalog = ModelPackTestFixtures.parsedCatalogWithAllThreeImagePacks()

            modelConfigFetcher.parsedCatalogResult = Result.success(parsedCatalog)

            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = emptyList(),
                    modelsToDownload = emptyList(),
                    scanResult = ModelScanResult(emptyList(), emptyMap(), false),
                )

            useCase()

            val call = checkModelsUseCase.calls.last()
            val expectedShas =
                call.expectedModels.values
                    .map { it.metadata.sha256 }
                    .toSet()
            val utilityTypes = call.utilityAssets.map { it.metadata.utilityType }.toSet()
            val utilityShas = call.utilityAssets.map { it.metadata.sha256 }.toSet()

            assertFalse(ModelPackTestFixtures.JUGGERNAUT_DIFFUSION_SHA in expectedShas)
            assertFalse(UtilityType.JUGGERNAUT_XL_QNN_PACK in utilityTypes)
            assertFalse(ModelPackTestFixtures.JUGGERNAUT_QNN_PACK_SHA in utilityShas)
            // Slot map holds one IMAGE_GENERATION default; both image-gen pack utilities remain eligible.
            assertTrue(ModelPackTestFixtures.SDXL_DIFFUSION_SHA in expectedShas)
            assertTrue(UtilityType.SD15_QNN_PACK in utilityTypes)
            assertTrue(UtilityType.SDXL_QNN_PACK in utilityTypes)
        }

    @Test
    @DisplayName("CAP-008 insufficient RAM startup excludes SD15 and SDXL pack downloads")
    fun cap008_insufficientRamStartupExcludesAllImagePackDownloads() =
        runTest {
            capabilityPort.capabilities =
                com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities(
                    snapdragonTier = SnapdragonTier.GEN3_PLUS,
                    npuAvailable = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15NpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    sd15CpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    sdxlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    recommendedBackend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.NONE,
                    recommendedModelId = null,
                    diagnostics = listOf("Insufficient RAM for local diffusion (need >= 8 GiB)."),
                )

            val parsedCatalog = ModelPackTestFixtures.parsedCatalogWithSdxl()

            modelConfigFetcher.parsedCatalogResult = Result.success(parsedCatalog)

            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = emptyList(),
                    modelsToDownload = emptyList(),
                    scanResult = ModelScanResult(emptyList(), emptyMap(), false),
                )

            useCase()

            val call = checkModelsUseCase.calls.last()
            val expectedShas =
                call.expectedModels.values
                    .map { it.metadata.sha256 }
                    .toSet()
            val utilityTypes = call.utilityAssets.map { it.metadata.utilityType }.toSet()
            val utilityShas = call.utilityAssets.map { it.metadata.sha256 }.toSet()

            assertFalse(ModelPackTestFixtures.DIFFUSION_SHA in expectedShas)
            assertFalse(ModelPackTestFixtures.SDXL_DIFFUSION_SHA in expectedShas)
            assertFalse(UtilityType.SD15_QNN_PACK in utilityTypes)
            assertFalse(UtilityType.SDXL_QNN_PACK in utilityTypes)
            assertFalse(ModelPackTestFixtures.SDXL_QNN_PACK_SHA in utilityShas)
        }

    @Test
    @DisplayName("DL-015 Gen2 on-disk Juggernaut is not registry-synced at init")
    fun dl015_gen2OnDiskJuggernautIsNotRegistrySyncedAtInit() =
        runTest {
            capabilityPort.capabilities =
                com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities(
                    snapdragonTier = SnapdragonTier.GEN2,
                    npuAvailable = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15NpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.YES,
                    sd15CpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    sdxlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    juggernautXlNpuSupported = com.browntowndev.enclave.domain.model.media.LocalImageGenTriState.NO,
                    recommendedBackend = com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind.QNN_NPU,
                    recommendedModelId = com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId.SD15_QNN,
                    diagnostics = emptyList(),
                )

            val parsedCatalog = ModelPackTestFixtures.parsedCatalogWithAllThreeImagePacks()

            modelConfigFetcher.parsedCatalogResult = Result.success(parsedCatalog)
            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = emptyList(),
                    modelsToDownload = emptyList(),
                    scanResult = ModelScanResult(emptyList(), emptyMap(), false),
                )

            useCase()

            assertTrue(
                syncLocalModelRegistryUseCase.calls.none {
                    it.modelType == ModelType.IMAGE_EDIT &&
                        it.asset.metadata.sha256 == ModelPackTestFixtures.JUGGERNAUT_DIFFUSION_SHA
                },
            )
            assertTrue(
                syncLocalModelRegistryUseCase.calls.none {
                    it.modelType == ModelType.IMAGE_GENERATION &&
                        it.asset.metadata.sha256 == ModelPackTestFixtures.JUGGERNAUT_DIFFUSION_SHA
                },
            )
        }

    @Test
    fun `ENC-859 returning launch with API image slots and absent local packs yields no missing essentials`() =
        runTest {
            val whisper = ModelPackTestFixtures.whisperAsset()
            val juggernaut = ModelPackTestFixtures.juggernautDiffusionAsset()
            val juggernautQnn = ModelPackTestFixtures.juggernautQnnPackUtilityAsset()
            val catalog =
                ParsedModelCatalog(
                    assets = listOf(whisper, juggernaut, juggernautQnn),
                    packs = listOf(ModelPackTestFixtures.juggernautPack()),
                )
            modelConfigFetcher.parsedCatalogResult = Result.success(catalog)
            activeModelProvider.configurationsByType[ModelType.IMAGE_GENERATION] = activeConfig(isLocal = false)
            activeModelProvider.configurationsByType[ModelType.IMAGE_EDIT] = activeConfig(isLocal = false)

            // Whisper is present on disk, while optional Juggernaut pack members are absent.
            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = mapOf(ModelType.IMAGE_EDIT to juggernaut),
                    utilityAssets = listOf(whisper, juggernautQnn),
                    modelsToDownload = listOf(juggernaut, juggernautQnn),
                    scanResult = ModelScanResult(listOf(juggernaut, juggernautQnn), emptyMap(), false),
                )

            val result = useCase()

            assertFalse(result.hasMissingEssentials)
            assertTrue(result.modelsToDownload.isEmpty())
            assertTrue(result.scanResult.allValid)
            assertEquals(listOf(whisper), result.utilityAssets)
            assertTrue(modelDownloadOrchestrator.initializeCalls.last().modelsToDownload.isEmpty())
        }

    @Test
    fun `ENC-859 missing essential asset surfaces only essentials in startup modelsToDownload`() =
        runTest {
            val whisper = ModelPackTestFixtures.whisperAsset()
            val juggernaut = ModelPackTestFixtures.juggernautDiffusionAsset()
            val juggernautQnn = ModelPackTestFixtures.juggernautQnnPackUtilityAsset()
            val catalog =
                ParsedModelCatalog(
                    assets = listOf(whisper, juggernaut, juggernautQnn),
                    packs = listOf(ModelPackTestFixtures.juggernautPack()),
                )
            modelConfigFetcher.parsedCatalogResult = Result.success(catalog)

            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = mapOf(ModelType.IMAGE_EDIT to juggernaut),
                    utilityAssets = listOf(whisper, juggernautQnn),
                    modelsToDownload = listOf(whisper, juggernaut, juggernautQnn),
                    scanResult = ModelScanResult(listOf(whisper, juggernaut, juggernautQnn), emptyMap(), false),
                )

            val result = useCase()

            assertTrue(result.hasMissingEssentials)
            assertEquals(listOf(whisper), result.modelsToDownload)
            assertEquals(listOf(whisper), modelDownloadOrchestrator.initializeCalls.last().modelsToDownload)
        }

    @Test
    fun `ENC-858 declined optional pack is excluded from startup check while essentials stay checked`() =
        runTest {
            val whisper = ModelPackTestFixtures.whisperAsset()
            val sd15Diffusion = ModelPackTestFixtures.diffusionAsset()
            val sd15Qnn = ModelPackTestFixtures.sd15QnnPackUtilityAsset()
            val catalog =
                ParsedModelCatalog(
                    assets = listOf(whisper, sd15Diffusion, sd15Qnn),
                    packs = listOf(ModelPackTestFixtures.sd15Pack()),
                )
            modelConfigFetcher.parsedCatalogResult = Result.success(catalog)
            optionalPackDecisionPort.setDecision(ModelPackTestFixtures.PACK_ID, OptionalPackDecision.DECLINED)
            checkModelsUseCase.result =
                DownloadModelsResult(
                    allModels = emptyMap(),
                    utilityAssets = listOf(whisper),
                    modelsToDownload = listOf(whisper),
                    scanResult = ModelScanResult(listOf(whisper), emptyMap(), false),
                )

            val result = useCase()

            val lastCall = checkModelsUseCase.calls.last()
            assertTrue(lastCall.expectedModels.isEmpty())
            assertEquals(listOf(whisper), lastCall.utilityAssets)
            assertTrue(result.hasMissingEssentials)
            assertEquals(listOf(whisper), result.modelsToDownload)
        }
}
