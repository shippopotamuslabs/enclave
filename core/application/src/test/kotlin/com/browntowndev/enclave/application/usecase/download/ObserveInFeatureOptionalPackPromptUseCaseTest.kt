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
import com.browntowndev.enclave.core.testing.FakeModelFileScanner
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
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
import com.browntowndev.enclave.domain.model.download.PackRepairReason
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
            setHashFailureDownloadState(sdxlAsset)

            useCase(FeaturePackScope.STUDIO).test {
                val prompt = awaitItem()
                assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
                assertEquals(LocalImagePackIds.SDXL, prompt?.packId)
                assertEquals(listOf(ModelType.IMAGE_GENERATION), prompt?.affectedSlots)
                assertEquals("SHA-256 verification failed", prompt?.errorMessage)
                // Both classes present: hash reason is primary, both lists carry evidence.
                assertEquals(PackRepairReason.HASH_DOWNLOAD_FAILED, prompt?.evidence?.repairReason)
                assertEquals(listOf(ModelPackTestFixtures.SDXL_DIFFUSION_FILE), prompt?.evidence?.missingOrInvalidFileNames)
                assertEquals(listOf(ModelPackTestFixtures.SDXL_DIFFUSION_FILE), prompt?.evidence?.hashFailedArtifactFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.partialArtifactFileNames)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `studio assigned pack with zero-member completeness surfaces repair with files-missing reason`() =
        runTest {
            val sdxlAsset =
                requireNotNull(ModelPackTestFixtures.parsedCatalogWithSdxl().packById(LocalImagePackIds.SDXL)) {
                    "SDXL pack fixture missing"
                }.members.first().asset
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
            // Zero-member shape: incomplete, but no missing identifiers.
            modelPackVerifier.completenessByPackId[LocalImagePackIds.SDXL] =
                ModelPackCompleteness.fromMembers(packId = LocalImagePackIds.SDXL, members = emptyList())

            useCase(FeaturePackScope.STUDIO).test {
                val prompt = awaitItem()
                assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
                assertEquals(LocalImagePackIds.SDXL, prompt?.packId)
                assertEquals(PackRepairReason.FILES_MISSING_OR_INVALID, prompt?.evidence?.repairReason)
                assertEquals(emptyList<String>(), prompt?.evidence?.missingOrInvalidFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.hashFailedArtifactFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.partialArtifactFileNames)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `chosen studio pack with zero-member completeness surfaces repair with files-missing reason`() =
        runTest {
            // Zero-member shape: incomplete, but no missing identifiers.
            modelPackVerifier.completenessByPackId[LocalImagePackIds.SDXL] =
                ModelPackCompleteness.fromMembers(packId = LocalImagePackIds.SDXL, members = emptyList())
            decisionPort.setDecision(LocalImagePackIds.SDXL, OptionalPackDecision.CHOSEN)

            useCase(FeaturePackScope.STUDIO).test {
                val prompt = awaitItem()
                assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
                assertEquals(LocalImagePackIds.SDXL, prompt?.packId)
                assertEquals(PackRepairReason.FILES_MISSING_OR_INVALID, prompt?.evidence?.repairReason)
                assertEquals(emptyList<String>(), prompt?.evidence?.missingOrInvalidFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.hashFailedArtifactFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.partialArtifactFileNames)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `chat without configured chat model offers catalog optional chat model and stays silent on BYOK`() =
        runTest {
            val chatAsset =
                gemmaChatAsset()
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
                            modelType = ModelType.DEFAULT,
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
                gemmaChatAsset()
            localModelPort.upsertLocalAsset(chatAsset)
            val configId = localModelPort.upsertLocalConfiguration(chatAsset.configurations.first())
            defaultModelPort.emitDefaults(
                listOf(
                    DefaultModelAssignment(modelType = ModelType.DEFAULT, localConfigId = configId),
                    DefaultModelAssignment(modelType = ModelType.MAIN, localConfigId = configId),
                ),
            )
            modelFileScanner.scanResult =
                ModelScanResult(
                    missingModels = listOf(chatAsset),
                    partialDownloads = emptyMap(),
                    allValid = false,
                    missingOrInvalidFileNames = listOf("gemma-4.litertlm"),
                )

            useCase(FeaturePackScope.CHAT).test {
                val prompt = awaitItem()
                assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
                assertEquals(listOf(ModelType.DEFAULT, ModelType.MAIN), prompt?.affectedSlots)
                assertEquals(PackRepairReason.FILES_MISSING_OR_INVALID, prompt?.evidence?.repairReason)
                assertEquals(listOf("gemma-4.litertlm"), prompt?.evidence?.missingOrInvalidFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.hashFailedArtifactFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.partialArtifactFileNames)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `chat with assigned local model invalid on disk carries invalid evidence`() =
        runTest {
            val chatAsset = givenAssignedChatModel(gemmaChatAsset())
            modelFileScanner.scanResult =
                ModelScanResult(
                    missingModels = emptyList(),
                    partialDownloads = emptyMap(),
                    allValid = false,
                    invalidModels = listOf(chatAsset),
                    missingOrInvalidFileNames = listOf("gemma-4.litertlm"),
                )

            useCase(FeaturePackScope.CHAT).test {
                val prompt = awaitItem()
                assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
                assertEquals(PackRepairReason.FILES_MISSING_OR_INVALID, prompt?.evidence?.repairReason)
                assertEquals(listOf("gemma-4.litertlm"), prompt?.evidence?.missingOrInvalidFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.partialArtifactFileNames)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `chat with only mmproj missing carries only mmproj evidence but cleans all artifacts`() =
        runTest {
            val baseAsset = gemmaChatAsset()
            val chatAsset =
                givenAssignedChatModel(
                    baseAsset.copy(
                        metadata =
                            baseAsset.metadata.copy(
                                mmprojRemoteFileName = "mmproj.litertlm",
                                mmprojLocalFileName = "mmproj.litertlm",
                                mmprojSha256 = "mmproj-sha",
                                mmprojSizeInBytes = 100L,
                            ),
                    ),
                )
            modelFileScanner.scanResult =
                ModelScanResult(
                    missingModels = listOf(chatAsset),
                    partialDownloads = emptyMap(),
                    allValid = false,
                    missingOrInvalidFileNames = listOf("mmproj.litertlm"),
                )

            useCase(FeaturePackScope.CHAT).test {
                val prompt = awaitItem()
                assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
                assertEquals(PackRepairReason.FILES_MISSING_OR_INVALID, prompt?.evidence?.repairReason)
                assertEquals(listOf("mmproj.litertlm"), prompt?.evidence?.missingOrInvalidFileNames)
                assertEquals(listOf("gemma-4.litertlm", "mmproj.litertlm"), prompt?.localFileNamesToClean)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `chat with assigned local model partially downloaded carries partial evidence only`() =
        runTest {
            val chatAsset = givenAssignedChatModel(gemmaChatAsset())
            modelFileScanner.scanResult =
                ModelScanResult(
                    missingModels = emptyList(),
                    partialDownloads = mapOf("gemma-4.litertlm" to 100L),
                    allValid = false,
                )

            useCase(FeaturePackScope.CHAT).test {
                val prompt = awaitItem()
                assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
                assertEquals(PackRepairReason.FILES_MISSING_OR_INVALID, prompt?.evidence?.repairReason)
                assertEquals(listOf("gemma-4.litertlm"), prompt?.evidence?.partialArtifactFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.missingOrInvalidFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.hashFailedArtifactFileNames)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `chat with assigned local model hash failed carries hash evidence and hash reason`() =
        runTest {
            val chatAsset = givenAssignedChatModel(gemmaChatAsset())
            modelFileScanner.scanResult =
                ModelScanResult(
                    missingModels = emptyList(),
                    partialDownloads = emptyMap(),
                    allValid = true,
                )
            setHashFailureDownloadState(chatAsset)

            useCase(FeaturePackScope.CHAT).test {
                val prompt = awaitItem()
                assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
                assertEquals(PackRepairReason.HASH_DOWNLOAD_FAILED, prompt?.evidence?.repairReason)
                assertEquals(listOf("gemma-4.litertlm"), prompt?.evidence?.hashFailedArtifactFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.missingOrInvalidFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.partialArtifactFileNames)
                assertEquals("SHA-256 verification failed", prompt?.errorMessage)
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
                assertEquals(PackRepairReason.FILES_MISSING_OR_INVALID, prompt?.evidence?.repairReason)
                assertEquals(listOf(ModelPackTestFixtures.SDXL_DIFFUSION_FILE), prompt?.evidence?.missingOrInvalidFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.hashFailedArtifactFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.partialArtifactFileNames)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `chosen studio or chat pack already complete on disk returns null instead of re-offering`() =
        runTest {
            val catalog = ModelPackTestFixtures.parsedCatalogWithSdxl()
            val chatAsset =
                gemmaChatAsset()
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

    @Test
    fun `chosen chat candidate with failed sha and partial download carries hash reason with hash and partial evidence`() =
        runTest {
            val chatAsset = gemmaChatAsset()
            modelConfigFetcher.persistedCatalogResult =
                Result.success(
                    ParsedModelCatalog(
                        assets = listOf(chatAsset),
                        packs = emptyList(),
                    ),
                )
            decisionPort.setDecision("asset:gemma-4.litertlm", OptionalPackDecision.CHOSEN)
            modelFileScanner.scanResult =
                ModelScanResult(
                    missingModels = emptyList(),
                    partialDownloads = mapOf("gemma-4.litertlm" to 100L),
                    allValid = false,
                )
            setHashFailureDownloadState(chatAsset)

            useCase(FeaturePackScope.CHAT).test {
                val prompt = awaitItem()
                assertEquals(InFeaturePackOfferKind.REPAIR_PACK, prompt?.kind)
                assertEquals(PackRepairReason.HASH_DOWNLOAD_FAILED, prompt?.evidence?.repairReason)
                assertEquals(listOf("gemma-4.litertlm"), prompt?.evidence?.hashFailedArtifactFileNames)
                assertEquals(listOf("gemma-4.litertlm"), prompt?.evidence?.partialArtifactFileNames)
                assertEquals(emptyList<String>(), prompt?.evidence?.missingOrInvalidFileNames)
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun setHashFailureDownloadState(asset: LocalModelAsset) {
        orchestrator.downloadStateFlow.value =
            DownloadState(
                status = DownloadStatus.ERROR,
                errorMessage = "SHA-256 verification failed",
                currentDownloads =
                    listOf(
                        FileProgress(
                            filename = asset.metadata.localFileName,
                            sha256 = asset.metadata.sha256,
                            bytesDownloaded = 100L,
                            totalBytes = asset.metadata.sizeInBytes,
                            status = FileStatus.FAILED,
                        ),
                    ),
            )
    }

    private suspend fun givenAssignedChatModel(asset: LocalModelAsset): LocalModelAsset {
        localModelPort.upsertLocalAsset(asset)
        val configId = localModelPort.upsertLocalConfiguration(asset.configurations.first())
        defaultModelPort.emitDefaults(
            listOf(DefaultModelAssignment(modelType = ModelType.DEFAULT, localConfigId = configId)),
        )
        return asset
    }

    private fun gemmaChatAsset(): LocalModelAsset =
        ModelPackTestFixtures.optionalChatAsset(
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
                defaultAssignments = listOf(ModelType.DEFAULT),
            ),
        )
}
