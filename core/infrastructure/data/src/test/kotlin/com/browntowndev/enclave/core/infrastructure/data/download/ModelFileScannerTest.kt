package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.download.ExternalFilesDir
import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.sha256Hex
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

@Tag("slow")
class ModelFileScannerTest {
    @TempDir
    lateinit var tempDir: File

    private lateinit var modelsDir: File
    private lateinit var scanner: ModelFileScanner

    @BeforeEach
    fun setup() {
        modelsDir = File(tempDir, ModelConfig.MODELS_DIR)
        modelsDir.deleteRecursively()
        modelsDir.mkdirs()

        scanner =
            ModelFileScanner(
                externalFilesDirectory = ExternalFilesDirectoryPort { ExternalFilesDir(tempDir.absolutePath) },
                localModelRepository = FakeLocalModelPort(),
                activeModelProvider = FakeActiveModelProvider(),
                logger = FakeLoggingPort(),
            )
    }

    @AfterEach
    fun tearDown() {
        modelsDir.deleteRecursively()
    }

    @Test
    fun `scan accepts matching sized final file`() =
        kotlinx.coroutines.test.runTest {
            val asset = createAsset(filename = "model.gguf", sizeBytes = 4L)
            File(modelsDir, asset.metadata.localFileName).writeBytes(byteArrayOf(1, 2, 3, 4))

            val result = scanner.scanAndCreateDirIfNotExist(mapOf(ModelType.MAIN to asset), utilityAssets = emptyList())

            assertTrue(result.missingModels.isEmpty())
            assertTrue(result.partialDownloads.isEmpty())
            assertTrue(result.invalidModels.isEmpty())
            assertTrue(result.allValid)
        }

    @Test
    fun `scan rejects final file with wrong size`() =
        kotlinx.coroutines.test.runTest {
            val asset = createAsset(filename = "model.gguf", sizeBytes = 4L)
            File(modelsDir, asset.metadata.localFileName).writeBytes(byteArrayOf(1, 2))

            val result = scanner.scanAndCreateDirIfNotExist(mapOf(ModelType.MAIN to asset), utilityAssets = emptyList())

            assertEquals(listOf(asset), result.invalidModels)
            assertFalse(result.allValid)
        }

    @Test
    fun `scan names only the missing mmproj artifact when main file is present`() =
        kotlinx.coroutines.test.runTest {
            val baseAsset = createAsset(filename = "model.gguf", sizeBytes = 4L)
            val asset =
                baseAsset.copy(
                    metadata =
                        baseAsset.metadata.copy(
                            mmprojRemoteFileName = "mmproj.gguf",
                            mmprojLocalFileName = "mmproj.gguf",
                            mmprojSha256 = "mmproj-sha",
                            mmprojSizeInBytes = 2L,
                        ),
                )
            File(modelsDir, asset.metadata.localFileName).writeBytes(byteArrayOf(1, 2, 3, 4))

            val result = scanner.scanAndCreateDirIfNotExist(mapOf(ModelType.MAIN to asset), utilityAssets = emptyList())

            assertEquals(listOf(asset), result.missingModels)
            assertEquals(listOf("mmproj.gguf"), result.missingOrInvalidFileNames)
            assertFalse(result.allValid)
        }

    @Test
    fun `scan treats temp file as partial download when meta file is valid`() =
        kotlinx.coroutines.test.runTest {
            val asset = createAsset(filename = "model.gguf", sizeBytes = 4L, sha256 = "dummy-hash")
            File(modelsDir, "${asset.metadata.localFileName}${ModelConfig.TEMP_EXTENSION}")
                .writeBytes(byteArrayOf(1, 2))
            File(modelsDir, "${asset.metadata.localFileName}${ModelConfig.TEMP_META_EXTENSION}")
                .writeText("4\ndummy-hash")

            val result = scanner.scanAndCreateDirIfNotExist(mapOf(ModelType.MAIN to asset), utilityAssets = emptyList())

            assertEquals(2L, result.partialDownloads[asset.metadata.localFileName])
            assertTrue(result.missingModels.isEmpty())
            assertTrue(result.invalidModels.isEmpty())
            assertFalse(result.allValid)
        }

