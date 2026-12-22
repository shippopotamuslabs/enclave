package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.ReDownloadModelPackUseCase
import com.browntowndev.enclave.core.testing.FakeDownloadWorkSchedulerPort
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.download.ExternalFilesDir
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.download.ModelPack
import com.browntowndev.enclave.domain.model.download.ModelPackMember
import com.browntowndev.enclave.domain.model.download.ModelPackRole
import com.browntowndev.enclave.domain.model.download.ModelPackTestFixtures
import com.browntowndev.enclave.domain.model.download.ModelPackVerificationDepth
import com.browntowndev.enclave.domain.model.download.PackPresenceState
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendKind
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

@Tag("slow")
class ModelPackVerifierImplTest {
    @TempDir
    lateinit var externalFilesDir: File

    private lateinit var verifier: ModelPackVerifierImpl
    private lateinit var capabilityPort: FakeLocalImageGenerationCapability

    @BeforeEach
    fun setup() {
        capabilityPort = FakeLocalImageGenerationCapability()
        capabilityPort.capabilities =
            LocalImageGenerationCapabilities(
                npuAvailable = LocalImageGenTriState.YES,
                sd15NpuSupported = LocalImageGenTriState.YES,
                sd15CpuSupported = LocalImageGenTriState.NO,
                sdxlNpuSupported = LocalImageGenTriState.NO,
                recommendedBackend = LocalImageGenerationBackendKind.QNN_NPU,
                recommendedModelId = LocalImageGenerationModelId.SD15_QNN,
                diagnostics = emptyList(),
            )
        verifier =
            ModelPackVerifierImpl(
                ExternalFilesDirectoryPort { ExternalFilesDir(externalFilesDir.absolutePath) },
            )
    }

    @Test
    @DisplayName("MPK-029 SIZE_ON_DISK verification does not compute SHA-256")
    fun mpk029_sizeOnlyVerificationSkipsSha256() =
        runTest {
            val fileName = "pack-member-test.gguf"
            val expectedSize = 16L
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR)
            modelsDir.mkdirs()
            val modelFile = File(modelsDir, fileName)
            modelFile.writeBytes(ByteArray(expectedSize.toInt()) { 0xAB.toByte() })

            // Default pack SHA ("abc123") does not match the file bytes, so
            // completion at SIZE_ON_DISK proves no hash was computed.
            val pack = testPack(fileName, expectedSize)
            val result = verifier.verifyPack(pack, capabilityPort.getCapabilities(), ModelPackVerificationDepth.SIZE_ON_DISK)

