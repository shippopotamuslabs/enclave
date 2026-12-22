package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.usecase.byok.ClearDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelPackUseCase
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeDownloadWorkSchedulerPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeModelFileScanner
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeModelPackVerifierPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import com.browntowndev.enclave.domain.model.download.ModelFileName
import com.browntowndev.enclave.domain.model.download.InFeatureOptionalPackPrompt
import com.browntowndev.enclave.domain.model.download.InFeaturePackOfferKind
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackMemberStatus
import com.browntowndev.enclave.domain.model.download.ModelPackRole
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ExecuteInFeaturePackActionUseCaseTest {
    private lateinit var decisionPort: FakeOptionalPackDecisionPort
    private lateinit var modelFileScanner: FakeModelFileScanner
    private lateinit var workScheduler: FakeDownloadWorkSchedulerPort
    private lateinit var defaultModelPort: FakeDefaultModelPort
    private lateinit var modelPackVerifier: FakeModelPackVerifierPort
    private lateinit var useCase: ExecuteInFeaturePackActionUseCase

    @BeforeEach
    fun setup() {
        decisionPort = FakeOptionalPackDecisionPort()
        modelFileScanner = FakeModelFileScanner()
        workScheduler = FakeDownloadWorkSchedulerPort()
        defaultModelPort = FakeDefaultModelPort()
        modelPackVerifier = FakeModelPackVerifierPort()
        val catalogFetcher =
            FakeModelConfigFetcher().apply {
                persistedCatalogResult = Result.success(ModelPackTestFixtures.parsedCatalogWithSdxl())
            }
        val resolveCatalog = ResolveModelCatalogUseCase(catalogFetcher)
        val reDownloadModelPack =
            ReDownloadModelPackUseCase(
                downloadWorkScheduler = workScheduler,
                verifyModelPackCompleteness = VerifyModelPackCompletenessUseCase(modelPackVerifier, resolveCatalog, FakeLocalImageGenerationCapability()),
                resolveModelCatalog = resolveCatalog,
                optionalPackDecisionPort = decisionPort,
            )
        useCase =
            ExecuteInFeaturePackActionUseCase(
                optionalPackDecisionPort = decisionPort,
                modelFileScanner = modelFileScanner,
                downloadWorkScheduler = workScheduler,
                clearDefaultModel = ClearDefaultModelUseCase(defaultModelPort),
                reDownloadModelPack = reDownloadModelPack,
            )
    }

    @Test
    fun `startDownload persists CHOSEN and enqueues standalone chat download`() =
        runTest {
            val prompt =
                InFeatureOptionalPackPrompt(
                    packId = "asset:gemma-4.litertlm",
                    displayName = "Gemma 4 E4B",
                    totalBytes = 3_486_040_064L,
                    kind = InFeaturePackOfferKind.OFFER_DOWNLOAD,
                    affectedSlots = emptyList(),
                    fileSpecs =
                        listOf(
                            DownloadFileSpec(
                                remoteFileName = "gemma-4.litertlm",
                                localFileName = "gemma-4.litertlm",
                                sha256 = "sha-gemma",
                                sizeInBytes = 3_486_040_064L,
                            ),
                        ),
                    localFileNamesToClean = listOf("gemma-4.litertlm"),
                )

            useCase.startDownload(prompt).getOrThrow()

            assertEquals(OptionalPackDecision.CHOSEN, decisionPort.getDecision("asset:gemma-4.litertlm"))
            assertEquals(1, workScheduler.enqueued.size)
            assertEquals("sha-gemma", workScheduler.enqueued.single().files.single().sha256)
        }

    @Test
    fun `declineOffer persists DECLINED matching download screen decision`() =
        runTest {
            useCase.declineOffer(LocalImagePackIds.SDXL).getOrThrow()
            assertEquals(OptionalPackDecision.DECLINED, decisionPort.getDecision(LocalImagePackIds.SDXL))
        }

    @Test
    fun `repairPack deletes corrupt files cleans temps and enqueues re-download`() =
        runTest {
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
            val prompt =
                InFeatureOptionalPackPrompt(
                    packId = LocalImagePackIds.SDXL,
                    displayName = ModelPackTestFixtures.SDXL_PACK_DISPLAY,
                    totalBytes = 3_504_486_107L,
                    kind = InFeaturePackOfferKind.REPAIR_PACK,
                    affectedSlots = listOf(ModelType.IMAGE_GENERATION),
                    fileSpecs = emptyList(),
                    localFileNamesToClean = listOf(ModelPackTestFixtures.SDXL_DIFFUSION_FILE),
                )

            useCase.repairPack(prompt).getOrThrow()

            assertEquals(
                listOf(ModelFileName(ModelPackTestFixtures.SDXL_DIFFUSION_FILE)),
                modelFileScanner.deletedFileNames,
            )
            assertEquals(1, workScheduler.cleanupCount)
            assertEquals(1, workScheduler.enqueued.size)
            assertEquals(OptionalPackDecision.CHOSEN, decisionPort.getDecision(LocalImagePackIds.SDXL))
        }

    @Test
    fun `unassignBrokenPack clears affected slots and writes DECLINED`() =
        runTest {
            defaultModelPort.emitDefaults(
                listOf(
                    DefaultModelAssignment(modelType = ModelType.FAST, localConfigId = LocalModelConfigurationId("c1")),
                    DefaultModelAssignment(modelType = ModelType.THINKING, localConfigId = LocalModelConfigurationId("c1")),
                ),
            )
            val prompt =
                InFeatureOptionalPackPrompt(
                    packId = "asset:gemma-4.litertlm",
                    displayName = "Gemma 4 E4B",
                    totalBytes = 100L,
                    kind = InFeaturePackOfferKind.REPAIR_PACK,
                    affectedSlots = listOf(ModelType.FAST, ModelType.THINKING),
                    fileSpecs = emptyList(),
                    localFileNamesToClean = listOf("gemma-4.litertlm"),
                )

            useCase.unassignBrokenPack(prompt).getOrThrow()

            assertNull(defaultModelPort.getDefault(ModelType.FAST))
            assertNull(defaultModelPort.getDefault(ModelType.THINKING))
            assertTrue(decisionPort.getDecision("asset:gemma-4.litertlm") == OptionalPackDecision.DECLINED)
        }
}
