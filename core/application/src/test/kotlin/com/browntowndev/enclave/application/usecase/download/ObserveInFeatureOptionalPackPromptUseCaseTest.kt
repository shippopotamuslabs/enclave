package com.browntowndev.enclave.application.usecase.download

import app.cash.turbine.test
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCaseImpl
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeModelPackVerifierPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.core.testing.download.optionalChatAsset
import com.browntowndev.enclave.core.testing.FakeModelFileScanner
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.DownloadState
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.FeaturePackScope
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.InFeaturePackOfferKind
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackMemberStatus
import com.browntowndev.enclave.domain.model.download.ModelPackRole
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ObserveInFeatureOptionalPackPromptUseCaseTest {
    private lateinit var modelConfigFetcher: FakeModelConfigFetcher
    private lateinit var defaultModelPort: FakeDefaultModelPort
    private lateinit var localModelPort: FakeLocalModelPort
    private lateinit var modelFileScanner: FakeModelFileScanner
    private lateinit var modelPackVerifier: FakeModelPackVerifierPort
    private lateinit var capabilityPort: FakeLocalImageGenerationCapability
    private lateinit var decisionPort: FakeOptionalPackDecisionPort
    private lateinit var orchestrator: FakeModelDownloadOrchestrator
    private lateinit var useCase: ObserveInFeatureOptionalPackPromptUseCase

    @BeforeEach
    fun setup() {
        modelConfigFetcher = FakeModelConfigFetcher()
        defaultModelPort = FakeDefaultModelPort()
        localModelPort = FakeLocalModelPort()
        modelFileScanner = FakeModelFileScanner()
        modelPackVerifier = FakeModelPackVerifierPort()
        capabilityPort = FakeLocalImageGenerationCapability()
        decisionPort = FakeOptionalPackDecisionPort()
        orchestrator = FakeModelDownloadOrchestrator()

        capabilityPort.capabilities =
            capabilityPort.capabilities.copy(
                sdxlNpuSupported = LocalImageGenTriState.YES,
                sd15NpuSupported = LocalImageGenTriState.YES,
            )
        modelConfigFetcher.persistedCatalogResult = Result.success(ModelPackTestFixtures.parsedCatalogWithSdxl())

        val resolveCatalog = ResolveModelCatalogUseCase(modelConfigFetcher)
        useCase =
            ObserveInFeatureOptionalPackPromptUseCase(
                resolveModelCatalog = resolveCatalog,
                getDefaultModels = GetDefaultModelsUseCaseImpl(defaultModelPort),
                localModelPort = localModelPort,
                modelFileScanner = modelFileScanner,
                verifyModelPackCompleteness = VerifyModelPackCompletenessUseCase(modelPackVerifier, resolveCatalog, capabilityPort),
                capabilityPort = capabilityPort,
                optionalPackDecisionPort = decisionPort,
                observeFailedDownloadShas = ObserveFailedDownloadShasUseCase(orchestrator),
                modelDownloadOrchestrator = orchestrator,
            )
    }

    @Test
    fun `studio without configured image model offers eligible pack and hides when declined`() =
        runTest {
            useCase(FeaturePackScope.STUDIO).test {
                val initial = awaitItem()
                assertEquals(InFeaturePackOfferKind.OFFER_DOWNLOAD, initial?.kind)
                assertEquals(LocalImagePackIds.SDXL, initial?.packId)

                decisionPort.setDecision(initial!!.packId, OptionalPackDecision.DECLINED)
                assertNull(awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `studio with assigned local pack missing or hash failed surfaces repair offer`() =
        runTest {
            val sdxlAsset = ModelPackTestFixtures.parsedCatalogWithSdxl().packById(LocalImagePackIds.SDXL)!!.members.first().asset
            localModelPort.upsertLocalAsset(sdxlAsset)
            localModelPort.upsertLocalConfiguration(sdxlAsset.configurations.first())
            defaultModelPort.emitDefaults(
                listOf(
                    DefaultModelAssignment(
                        modelType = ModelType.IMAGE_GENERATION,
                        localConfigId = sdxlAsset.configurations.first().id,
                    ),
                ),
            )
            modelPackVerifier.completenessByPackId[LocalImagePackIds.SDXL] =
                ModelPackCompleteness(
                    packId = LocalImagePackIds.SDXL,
                    installedCount = 0,
                    totalCount = 1,
                    isComplete = false,
                    members =
                        listOf(
                            ModelPackMemberStatus(
                                role = ModelPackRole.DIFFUSION,
                                fileName = ModelPackTestFixtures.SDXL_DIFFUSION_FILE,
                                isVerifiedOnDisk = false,
                            ),
                        ),
                )
            orchestrator.downloadStateFlow.value =
                DownloadState(
                    status = DownloadStatus.ERROR,
                    errorMessage = "SHA-256 verification failed",
                    currentDownloads =
                        listOf(
                            FileProgress(
                                filename = ModelPackTestFixtures.SDXL_DIFFUSION_FILE,
                                sha256 = sdxlAsset.metadata.sha256,
                                bytesDownloaded = 100L,
                                totalBytes = sdxlAsset.metadata.sizeInBytes,
                                status = FileStatus.FAILED,
                            ),
                        ),
                )

            useCase(FeaturePackScope.STUDIO).test {
                val prompt = awaitItem()
                assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
                assertEquals(LocalImagePackIds.SDXL, prompt?.packId)
                assertEquals(listOf(ModelType.IMAGE_GENERATION), prompt?.affectedSlots)
                assertEquals("SHA-256 verification failed", prompt?.errorMessage)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `chat without configured chat model offers catalog optional chat model and stays silent on BYOK`() =
        runTest {
            val chatAsset =
                optionalChatAsset(
                    id = "gemma-chat",
                    displayName = "Gemma 4 E4B",
                    huggingFaceModelName = "google/gemma-4",
                    remoteFileName = "gemma-4.litertlm",
                    localFileName = "gemma-4.litertlm",
                    sha256 = "sha-gemma-chat",
                    sizeInBytes = 3_486_040_064L,
                    modelFileFormat = ModelFileFormat.LITERTLM,
                    configurations = gemmaChatConfigurations,
                )
            modelConfigFetcher.persistedCatalogResult =
                Result.success(
                    ParsedModelCatalog(
                        assets = listOf(chatAsset),
                        packs = emptyList(),
                    ),
                )

            useCase(FeaturePackScope.CHAT).test {
                val offered = awaitItem()
                assertEquals(InFeaturePackOfferKind.OFFER_DOWNLOAD, offered?.kind)
                assertEquals("asset:gemma-4.litertlm", offered?.packId)

                defaultModelPort.emitDefaults(
                    listOf(
                        DefaultModelAssignment(
                            modelType = ModelType.FAST,
                            apiConfigId = ApiModelConfigurationId("byok-fast"),
                        ),
                    ),
                )
                assertNull(awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `chat with assigned local model missing on disk surfaces repair offer with affected slots`() =
        runTest {
            val chatAsset =
                optionalChatAsset(
                    id = "gemma-chat",
                    displayName = "Gemma 4 E4B",
                    huggingFaceModelName = "google/gemma-4",
                    remoteFileName = "gemma-4.litertlm",
                    localFileName = "gemma-4.litertlm",
                    sha256 = "sha-gemma-chat",
                    sizeInBytes = 3_486_040_064L,
                    modelFileFormat = ModelFileFormat.LITERTLM,
                    configurations = gemmaChatConfigurations,
                )
            localModelPort.upsertLocalAsset(chatAsset)
            val configId = localModelPort.upsertLocalConfiguration(chatAsset.configurations.first())
            defaultModelPort.emitDefaults(
                listOf(
                    DefaultModelAssignment(modelType = ModelType.FAST, localConfigId = configId),
                    DefaultModelAssignment(modelType = ModelType.MAIN, localConfigId = configId),
                ),
            )
            modelFileScanner.scanResult =
                ModelScanResult(
                    missingModels = listOf(chatAsset),
                    partialDownloads = emptyMap(),
                    allValid = false,
                )

            useCase(FeaturePackScope.CHAT).test {
                val prompt = awaitItem()
                assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
                assertEquals(listOf(ModelType.FAST, ModelType.MAIN), prompt?.affectedSlots)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `studio broken slot excludes healthy sibling slot and healthy pack member from cleanup`() =
        runTest {
            val catalog = ModelPackTestFixtures.parsedCatalogWithSdxl()
            val sdxlAsset = ModelPackTestFixtures.sdxlDiffusionAsset()
            val sd15Asset = ModelPackTestFixtures.diffusionAsset()
            localModelPort.upsertLocalAsset(sdxlAsset)
            val sdxlConfigId = localModelPort.upsertLocalConfiguration(sdxlAsset.configurations.first())
            localModelPort.upsertLocalAsset(sd15Asset)
            val sd15ConfigId = localModelPort.upsertLocalConfiguration(sd15Asset.configurations.first())
            modelConfigFetcher.persistedCatalogResult = Result.success(catalog)
            defaultModelPort.emitDefaults(
                listOf(
                    DefaultModelAssignment(modelType = ModelType.IMAGE_GENERATION, localConfigId = sdxlConfigId),
                    DefaultModelAssignment(modelType = ModelType.IMAGE_EDIT, localConfigId = sd15ConfigId),
                ),
            )
            modelPackVerifier.completenessByPackId[LocalImagePackIds.SDXL] =
                ModelPackCompleteness(
                    packId = LocalImagePackIds.SDXL,
                    installedCount = 1,
                    totalCount = 2,
                    isComplete = false,
                    members =
                        listOf(
                            ModelPackMemberStatus(
                                role = ModelPackRole.DIFFUSION,
                                fileName = ModelPackTestFixtures.SDXL_DIFFUSION_FILE,
                                isVerifiedOnDisk = false,
                            ),
                            ModelPackMemberStatus(
                                role = ModelPackRole.TEXT_ENCODER,
                                fileName = ModelPackTestFixtures.SD15_QNN_PACK_FILE,
                                isVerifiedOnDisk = true,
                            ),
                        ),
                )
            modelPackVerifier.completenessByPackId[LocalImagePackIds.SD15] =
                ModelPackCompleteness(
                    packId = LocalImagePackIds.SD15,
                    installedCount = 1,
                    totalCount = 1,
                    isComplete = true,
                    members = emptyList(),
                )

            useCase(FeaturePackScope.STUDIO).test {
                val prompt = awaitItem()
                assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
                assertEquals(LocalImagePackIds.SDXL, prompt?.packId)
                assertEquals(listOf(ModelType.IMAGE_GENERATION), prompt?.affectedSlots)
                assertEquals(listOf(ModelPackTestFixtures.SDXL_DIFFUSION_FILE), prompt?.localFileNamesToClean)
                assertFalse(ModelPackTestFixtures.SD15_QNN_PACK_FILE in prompt?.localFileNamesToClean.orEmpty())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `chosen studio or chat pack already complete on disk returns null instead of re-offering`() =
        runTest {
            val catalog = ModelPackTestFixtures.parsedCatalogWithSdxl()
            val chatAsset =
                optionalChatAsset(
                    id = "gemma-chat",
                    displayName = "Gemma 4 E4B",
                    huggingFaceModelName = "google/gemma-4",
                    remoteFileName = "gemma-4.litertlm",
                    localFileName = "gemma-4.litertlm",
                    sha256 = "sha-gemma-chat",
                    sizeInBytes = 3_486_040_064L,
                    modelFileFormat = ModelFileFormat.LITERTLM,
                    configurations = gemmaChatConfigurations,
                )
            modelConfigFetcher.persistedCatalogResult =
                Result.success(
                    ParsedModelCatalog(
                        assets = catalog.assets + chatAsset,
                        packs = catalog.packs,
                    ),
                )
            modelPackVerifier.completenessByPackId[LocalImagePackIds.SDXL] =
                ModelPackCompleteness(
                    packId = LocalImagePackIds.SDXL,
                    installedCount = 1,
                    totalCount = 1,
                    isComplete = true,
                    members = emptyList(),
                )
            modelFileScanner.scanResult =
                ModelScanResult(
                    missingModels = emptyList(),
                    partialDownloads = emptyMap(),
                    allValid = true,
                )
            decisionPort.setDecision(LocalImagePackIds.SDXL, OptionalPackDecision.CHOSEN)
            decisionPort.setDecision("asset:gemma-4.litertlm", OptionalPackDecision.CHOSEN)

            useCase(FeaturePackScope.STUDIO).test {
                assertNull(awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            useCase(FeaturePackScope.CHAT).test {
                assertNull(awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    private val gemmaChatConfigurations =
        listOf(
            LocalModelConfiguration(
                id = LocalModelConfigurationId("gemma-fast"),
                localModelId = LocalModelId("gemma-chat"),
                    displayName = "Gemma 4 E4B",
                maxTokens = 4096,
                contextWindow = 32768,
                temperature = 0.7,
                topP = 0.95,
                topK = 40,
                repetitionPenalty = 1.1,
                systemPrompt = "",
                defaultAssignments = listOf(ModelType.FAST),
            ),
        )
}