    @Test
    fun `scan rejects partial download when meta file is missing`() =
        kotlinx.coroutines.test.runTest {
            val asset = createAsset(filename = "model.gguf", sizeBytes = 4L)
            File(modelsDir, "${asset.metadata.localFileName}${ModelConfig.TEMP_EXTENSION}")
                .writeBytes(byteArrayOf(1, 2))

            val result = scanner.scanAndCreateDirIfNotExist(mapOf(ModelType.MAIN to asset), utilityAssets = emptyList())

            assertTrue(result.partialDownloads.isEmpty())
            assertEquals(1, result.missingModels.size)
            assertTrue(result.invalidModels.isEmpty())
            assertFalse(result.allValid)
        }

    @Test
    fun `scan rejects partial download when meta file is stale`() =
        kotlinx.coroutines.test.runTest {
            val asset = createAsset(filename = "model.gguf", sizeBytes = 4L, sha256 = "new-hash")
            File(modelsDir, "${asset.metadata.localFileName}${ModelConfig.TEMP_EXTENSION}")
                .writeBytes(byteArrayOf(1, 2))
            File(modelsDir, "${asset.metadata.localFileName}${ModelConfig.TEMP_META_EXTENSION}")
                .writeText("4\nold-hash")

            val result = scanner.scanAndCreateDirIfNotExist(mapOf(ModelType.MAIN to asset), utilityAssets = emptyList())

            assertTrue(result.partialDownloads.isEmpty())
            assertEquals(1, result.missingModels.size)
            assertTrue(result.invalidModels.isEmpty())
            assertFalse(result.allValid)
        }

    @Test
    fun `scan prefers temp file over final file`() =
        kotlinx.coroutines.test.runTest {
            val asset = createAsset(filename = "model.gguf", sizeBytes = 4L, sha256 = "dummy-hash")
            File(modelsDir, asset.metadata.localFileName).writeBytes(byteArrayOf(1, 2, 3, 4))
            File(modelsDir, "${asset.metadata.localFileName}${ModelConfig.TEMP_EXTENSION}")
                .writeBytes(byteArrayOf(1, 2))
            File(modelsDir, "${asset.metadata.localFileName}${ModelConfig.TEMP_META_EXTENSION}")
                .writeText("4\ndummy-hash")

            val result = scanner.scanAndCreateDirIfNotExist(mapOf(ModelType.MAIN to asset), utilityAssets = emptyList())

            assertEquals(2L, result.partialDownloads[asset.metadata.localFileName])
            assertTrue(result.invalidModels.isEmpty())
            assertFalse(result.allValid)
        }

    @Test
    fun `scan treats installed SDXL QNN pack directory as present`() =
        kotlinx.coroutines.test.runTest {
            val asset =
                createQnnPackAsset(
                    filename = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                    utilityType = UtilityType.SDXL_QNN_PACK,
                    packSubdir = LocalImageGenerationPaths.SDXL_QNN_SUBDIR,
                )

            val result =
                scanner.scanAndCreateDirIfNotExist(
                    expectedModels = emptyMap(),
                    utilityAssets = listOf(asset),
                )

            assertTrue(result.missingModels.isEmpty())
            assertTrue(result.allValid)
        }

    @Test
    fun `scan marks SDXL QNN pack missing when extracted artifacts are absent`() =
        kotlinx.coroutines.test.runTest {
            val asset =
                createQnnPackAsset(
                    filename = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                    utilityType = UtilityType.SDXL_QNN_PACK,
                    packSubdir = LocalImageGenerationPaths.SDXL_QNN_SUBDIR,
                    installArtifacts = false,
                )

            val result =
                scanner.scanAndCreateDirIfNotExist(
                    expectedModels = emptyMap(),
                    utilityAssets = listOf(asset),
                )

            assertEquals(listOf(asset), result.missingModels)
            assertFalse(result.allValid)
        }

    @Test
    fun `scan treats installed SD15 CPU MNN pack directory as present`() =
        kotlinx.coroutines.test.runTest {
            val asset = createSd15CpuPackAsset(installArtifacts = true)

            val result =
                scanner.scanAndCreateDirIfNotExist(
                    expectedModels = emptyMap(),
                    utilityAssets = listOf(asset),
                )

            assertTrue(result.missingModels.isEmpty())
            assertTrue(result.allValid)
        }