            assertTrue(result.isComplete)
        }

    @Test
    @DisplayName("MPK-030 SHA256_INTEGRITY rejects wrong hash when size matches")
    fun mpk030_sha256IntegrityRejectsWrongHash() =
        runTest {
            val fileName = "pack-member-integrity.gguf"
            val expectedSize = 8L
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR)
            modelsDir.mkdirs()
            File(modelsDir, fileName).writeBytes(ByteArray(expectedSize.toInt()))

            val pack = testPack(fileName, expectedSize, sha256 = "expected-hash")
            val result = verifier.verifyPack(pack, capabilityPort.getCapabilities(), ModelPackVerificationDepth.SHA256_INTEGRITY)

            assertFalse(result.isComplete)
        }

    @Test
    @DisplayName("SD15 QNN pack verifies installed artifact directory after zip deletion")
    fun sd15QnnPackVerificationUsesInstalledArtifactDirectory() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR)
            val packDir = File(modelsDir, LocalImageGenerationPaths.SD15_QNN_SUBDIR).apply { mkdirs() }
            listOf("clip_v2.mnn", "token_emb.bin", "pos_emb.bin", "unet.bin", "vae_decoder.bin", "tokenizer.json").forEach { name ->
                File(packDir, name).writeBytes(byteArrayOf(1))
            }

            val result = verifier.verifyPack(sd15QnnPack(), capabilityPort.getCapabilities(), ModelPackVerificationDepth.SHA256_INTEGRITY)

            assertTrue(result.isComplete)
        }

    @Test
    fun sdxlQnnPackVerificationUsesInstalledArtifactDirectory() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR)
            val packDir = File(modelsDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR).apply { mkdirs() }
            listOf(
                "clip.mnn",
                "clip_2.mnn",
                "token_emb.bin",
                "token_emb_2.bin",
                "pos_emb.bin",
                "pos_emb_2.bin",
                "unet.bin",
                "vae_decoder.bin",
                "tokenizer.json",
            ).forEach { name ->
                File(packDir, name).writeBytes(byteArrayOf(1))
            }

            val result = verifier.verifyPack(sdxlQnnPack(), capabilityPort.getCapabilities(), ModelPackVerificationDepth.SHA256_INTEGRITY)

            assertTrue(result.isComplete)
        }

    @Test
    fun sdxlQnnPackVerificationFailsIfIncomplete() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR)
            val packDir = File(modelsDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR).apply { mkdirs() }
            // Missing tokenizer.json
            listOf(
                "clip.mnn",
                "clip_2.mnn",
                "token_emb.bin",
                "token_emb_2.bin",
                "pos_emb.bin",
                "pos_emb_2.bin",
                "unet.bin",
                "vae_decoder.bin",
            ).forEach { name ->
                File(packDir, name).writeBytes(byteArrayOf(1))
            }

            val result = verifier.verifyPack(sdxlQnnPack(), capabilityPort.getCapabilities(), ModelPackVerificationDepth.SHA256_INTEGRITY)

            assertFalse(result.isComplete)
            assertFalse(LocalImageGenerationPaths.hasSdxlQnnArtifacts(packDir))
        }

    @Test
    fun sdxlFullPackZipOnlyDoesNotCountAsInstalled() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR)
            modelsDir.mkdirs()
            val zipFile = File(modelsDir, ModelPackTestFixtures.SDXL_QNN_PACK_FILE)
            zipFile.writeBytes(ByteArray(1024))

            val result =
                verifier.verifyPack(
                    ModelPackTestFixtures.sdxlPack(),
                    capabilityPort.getCapabilities(),
                    ModelPackVerificationDepth.SIZE_ON_DISK,
                )

            assertFalse(result.isComplete)
            assertEquals(0, result.installedCount)
            assertEquals(2, result.totalCount)
        }

    @Test
    fun sdxlFullPackCountsBothMembersWhenArtifactsInstalled() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR)
            val packDir = File(modelsDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR).apply { mkdirs() }
            LocalImageGenerationPaths.REQUIRED_SDXL_QNN_FILES.forEach { name ->
                File(packDir, name).writeBytes(byteArrayOf(1))
            }

            val result =
                verifier.verifyPack(
                    ModelPackTestFixtures.sdxlPack(),
                    capabilityPort.getCapabilities(),
                    ModelPackVerificationDepth.SHA256_INTEGRITY,
                )

            assertTrue(result.isComplete)
            assertEquals(2, result.installedCount)
        }

    private fun testPack(
        fileName: String,
        sizeInBytes: Long,
        sha256: String = "abc123",
    ): ModelPack {
        val asset =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("test"),
                        displayName = "Test",
                        huggingFaceModelName = "test/model",
                        remoteFileName = fileName,
                        localFileName = fileName,
                        sha256 = sha256,
                        sizeInBytes = sizeInBytes,
                        modelFileFormat = ModelFileFormat.GGUF,
                        source = DownloadSource.HUGGING_FACE,
                    ),
                configurations =
                    listOf(
                        LocalModelConfiguration(
                            id =
                                com.browntowndev.enclave.domain.model.config
                                    .LocalModelConfigurationId("cfg"),
                            localModelId = LocalModelId("test"),
                            displayName = "Test",
                            maxTokens = 0,
                            contextWindow = 0,
                            temperature = 0.0,
                            topP = 1.0,
                            topK = 1,
                            repetitionPenalty = 1.0,
                            systemPrompt = "",
                            defaultAssignments = listOf(ModelType.IMAGE_GENERATION),
                        ),
                    ),
            )
        return ModelPack(
            packId = "test-pack",
            displayName = "Test Pack",
            slot = ModelType.IMAGE_GENERATION,
            members = listOf(ModelPackMember(ModelPackRole.DIFFUSION, asset)),
        )
    }

    private fun sd15QnnPack(): ModelPack {
        val asset =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("sd15-qnn-pack"),
                        displayName = "SD 1.5 NPU weights",
                        huggingFaceModelName = "xororz/sd-qnn",
                        remoteFileName = "AnythingV5_qnn2.28_8gen2.zip",
                        localFileName = "AnythingV5_qnn2.28_8gen2.zip",
                        sha256 = "unused-after-install",
                        sizeInBytes = 1_057_820_237L,
                        modelFileFormat = ModelFileFormat.BIN,
                        source = DownloadSource.HUGGING_FACE,
                        utilityType = UtilityType.SD15_QNN_PACK,
                    ),
                configurations = emptyList(),
            )
        return ModelPack(
            packId = "sd15-t2i",
            displayName = "Stable Diffusion 1.5",
            slot = ModelType.IMAGE_GENERATION,
            members = listOf(ModelPackMember(ModelPackRole.TEXT_ENCODER, asset)),
        )
    }

    @Test
    @DisplayName("DL-008 ASG-001 SD15 SDXL and Juggernaut packs verify complete simultaneously")
    fun dl008_asg001_allThreeQnnPacksVerifyComplete() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR)
            val sd15Dir = File(modelsDir, LocalImageGenerationPaths.SD15_QNN_SUBDIR).apply { mkdirs() }
            listOf("clip_v2.mnn", "token_emb.bin", "pos_emb.bin", "unet.bin", "vae_decoder.bin", "tokenizer.json").forEach { name ->
                File(sd15Dir, name).writeBytes(byteArrayOf(1))
            }
            val sdxlDir = File(modelsDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR).apply { mkdirs() }
            LocalImageGenerationPaths.REQUIRED_SDXL_QNN_FILES.forEach { name ->
                File(sdxlDir, name).writeBytes(byteArrayOf(1))
            }
            val juggernautDir = File(modelsDir, LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR).apply { mkdirs() }
            LocalImageGenerationPaths.REQUIRED_SDXL_QNN_FILES.forEach { name ->
                File(juggernautDir, name).writeBytes(byteArrayOf(1))
            }
            File(juggernautDir, "vae_encoder.bin").writeBytes(byteArrayOf(1))

            assertTrue(
                verifier
                    .verifyPack(
                        sd15QnnPack(),
                        capabilityPort.getCapabilities(),
                        ModelPackVerificationDepth.SHA256_INTEGRITY,
                    ).isComplete,
            )
            assertTrue(
                verifier
                    .verifyPack(
                        sdxlQnnPack(),
                        capabilityPort.getCapabilities(),
                        ModelPackVerificationDepth.SHA256_INTEGRITY,
                    ).isComplete,
            )
            assertTrue(
                verifier
                    .verifyPack(
                        juggernautQnnPack(),
                        capabilityPort.getCapabilities(),
                        ModelPackVerificationDepth.SHA256_INTEGRITY,
                    ).isComplete,
            )
        }

    @Test
    @DisplayName("DL-017 Juggernaut IMAGE_EDIT pack requires vae_encoder.bin for completeness")
    fun dl017_juggernautImageEditPackRequiresVaeEncoder() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR)
            val juggernautDir = File(modelsDir, LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR).apply { mkdirs() }
            LocalImageGenerationPaths.REQUIRED_SDXL_QNN_FILES.forEach { name ->
                File(juggernautDir, name).writeBytes(byteArrayOf(1))
            }

            assertFalse(
                verifier
                    .verifyPack(
                        juggernautQnnPack(),
                        capabilityPort.getCapabilities(),
                        ModelPackVerificationDepth.SHA256_INTEGRITY,
                    ).isComplete,
            )
        }

    @Test
    @DisplayName("DL-018 Juggernaut completes when artifacts incl vae_encoder live in a nested subdir")
    fun dl018_juggernautCompletesWithNestedArtifacts() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR)
            // QNN packs may extract into a nested artifact folder; vae_encoder.bin sits there too.
            val nestedDir =
                File(
                    File(modelsDir, LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR),
                    "juggernaut_qnn2.28_8gen3",
                ).apply { mkdirs() }
            LocalImageGenerationPaths.REQUIRED_SDXL_QNN_FILES.forEach { name ->
                File(nestedDir, name).writeBytes(byteArrayOf(1))
            }
            File(nestedDir, "vae_encoder.bin").writeBytes(byteArrayOf(1))

            assertTrue(
                verifier
                    .verifyPack(
                        juggernautQnnPack(),
                        capabilityPort.getCapabilities(),
                        ModelPackVerificationDepth.SHA256_INTEGRITY,
                    ).isComplete,
            )
        }

    private fun juggernautQnnPack(): ModelPack {
        val asset =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("juggernaut-qnn-pack"),
                        displayName = "Juggernaut XL NPU weights",
                        huggingFaceModelName = "xororz/sdxl-qnn",
                        remoteFileName = "juggernaut_qnn2.28_8gen3.zip",
                        localFileName = "juggernaut_qnn2.28_8gen3.zip",
                        sha256 = "unused-after-install",
                        sizeInBytes = 3_747_687_306L,
                        modelFileFormat = ModelFileFormat.BIN,
                        source = DownloadSource.HUGGING_FACE,
                        utilityType = UtilityType.JUGGERNAUT_XL_QNN_PACK,
                    ),
                configurations = emptyList(),
            )
        return ModelPack(
            packId = ModelPackTestFixtures.JUGGERNAUT_PACK_ID,
            displayName = ModelPackTestFixtures.JUGGERNAUT_PACK_DISPLAY,
            slot = ModelType.IMAGE_EDIT,
            members = listOf(ModelPackMember(ModelPackRole.TEXT_ENCODER, asset)),
        )
    }

    private fun sdxlQnnPack(): ModelPack {
        val asset =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("sdxl-qnn-pack"),
                        displayName = "SDXL NPU weights",
                        huggingFaceModelName = "xororz/sdxl-qnn",
                        remoteFileName = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                        localFileName = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                        sha256 = "unused-after-install",
                        sizeInBytes = 3_504_486_107L,
                        modelFileFormat = ModelFileFormat.BIN,
                        source = DownloadSource.HUGGING_FACE,
                        utilityType = UtilityType.SDXL_QNN_PACK,
                    ),
                configurations = emptyList(),
            )
        return ModelPack(
            packId = "sdxl-t2i",
            displayName = "Stable Diffusion XL",
            slot = ModelType.IMAGE_GENERATION,
            members = listOf(ModelPackMember(ModelPackRole.TEXT_ENCODER, asset)),
        )
    }

    @Test
    @DisplayName("Verify SD1.5 pack completeness for CPU fallback maps to hasMnnArtifacts")
    fun verifySd15PackCpuFallback() =
        runTest {
            capabilityPort.capabilities =
                LocalImageGenerationCapabilities(
                    npuAvailable = LocalImageGenTriState.NO,
                    sd15NpuSupported = LocalImageGenTriState.NO,
                    sd15CpuSupported = LocalImageGenTriState.YES,
                    sdxlNpuSupported = LocalImageGenTriState.NO,
                    recommendedBackend = LocalImageGenerationBackendKind.CPU_MNN,
                    recommendedModelId = LocalImageGenerationModelId.SD15_CPU,
                    diagnostics = emptyList(),
                )

            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR)
            val cpuDir = File(modelsDir, LocalImageGenerationPaths.SD15_CPU_SUBDIR).apply { mkdirs() }

            // Initially empty, should be incomplete
            val incompleteResult =
                verifier.verifyPack(
                    sd15QnnPack(),
                    capabilityPort.getCapabilities(),
                    ModelPackVerificationDepth.SIZE_ON_DISK,
                )
            assertFalse(incompleteResult.isComplete)
            assertEquals(0, incompleteResult.installedCount)

            // Create MNN artifacts
            File(cpuDir, "unet.mnn").createNewFile()
            File(cpuDir, "vae_decoder.mnn").createNewFile()
            File(cpuDir, "tokenizer.json").createNewFile()
            File(cpuDir, "clip.mnn").createNewFile()

            val completeResult =
                verifier.verifyPack(
                    sd15QnnPack(),
                    capabilityPort.getCapabilities(),
                    ModelPackVerificationDepth.SIZE_ON_DISK,
                )
            assertTrue(completeResult.isComplete)
            assertEquals(completeResult.totalCount, completeResult.installedCount)
        }

    @Test
    fun `sdxl full pack with rotated SHA verifies INSTALLED without zip`() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR)
            val packDir = File(modelsDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR).apply { mkdirs() }
            LocalImageGenerationPaths.REQUIRED_SDXL_QNN_FILES.forEach { name ->
                File(packDir, name).writeBytes(byteArrayOf(1))
            }
            val pack = resizedSdxlPack(sizeInBytes = 64L, sha256 = "rotated-sha-different-from-catalog")

            val result = verifier.verifyPack(pack, capabilityPort.getCapabilities(), ModelPackVerificationDepth.SIZE_ON_DISK)

            assertTrue(result.isComplete)
            assertEquals(PackPresenceState.INSTALLED, result.presenceState)
        }

    @Test
    fun `sdxl full pack with extracted files deleted and verified zip kept reports ZIP_READY_TO_INSTALL`() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR).apply { mkdirs() }
            val zipFile =
                File(modelsDir, ModelPackTestFixtures.SDXL_QNN_PACK_FILE).apply { writeBytes(ByteArray(64)) }
            val pack = resizedSdxlPack(sizeInBytes = 64L, sha256 = zipFile.sha256Hex())

            val result = verifier.verifyPack(pack, capabilityPort.getCapabilities(), ModelPackVerificationDepth.SIZE_ON_DISK)

            assertFalse(result.isComplete)
            assertEquals(PackPresenceState.ZIP_READY_TO_INSTALL, result.presenceState)
            assertTrue(result.members.all { it.isSourceZipPresentOnDisk })
        }

    @Test
    fun `sdxl full pack with corrupted same-size zip on disk reports NEEDS_DOWNLOAD`() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR).apply { mkdirs() }
            File(modelsDir, ModelPackTestFixtures.SDXL_QNN_PACK_FILE).writeBytes(ByteArray(64))
            // Pack SHA stays the catalog constant, which the zero bytes do
            // not hash to, so the same-size zip is corrupt.
            val pack = resizedSdxlPack(sizeInBytes = 64L)

            val result = verifier.verifyPack(pack, capabilityPort.getCapabilities(), ModelPackVerificationDepth.SIZE_ON_DISK)

            assertFalse(result.isComplete)
            assertEquals(PackPresenceState.NEEDS_DOWNLOAD, result.presenceState)
            assertTrue(result.members.none { it.isSourceZipPresentOnDisk })
        }

    @Test
    fun `sdxl full pack with extracted files and zip deleted reports NEEDS_DOWNLOAD`() =
        runTest {
            File(externalFilesDir, ModelConfig.MODELS_DIR).mkdirs()
            val pack = resizedSdxlPack(sizeInBytes = 64L)

            val result = verifier.verifyPack(pack, capabilityPort.getCapabilities(), ModelPackVerificationDepth.SIZE_ON_DISK)

            assertFalse(result.isComplete)
            assertEquals(PackPresenceState.NEEDS_DOWNLOAD, result.presenceState)
            assertTrue(result.members.none { it.isSourceZipPresentOnDisk })
        }

    @Test
    fun `juggernaut pack missing vae_encoder with verified zip on disk reports ZIP_READY_TO_INSTALL`() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR).apply { mkdirs() }
            val packDir = File(modelsDir, LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR).apply { mkdirs() }
            LocalImageGenerationPaths.REQUIRED_SDXL_QNN_FILES.forEach { name ->
                File(packDir, name).writeBytes(byteArrayOf(1))
            }
            val zipFile =
                File(modelsDir, ModelPackTestFixtures.JUGGERNAUT_QNN_PACK_FILE).apply { writeBytes(ByteArray(64)) }
            val basePack = juggernautQnnPack()
            val smallZipMember =
                basePack.members.single().let { member ->
                    member.copy(
                        asset =
                            member.asset.copy(
                                metadata =
                                    member.asset.metadata.copy(sizeInBytes = 64L, sha256 = zipFile.sha256Hex()),
                            ),
                    )
                }
            val pack = basePack.copy(members = listOf(smallZipMember))

            val result = verifier.verifyPack(pack, capabilityPort.getCapabilities(), ModelPackVerificationDepth.SIZE_ON_DISK)

            assertFalse(result.isComplete)
            assertFalse(result.members.single().isVerifiedOnDisk)
            assertEquals(PackPresenceState.ZIP_READY_TO_INSTALL, result.presenceState)
        }

    @Test
    fun `juggernaut pack with base artifacts absent and verified zip on disk reports ZIP_READY_TO_INSTALL`() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR).apply { mkdirs() }
            val zipFile =
                File(modelsDir, ModelPackTestFixtures.JUGGERNAUT_QNN_PACK_FILE).apply { writeBytes(ByteArray(64)) }
            val basePack = juggernautQnnPack()
            val smallZipMember =
                basePack.members.single().let { member ->
                    member.copy(
                        asset =
                            member.asset.copy(
                                metadata =
                                    member.asset.metadata.copy(sizeInBytes = 64L, sha256 = zipFile.sha256Hex()),
                            ),
                    )
                }
            val pack = basePack.copy(members = listOf(smallZipMember))

            val result = verifier.verifyPack(pack, capabilityPort.getCapabilities(), ModelPackVerificationDepth.SIZE_ON_DISK)

            assertFalse(result.isComplete)
            assertEquals(PackPresenceState.ZIP_READY_TO_INSTALL, result.presenceState)
        }

    @Test
    fun `plain-file pack missing reports NEEDS_DOWNLOAD without zip handling`() =
        runTest {
            File(externalFilesDir, ModelConfig.MODELS_DIR).mkdirs()
            val pack = testPack("plain-model.gguf", 16L)

            val result = verifier.verifyPack(pack, capabilityPort.getCapabilities(), ModelPackVerificationDepth.SIZE_ON_DISK)

            assertFalse(result.isComplete)
            assertEquals(PackPresenceState.NEEDS_DOWNLOAD, result.presenceState)
            assertFalse(result.members.single().isSourceZipPresentOnDisk)
        }

    @Test
    fun `standalone plain asset absent on disk needs download`() =
        runTest {
            File(externalFilesDir, ModelConfig.MODELS_DIR).mkdirs()
            val asset = testPack("standalone-missing.gguf", 16L).members.single().asset

            val presence =
                verifier.verifyStandalonePresence(
                    asset,
                    capabilityPort.getCapabilities(),
                    ModelPackVerificationDepth.SIZE_ON_DISK,
                )

            assertEquals(PackPresenceState.NEEDS_DOWNLOAD, presence)
        }

    @Test
    fun `standalone plain asset present on disk is installed`() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR).apply { mkdirs() }
            val asset = testPack("standalone-present.gguf", 16L).members.single().asset
            File(modelsDir, asset.metadata.localFileName).writeBytes(ByteArray(16) { 0xAB.toByte() })

            val presence =
                verifier.verifyStandalonePresence(
                    asset,
                    capabilityPort.getCapabilities(),
                    ModelPackVerificationDepth.SIZE_ON_DISK,
                )

            assertEquals(PackPresenceState.INSTALLED, presence)
        }

    @Test
    fun `standalone plain asset with wrong size on disk needs download`() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR).apply { mkdirs() }
            val asset = testPack("standalone-partial.gguf", 16L).members.single().asset
            File(modelsDir, asset.metadata.localFileName).writeBytes(ByteArray(4))

            val presence =
                verifier.verifyStandalonePresence(
                    asset,
                    capabilityPort.getCapabilities(),
                    ModelPackVerificationDepth.SIZE_ON_DISK,
                )

            assertEquals(PackPresenceState.NEEDS_DOWNLOAD, presence)
        }

    @Test
    fun `standalone asset with blank local file name needs download instead of throwing`() =
        runTest {
            File(externalFilesDir, ModelConfig.MODELS_DIR).mkdirs()
            val baseAsset = testPack("standalone-blank.gguf", 16L).members.single().asset
            val asset = baseAsset.copy(metadata = baseAsset.metadata.copy(localFileName = ""))

            val presence =
                verifier.verifyStandalonePresence(
                    asset,
                    capabilityPort.getCapabilities(),
                    ModelPackVerificationDepth.SIZE_ON_DISK,
                )

            assertEquals(PackPresenceState.NEEDS_DOWNLOAD, presence)
        }

    @Test
    fun `juggernaut missing vae_encoder repairs via local install when zip present and download when absent`() =
        runTest {
            val modelsDir = File(externalFilesDir, ModelConfig.MODELS_DIR).apply { mkdirs() }
            val packDir = File(modelsDir, LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR).apply { mkdirs() }
            LocalImageGenerationPaths.REQUIRED_SDXL_QNN_FILES.forEach { File(packDir, it).writeBytes(byteArrayOf(1)) }
            val zipFile = File(modelsDir, ModelPackTestFixtures.JUGGERNAUT_QNN_PACK_FILE).apply { writeBytes(ByteArray(64)) }
            val basePack = juggernautQnnPack()
            val smallMember =
                basePack.members.single().let { m ->
                    m.copy(
                        asset =
                            m.asset.copy(
                                metadata = m.asset.metadata.copy(sizeInBytes = 64L, sha256 = zipFile.sha256Hex()),
                            ),
                    )
                }
            val pack = basePack.copy(members = listOf(smallMember))

            val scheduler = FakeDownloadWorkSchedulerPort()
            val fetcher =
                FakeModelConfigFetcher().apply {
                    persistedCatalogResult = Result.success(ParsedModelCatalog(assets = listOf(smallMember.asset), packs = listOf(pack)))
                }
            val resolveCatalog = ResolveModelCatalogUseCase(fetcher)
            val reDownload =
                ReDownloadModelPackUseCase(
                    downloadWorkScheduler = scheduler,
                    verifyModelPackCompleteness = VerifyModelPackCompletenessUseCase(verifier, resolveCatalog, capabilityPort),
                    resolveModelCatalog = resolveCatalog,
                    optionalPackDecisionPort = FakeOptionalPackDecisionPort(),
                )

            reDownload(pack.packId).getOrThrow()
            assertEquals(1, scheduler.enqueued.size)
            assertTrue(scheduler.enqueued[0].isLocalOnly)
            assertEquals(listOf(smallMember.asset.metadata.sha256), scheduler.enqueued[0].localInstallShas)

            zipFile.delete()
            reDownload(pack.packId).getOrThrow()
            assertEquals(2, scheduler.enqueued.size)
            assertFalse(scheduler.enqueued[1].isLocalOnly)
            assertEquals(
                ModelPackTestFixtures.JUGGERNAUT_QNN_PACK_FILE,
                scheduler.enqueued[1]
                    .files
                    .single()
                    .localFileName,
            )
        }

    private fun resizedSdxlPack(
        sizeInBytes: Long,
        sha256: String = ModelPackTestFixtures.SDXL_QNN_PACK_SHA,
    ): ModelPack {
        val base = ModelPackTestFixtures.sdxlPack()
        return base.copy(
            members =
                base.members.map { member ->
                    member.copy(
                        asset =
                            member.asset.copy(
                                metadata =
                                    member.asset.metadata.copy(
                                        sizeInBytes = sizeInBytes,
                                        sha256 = sha256,
                                    ),
                            ),
                    )
                },
        )
    }
}
