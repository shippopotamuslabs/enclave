package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.core.testing.FakeDownloadWorkSchedulerPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadRequestKind
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.download.ScheduledDownload
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Tests for ReDownloadModelUseCase.
 * These tests verify the NEW expected behavior where:
 * - Re-download does NOT call restoreSoftDeletedModel() before bytes land
 * - Re-download returns ScheduledDownload with session info
 * - Re-download schedules via structured DownloadWorkRequest
 */
class ReDownloadModelUseCaseTest {
    private lateinit var localModelRepository: FakeLocalModelPort
    private lateinit var downloadWorkScheduler: FakeDownloadWorkSchedulerPort
    private lateinit var loggingPort: FakeLoggingPort
    private lateinit var modelConfigFetcher: FakeModelConfigFetcher
    private lateinit var optionalPackDecisionPort: FakeOptionalPackDecisionPort
    private lateinit var useCase: ReDownloadModelUseCase

    private val modelId = LocalModelId("test-model-id")
    private val sha256 = "abc123def456"

    private val softDeletedAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = modelId,
                    huggingFaceModelName = "test/model",
                    remoteFileName = "test.gguf",
                    localFileName = "test.gguf",
                    sha256 = sha256,
                    sizeInBytes = 1_000_000_000L,
                    modelFileFormat = ModelFileFormat.GGUF,
                    source = DownloadSource.HUGGING_FACE,
                ),
            configurations = emptyList(), // Soft-deleted - no configurations
        )

    @BeforeEach
    fun setup() {
        localModelRepository = FakeLocalModelPort()
        downloadWorkScheduler = FakeDownloadWorkSchedulerPort()
        // Default: no persisted catalog (historical failure), so existing
        // tests exercise the stored-metadata fallback.
        modelConfigFetcher = FakeModelConfigFetcher()
        optionalPackDecisionPort = FakeOptionalPackDecisionPort()

        useCase =
            ReDownloadModelUseCase(
                localModelRepository = localModelRepository,
                downloadWorkScheduler = downloadWorkScheduler,
                resolveModelCatalog = ResolveModelCatalogUseCase(modelConfigFetcher),
                optionalPackDecisionPort = optionalPackDecisionPort,
            )
    }

    @Test
    fun `invoke with non-existent model returns failure with IllegalStateException`() =
        runTest {
            // No soft-deleted model registered, so getAssetById returns null.

            val result = useCase(modelId)

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertTrue(result.exceptionOrNull()?.message?.contains("not found") == true)
        }

    /**
     * Scenario: does NOT call restoreSoftDeletedModel() before bytes land
     *
     * This is the CENTRAL CORRECTNESS BUG being fixed.
     * The old implementation called restoreSoftDeletedModel() BEFORE download.
     * The new implementation schedules the download pipeline and returns session metadata.
     * Restoration happens in DownloadFinalizeWorker AFTER bytes are verified.
     */
    @Test
    fun `does NOT call restoreSoftDeletedModel() before bytes land`() =
        runTest {
            // Given: Soft-deleted asset exists
            localModelRepository.registerSoftDeletedModel(modelId, softDeletedAsset)

            // When
            val result = useCase(modelId)

            // Then - restoreSoftDeletedModel was NOT called: the asset is still
            // soft-deleted and has not reappeared among the live assets.
            // This is the key correctness fix: no early restoration
            assertEquals(listOf(modelId), localModelRepository.getSoftDeletedModels().map { it.metadata.id })
            assertTrue(localModelRepository.getAllLocalAssets().isEmpty())

            assertTrue(result.isSuccess)
        }

    /**
     * Scenario: no repository mutation before bytes are downloaded
     *
     * Regression test for the central correctness bug.
     */
    @Test
    fun `no repository mutation before bytes are downloaded`() =
        runTest {
            // Given
            localModelRepository.registerSoftDeletedModel(modelId, softDeletedAsset)

            // When - scheduling happens, not completion
            val result = useCase(modelId)

            // Then - no repository mutations should have occurred
            assertTrue(result.isSuccess)

            // restoreSoftDeletedModel was NOT called (main mutation): the asset
            // is still soft-deleted.
            assertEquals(listOf(modelId), localModelRepository.getSoftDeletedModels().map { it.metadata.id })

            // upsertLocalAsset was NOT called (another mutation): no live assets.
            assertTrue(localModelRepository.getAllLocalAssets().isEmpty())
        }

    /**
     * Scenario: returns ScheduledDownload with session info for progress tracking
     */
    @Test
    fun `returns ScheduledDownload with session info`() =
        runTest {
            // Given
            localModelRepository.registerSoftDeletedModel(modelId, softDeletedAsset)

            // When
            val result = useCase(modelId)

            // Then
            assertTrue(result.isSuccess)

            val scheduledDownload = result.getOrNull()
            assertNotNull(scheduledDownload)

            // Verify session metadata is returned
            assertNotNull(scheduledDownload!!.sessionId)
            assertEquals(DownloadRequestKind.RESTORE_SOFT_DELETED_MODEL, scheduledDownload.requestKind)
            assertEquals(modelId, scheduledDownload.targetModelId)
        }

    /**
     * Scenario: schedules download via structured DownloadWorkRequest
     */
    @Test
    fun `schedules download via structured DownloadWorkRequest`() =
        runTest {
            // Given
            localModelRepository.registerSoftDeletedModel(modelId, softDeletedAsset)

            // When
            useCase(modelId)

            // Then - the structured scheduler was called with a DownloadWorkRequest
            val request = downloadWorkScheduler.enqueued.single()
            assertEquals(DownloadRequestKind.RESTORE_SOFT_DELETED_MODEL, request.requestKind)
            assertEquals(modelId, request.targetModelId)
            assertEquals(1, request.files.size)
            assertEquals(sha256, request.files[0].sha256)
        }

    /**
     * Scenario: builds DownloadFileSpec from soft-deleted asset
     */
    @Test
    fun `builds DownloadFileSpec from soft-deleted asset`() =
        runTest {
            // Given
            localModelRepository.registerSoftDeletedModel(modelId, softDeletedAsset)

            // When
            useCase(modelId)

            // Then - the file spec contains correct data from the soft-deleted asset
            val fileSpec = downloadWorkScheduler.enqueued.single().files[0]
            assertEquals(softDeletedAsset.metadata.remoteFileName, fileSpec.remoteFileName)
            assertEquals(softDeletedAsset.metadata.localFileName, fileSpec.localFileName)
            assertEquals(softDeletedAsset.metadata.sha256, fileSpec.sha256)
            assertEquals(softDeletedAsset.metadata.sizeInBytes, fileSpec.sizeInBytes)
        }

    /**
     * Scenario: returns Result<ScheduledDownload> (not Result<Unit>)
     */
    @Test
    fun `returns Result of ScheduledDownload`() =
        runTest {
            // Given
            localModelRepository.registerSoftDeletedModel(modelId, softDeletedAsset)

            // When
            val result = useCase(modelId)

            // Then - the return type is ScheduledDownload
            assertTrue(result.isSuccess)
            val scheduled = result.getOrNull()
            assertTrue(scheduled is ScheduledDownload)
        }

    /**
     * Scenario: Room-loaded metadata has no revision/path/source, so the pin
     * is re-resolved from the persisted catalog by sha256 (ENC-869).
     */
    @Test
    fun `resolves revision path and source from persisted catalog when stored metadata lacks them`() =
        runTest {
            val catalogRevision = "80a37bb066c198b9464c839124b8541c33d5463f"
            val catalogAsset =
                softDeletedAsset.copy(
                    metadata =
                        softDeletedAsset.metadata.copy(
                            huggingFacePath = "onnx",
                            huggingFaceRevision = catalogRevision,
                            source = DownloadSource.HUGGING_FACE_PROXY,
                        ),
                )
            modelConfigFetcher.persistedCatalogResult =
                Result.success(ParsedModelCatalog(assets = listOf(catalogAsset), packs = emptyList()))
            localModelRepository.registerSoftDeletedModel(modelId, softDeletedAsset)

            val result = useCase(modelId)

            assertTrue(result.isSuccess)
            val fileSpec = downloadWorkScheduler.enqueued.single().files[0]
            assertEquals(catalogRevision, fileSpec.huggingFaceRevision)
            assertEquals("onnx", fileSpec.huggingFacePath)
            assertEquals(DownloadSource.HUGGING_FACE_PROXY.name, fileSpec.source)
        }

    /**
     * Scenario: explicit stored revision wins; catalog miss/failure keeps the
     * stored metadata unchanged (pre-ENC-869 behavior).
     */
    @Test
    fun `falls back to stored metadata revision when catalog has no match`() =
        runTest {
            val storedRevision = "0123456789abcdef0123456789abcdef01234567"
            val assetWithRevision =
                softDeletedAsset.copy(
                    metadata = softDeletedAsset.metadata.copy(huggingFaceRevision = storedRevision),
                )
            modelConfigFetcher.persistedCatalogResult =
                Result.success(ParsedModelCatalog(assets = emptyList(), packs = emptyList()))
            localModelRepository.registerSoftDeletedModel(modelId, assetWithRevision)

            val result = useCase(modelId)

            assertTrue(result.isSuccess)
            val fileSpec = downloadWorkScheduler.enqueued.single().files[0]
            assertEquals(storedRevision, fileSpec.huggingFaceRevision)
            assertEquals(DownloadSource.HUGGING_FACE.name, fileSpec.source)
        }

    /**
     * Scenario (ENC-911): a standalone model that is registered with presets
     * but was never downloaded downloads through the initialize pipeline
     * (the pack path), records the chosen decision, and does not go through
     * restore (which would duplicate its presets).
     */
    @Test
    fun `configured but never-downloaded model enqueues initialize download and records chosen`() =
        runTest {
            val configuredAsset =
                softDeletedAsset.copy(
                    configurations =
                        listOf(
                            LocalModelConfiguration(
                                id = LocalModelConfigurationId("preset-1"),
                                localModelId = modelId,
                                displayName = "Default",
                                maxTokens = 4096,
                                contextWindow = 4096,
                                temperature = 0.7,
                                topP = 0.95,
                                topK = 40,
                                repetitionPenalty = 1.1,
                                systemPrompt = "",
                            ),
                        ),
                )
            localModelRepository.registerSoftDeletedModel(modelId, configuredAsset)

            val result = useCase(modelId)

            assertTrue(result.isSuccess)
            val scheduled = result.getOrNull()
            assertEquals(DownloadRequestKind.INITIALIZE_MODELS, scheduled?.requestKind)
            assertEquals(null, scheduled?.targetModelId)
            val request = downloadWorkScheduler.enqueued.single()
            assertEquals(DownloadRequestKind.INITIALIZE_MODELS, request.requestKind)
            assertEquals(null, request.targetModelId)
            assertEquals(sha256, request.files.single().sha256)
            assertEquals(
                OptionalPackDecision.CHOSEN,
                optionalPackDecisionPort.getDecision("asset:test.gguf"),
            )
        }

    /**
     * Scenario (ENC-911 review): a decision-persistence failure after enqueue
     * must not convert the already-enqueued download into a reported failure.
     */
    @Test
    fun `decision write failure after enqueue still reports scheduled download`() =
        runTest {
            localModelRepository.registerSoftDeletedModel(modelId, softDeletedAsset)
            optionalPackDecisionPort.setDecisionFailure = IllegalStateException("db gone")

            val result = useCase(modelId)

            assertTrue(result.isSuccess)
            assertEquals(1, downloadWorkScheduler.enqueued.size)
            assertEquals(sha256, downloadWorkScheduler.enqueued.single().files.single().sha256)
        }

    /**
     * Scenario (ENC-911 review): a typeless Room-loaded QNN asset whose typed
     * catalog entry carries the utility type resolves CHOSEN under the
     * canonical pack id, not the asset: fallback.
     */
    @Test
    fun `typeless QNN asset records chosen under canonical pack id via catalog lookup`() =
        runTest {
            val catalogAsset =
                softDeletedAsset.copy(
                    metadata =
                        softDeletedAsset.metadata.copy(utilityType = UtilityType.SD15_QNN_PACK),
                )
            modelConfigFetcher.persistedCatalogResult =
                Result.success(ParsedModelCatalog(assets = listOf(catalogAsset), packs = emptyList()))
            localModelRepository.registerSoftDeletedModel(modelId, softDeletedAsset)

            val result = useCase(modelId)

            assertTrue(result.isSuccess)
            assertEquals(
                OptionalPackDecision.CHOSEN,
                optionalPackDecisionPort.getDecision(LocalImagePackIds.SD15),
            )
            assertEquals(
                OptionalPackDecision.NOT_CHOSEN,
                optionalPackDecisionPort.getDecision("asset:test.gguf"),
            )
        }

    /**
     * Scenario (ENC-911 review): the canonical domain conversion populates
     * utilityType on the enqueued spec (the hand-built copy omitted it).
     */
    @Test
    fun `enqueued spec carries stored utility type`() =
        runTest {
            val typedAsset =
                softDeletedAsset.copy(
                    metadata =
                        softDeletedAsset.metadata.copy(utilityType = UtilityType.SDXL_QNN_PACK),
                )
            localModelRepository.registerSoftDeletedModel(modelId, typedAsset)

            val result = useCase(modelId)

            assertTrue(result.isSuccess)
            assertEquals(
                UtilityType.SDXL_QNN_PACK.name,
                downloadWorkScheduler.enqueued.single().files.single().utilityType,
            )
        }
}