    @Test
    fun `scan marks SD15 CPU MNN pack missing when extracted artifacts are absent`() =
        kotlinx.coroutines.test.runTest {
            val asset = createSd15CpuPackAsset(installArtifacts = false)

            val result =
                scanner.scanAndCreateDirIfNotExist(
                    expectedModels = emptyMap(),
                    utilityAssets = listOf(asset),
                )

            assertEquals(listOf(asset), result.missingModels)
            assertFalse(result.allValid)
        }

    @Test
    fun `scan reports directoryError and all artifact names when models directory cannot be created`() =
        kotlinx.coroutines.test.runTest {
            val blocker = File(tempDir, "blocker.bin").apply { writeBytes(byteArrayOf(1)) }
            val blockedScanner =
                ModelFileScanner(
                    externalFilesDirectory = ExternalFilesDirectoryPort { ExternalFilesDir(blocker.absolutePath) },
                    localModelRepository = FakeLocalModelPort(),
                    activeModelProvider = FakeActiveModelProvider(),
                    logger = FakeLoggingPort(),
                )
            val first = createAsset(filename = "model.gguf", sizeBytes = 4L)
            val secondBase = createAsset(filename = "model2.gguf", sizeBytes = 4L)
            val second =
                secondBase.copy(
                    metadata =
                        secondBase.metadata.copy(
                            mmprojRemoteFileName = "mmproj.gguf",
                            mmprojLocalFileName = "mmproj.gguf",
                            mmprojSha256 = "mmproj-sha",
                            mmprojSizeInBytes = 2L,
                        ),
                )
            val expectedAssets = listOf(first, second)
            val expectedNames =
                expectedAssets.flatMap { it.metadata.requiredArtifacts().map { artifact -> artifact.localFileName } }
                    .distinct()

            val result =
                blockedScanner.scanAndCreateDirIfNotExist(
                    expectedModels = mapOf(ModelType.MAIN to first, ModelType.DEFAULT to second),
                    utilityAssets = emptyList(),
                )

            assertTrue(result.directoryError)
            assertEquals(expectedNames, result.missingOrInvalidFileNames)
            assertFalse(result.allValid)
        }

