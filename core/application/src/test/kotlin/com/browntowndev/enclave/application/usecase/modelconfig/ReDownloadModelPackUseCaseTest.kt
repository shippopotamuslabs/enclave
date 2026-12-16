package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.core.testing.FakeDownloadWorkSchedulerPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeModelPackVerifierPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackMemberStatus
import com.browntowndev.enclave.domain.model.download.ModelPackRole
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class ReDownloadModelPackUseCaseTest {
    private lateinit var downloadWorkScheduler: FakeDownloadWorkSchedulerPort
    private lateinit var modelPackVerifier: FakeModelPackVerifierPort
    private lateinit var optionalPackDecisionPort: FakeOptionalPackDecisionPort
    private lateinit var useCase: ReDownloadModelPackUseCase

    @BeforeEach
    fun setup() {
        downloadWorkScheduler = FakeDownloadWorkSchedulerPort()
        modelPackVerifier = FakeModelPackVerifierPort()
        optionalPackDecisionPort = FakeOptionalPackDecisionPort()
        val modelConfigFetcher =
            FakeModelConfigFetcher().apply {
                persistedCatalogResult = Result.success(ModelPackTestFixtures.parsedCatalog())
            }
        val resolveModelCatalog = ResolveModelCatalogUseCase(modelConfigFetcher)
        useCase =
            ReDownloadModelPackUseCase(
                downloadWorkScheduler,
                VerifyModelPackCompletenessUseCase(modelPackVerifier, resolveModelCatalog, FakeLocalImageGenerationCapability()),
                resolveModelCatalog,
                optionalPackDecisionPort,
            )
    }

    @Test
    @DisplayName("MPK-009 Re-download enqueues only missing pack member")
    fun mpk009_reDownloadEnqueuesOnlyMissingMember() =
        runTest {
            optionalPackDecisionPort.setDecision(ModelPackTestFixtures.PACK_ID, OptionalPackDecision.DECLINED)
            modelPackVerifier.completenessByPackId[ModelPackTestFixtures.PACK_ID] =
                ModelPackCompleteness(
                    packId = ModelPackTestFixtures.PACK_ID,
                    installedCount = 0,
                    totalCount = 1,
                    isComplete = false,
                    members =
                        listOf(
                            member(ModelPackTestFixtures.DIFFUSION_FILE, false),
                        ),
                )

            val scheduled = useCase(ModelPackTestFixtures.PACK_ID).getOrThrow()

            assertEquals(OptionalPackDecision.CHOSEN, optionalPackDecisionPort.getDecision(ModelPackTestFixtures.PACK_ID))
            assertEquals(1, scheduled.size)
            assertEquals(1, downloadWorkScheduler.enqueued.size)
            assertFalse(downloadWorkScheduler.enqueued.single().isLocalOnly)
            assertEquals(
                ModelPackTestFixtures.DIFFUSION_FILE,
                downloadWorkScheduler.enqueued
                    .single()
                    .files
                    .single()
                    .remoteFileName,
            )
        }

    @Test
    @DisplayName("MPK-021 Re-download must not enqueue verified members")
    fun mpk021_reDownloadDoesNotEnqueueWhenComplete() =
        runTest {
            optionalPackDecisionPort.setDecision(ModelPackTestFixtures.PACK_ID, OptionalPackDecision.DECLINED)
            modelPackVerifier.completenessByPackId[ModelPackTestFixtures.PACK_ID] =
                ModelPackCompleteness(
                    packId = ModelPackTestFixtures.PACK_ID,
                    installedCount = 1,
                    totalCount = 1,
                    isComplete = true,
                    members = emptyList(),
                )

            val scheduled = useCase(ModelPackTestFixtures.PACK_ID).getOrThrow()

            assertTrue(scheduled.isEmpty())
            assertTrue(downloadWorkScheduler.enqueued.isEmpty())
            assertEquals(OptionalPackDecision.CHOSEN, optionalPackDecisionPort.getDecision(ModelPackTestFixtures.PACK_ID))
        }

    @Test
    fun `unzip-only path schedules local install without network download when source zip is on disk`() =
        runTest {
            optionalPackDecisionPort.setDecision(ModelPackTestFixtures.PACK_ID, OptionalPackDecision.NOT_CHOSEN)
            modelPackVerifier.completenessByPackId[ModelPackTestFixtures.PACK_ID] =
                ModelPackCompleteness(
                    packId = ModelPackTestFixtures.PACK_ID,
                    installedCount = 0,
                    totalCount = 1,
                    isComplete = false,
                    members =
                        listOf(
                            ModelPackMemberStatus(
                                role = ModelPackRole.DIFFUSION,
                                fileName = ModelPackTestFixtures.DIFFUSION_FILE,
                                isVerifiedOnDisk = false,
                                isSourceZipPresentOnDisk = true,
                                sourceZipSha256 = "local-zip-sha",
                            ),
                        ),
                )

            val scheduled = useCase(ModelPackTestFixtures.PACK_ID).getOrThrow()

            assertEquals(1, scheduled.size)
            val request = downloadWorkScheduler.enqueued.single()
            assertTrue(request.isLocalOnly)
            assertTrue(request.files.isEmpty())
            assertEquals(listOf("local-zip-sha"), request.localInstallShas)
            assertEquals(OptionalPackDecision.CHOSEN, optionalPackDecisionPort.getDecision(ModelPackTestFixtures.PACK_ID))
        }

    @Test
    fun `unknown pack fails and preserves remembered DECLINED decision`() =
        runTest {
            optionalPackDecisionPort.setDecision("unknown-pack", OptionalPackDecision.DECLINED)

            val result = useCase("unknown-pack")

            assertTrue(result.isFailure)
            assertEquals(OptionalPackDecision.DECLINED, optionalPackDecisionPort.getDecision("unknown-pack"))
        }

    private fun member(
        fileName: String,
        verified: Boolean,
    ) = ModelPackMemberStatus(ModelPackRole.DIFFUSION, fileName, verified)
}