    private fun createAsset(
        filename: String,
        sizeBytes: Long,
        sha256: String = "unused-for-startup",
    ): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("1"),
                    huggingFaceModelName = "test/model",
                    remoteFileName = filename,
                    localFileName = filename,
                    sha256 = sha256,
                    sizeInBytes = sizeBytes,
                    modelFileFormat = ModelFileFormat.GGUF,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        localModelId = LocalModelId("1"),
                        displayName = "Test",
                        maxTokens = 2048,
                        contextWindow = 4096,
                        temperature = 0.7,
                        topP = 0.9,
                        topK = 40,
                        repetitionPenalty = 1.1,
                        systemPrompt = "Test prompt",
                    ),
                ),
        )

    private fun createQnnPackAsset(
        filename: String,
        utilityType: UtilityType,
        packSubdir: String,
        installArtifacts: Boolean = true,
    ): LocalModelAsset {
        if (installArtifacts) {
            val packDir = File(modelsDir, packSubdir).apply { mkdirs() }
            val requiredFiles =
                when (utilityType) {
                    UtilityType.SDXL_QNN_PACK -> LocalImageGenerationPaths.REQUIRED_SDXL_QNN_FILES
                    UtilityType.JUGGERNAUT_XL_QNN_PACK ->
                        LocalImageGenerationPaths.REQUIRED_SDXL_QNN_FILES + "vae_encoder.bin"
                    UtilityType.SD15_QNN_PACK -> LocalImageGenerationPaths.REQUIRED_SD15_QNN_FILES
                    else -> LocalImageGenerationPaths.REQUIRED_SD15_QNN_FILES
                }
            requiredFiles.forEach { name ->
                File(packDir, name).writeText("stub")
            }
        }
        return LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("qnn-pack"),
                    huggingFaceModelName = "xororz/sdxl-qnn",
                    remoteFileName = filename,
                    localFileName = filename,
                    sha256 = "c0fcb6dfc0f036a9bc3904e42c6961d57a749fc1f57c34394c770b5754ae824c",
                    sizeInBytes = 100L,
                    modelFileFormat = ModelFileFormat.BIN,
                    source = DownloadSource.HUGGING_FACE,
                    utilityType = utilityType,
                ),
            configurations = emptyList(),
        )
    }

    private fun createSd15CpuPackAsset(installArtifacts: Boolean): LocalModelAsset {
        if (installArtifacts) {
            val packDir = File(modelsDir, LocalImageGenerationPaths.SD15_CPU_SUBDIR).apply { mkdirs() }
            listOf("unet.mnn", "vae_decoder.mnn", "tokenizer.json", "clip.mnn").forEach { name ->
                File(packDir, name).writeText("stub")
            }
        }
        return LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("sd15-cpu-pack"),
                    huggingFaceModelName = "xororz/sd15-mnn",
                    remoteFileName = "AnythingV5.zip",
                    localFileName = "AnythingV5.zip",
                    sha256 = "6183835e6b3f438a743ee16d4f929cb8bd2f20e50dc56d1a8eab0185e0734bbf",
                    sizeInBytes = 100L,
                    modelFileFormat = ModelFileFormat.BIN,
                    source = DownloadSource.HUGGING_FACE,
                    utilityType = UtilityType.SD15_QNN_PACK,
                ),
            configurations = emptyList(),
        )
    }

    @Test
    fun `scan accepts both utility assets when stored at disambiguated paths`() =
        kotlinx.coroutines.test.runTest {
            val titleAsset =
                createCollidingUtilityAsset(
                    localFileName = "chat_title_generator_model_quantized.onnx",
                    sizeBytes = 4L,
                )
            val embeddingAsset =
                createCollidingUtilityAsset(
                    localFileName = "embedding_model_model_quantized.onnx",
                    sizeBytes = 8L,
                    utilityType = UtilityType.ONNX_MODEL,
                )
            File(modelsDir, titleAsset.metadata.localFileName).writeBytes(ByteArray(4))
            File(modelsDir, embeddingAsset.metadata.localFileName).writeBytes(ByteArray(8))

            val result =
                scanner.scanAndCreateDirIfNotExist(
                    expectedModels = emptyMap(),
                    utilityAssets = listOf(titleAsset, embeddingAsset),
                )

            assertTrue(result.missingModels.isEmpty())
            assertTrue(result.invalidModels.isEmpty())
            assertTrue(result.allValid)
        }

    @Test
    fun `scan removes orphaned legacy collision file before validating assets`() =
        kotlinx.coroutines.test.runTest {
            val titleAsset =
                createCollidingUtilityAsset(
                    localFileName = "chat_title_generator_model_quantized.onnx",
                    sizeBytes = 4L,
                )
            val embeddingAsset =
                createCollidingUtilityAsset(
                    localFileName = "embedding_model_model_quantized.onnx",
                    sizeBytes = 8L,
                    utilityType = UtilityType.ONNX_MODEL,
                )
            File(modelsDir, "model_quantized.onnx").writeBytes(ByteArray(16))
            File(modelsDir, titleAsset.metadata.localFileName).writeBytes(ByteArray(4))
            File(modelsDir, embeddingAsset.metadata.localFileName).writeBytes(ByteArray(8))

            val result =
                scanner.scanAndCreateDirIfNotExist(
                    expectedModels = emptyMap(),
                    utilityAssets = listOf(titleAsset, embeddingAsset),
                )

            assertFalse(File(modelsDir, "model_quantized.onnx").exists())
            assertTrue(result.missingModels.isEmpty())
            assertTrue(result.allValid)
        }

    @Test
    fun `scan treats installed SDXL diffusion asset with rotated SHA as present without zip`() =
        runTest {
            val packDir = File(modelsDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR).apply { mkdirs() }
            LocalImageGenerationPaths.REQUIRED_SDXL_QNN_FILES.forEach { name ->
                File(packDir, name).writeText("stub")
            }
            val rotatedSha = "rotated-sha-not-in-static-catalog"
            val diffusionAsset =
                createAsset(
                    filename = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                    sizeBytes = 512L,
                    sha256 = rotatedSha,
                )
            val utilityAsset =
                createQnnPackAsset(
                    filename = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                    utilityType = UtilityType.SDXL_QNN_PACK,
                    packSubdir = LocalImageGenerationPaths.SDXL_QNN_SUBDIR,
                    installArtifacts = false,
                ).let { asset ->
                    asset.copy(metadata = asset.metadata.copy(sha256 = rotatedSha, sizeInBytes = 512L))
                }

            val result =
                scanner.scanAndCreateDirIfNotExist(
                    expectedModels = mapOf(ModelType.IMAGE_GENERATION to diffusionAsset),
                    utilityAssets = listOf(utilityAsset),
                )

            assertTrue(result.missingModels.isEmpty())
            assertTrue(result.localZipInstallModels.isEmpty())
            assertTrue(result.allValid)
        }

    @Test
    fun `scan marks QNN zip pack as localZipInstallModels when extracted files deleted and verified zip kept`() =
        runTest {
            val zipBytes = ByteArray(100)
            val actualSha = zipBytes.sha256Hex()
            val asset =
                createQnnPackAsset(
                    filename = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                    utilityType = UtilityType.SDXL_QNN_PACK,
                    packSubdir = LocalImageGenerationPaths.SDXL_QNN_SUBDIR,
                    installArtifacts = false,
                ).let { it.copy(metadata = it.metadata.copy(sha256 = actualSha)) }
            File(modelsDir, "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip").writeBytes(zipBytes)

            val result =
                scanner.scanAndCreateDirIfNotExist(
                    expectedModels = emptyMap(),
                    utilityAssets = listOf(asset),
                )

            assertTrue(result.missingModels.isEmpty())
            assertTrue(result.invalidModels.isEmpty())
            assertEquals(listOf(asset), result.localZipInstallModels)
            assertFalse(result.allValid)
        }

    @Test
    fun `scan marks QNN zip pack as invalidModels when same-size zip fails sha256 verification`() =
        runTest {
            val asset =
                createQnnPackAsset(
                    filename = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
                    utilityType = UtilityType.SDXL_QNN_PACK,
                    packSubdir = LocalImageGenerationPaths.SDXL_QNN_SUBDIR,
                    installArtifacts = false,
                )
            File(modelsDir, "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip").writeBytes(ByteArray(100))

            val result =
                scanner.scanAndCreateDirIfNotExist(
                    expectedModels = emptyMap(),
                    utilityAssets = listOf(asset),
                )

            assertTrue(result.localZipInstallModels.isEmpty())
            assertEquals(listOf(asset), result.invalidModels)
            assertFalse(result.allValid)
        }

    @Test
    fun `scan marks missing plain-file asset without local zip install handling`() =
        runTest {
            val asset = createAsset(filename = "model.gguf", sizeBytes = 4L)

            val result =
                scanner.scanAndCreateDirIfNotExist(
                    expectedModels = mapOf(ModelType.MAIN to asset),
                    utilityAssets = emptyList(),
                )

            assertEquals(listOf(asset), result.missingModels)
            assertTrue(result.localZipInstallModels.isEmpty())
            assertFalse(result.allValid)
        }

    private fun createCollidingUtilityAsset(
        localFileName: String,
        sizeBytes: Long,
        utilityType: UtilityType = UtilityType.TITLE_GENERATOR_ENCODER,
    ): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("utility-$localFileName"),
                    huggingFaceModelName = "",
                    huggingFacePath =
                        when (utilityType) {
                            UtilityType.ONNX_MODEL -> "embedding_model"
                            else -> "chat_title_generator"
                        },
                    remoteFileName = "model_quantized.onnx",
                    localFileName = localFileName,
                    sha256 = "sha-$localFileName",
                    sizeInBytes = sizeBytes,
                    modelFileFormat = ModelFileFormat.ONNX,
                    source = DownloadSource.HUGGING_FACE,
                    utilityType = utilityType,
                ),
            configurations = emptyList(),
        )
}
