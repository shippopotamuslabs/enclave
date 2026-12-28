package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class InitializeFileProgressUseCaseTest {
    private lateinit var useCase: InitializeFileProgressUseCase

    @BeforeEach
    fun setup() {
        useCase = InitializeFileProgressUseCase()
    }

    @Test
    fun invoke_createsFileProgressList_fromMissingModels() {
        // Given
        val asset =
            createLocalModelAsset(
                modelType = ModelType.MAIN,
                localFileName = "main.litertlm",
                sha256 = "abc123",
                sizeInBytes = 1000000L,
            )

        val scanResult =
            ModelScanResult(
                missingModels = listOf(asset),
                partialDownloads = emptyMap(),
                allValid = false,
                directoryError = false,
            )

        val allModels = mapOf(ModelType.MAIN to asset)

        // When
        val result = useCase(scanResult, allModels)

        // Then
        assertEquals(1, result.fileProgressList.size)
        assertEquals("main.litertlm", result.fileProgressList.first().filename)
        assertEquals(0L, result.fileProgressList.first().bytesDownloaded)
        assertEquals(1000000L, result.fileProgressList.first().totalBytes)
        assertEquals(FileStatus.QUEUED, result.fileProgressList.first().status)
    }

    @Test
    fun invoke_handlesPartialDownloads() {
        // Given
        val asset =
            createLocalModelAsset(
                modelType = ModelType.MAIN,
                localFileName = "main.litertlm",
                sha256 = "abc123",
                sizeInBytes = 1000000L,
            )

        val scanResult =
            ModelScanResult(
                missingModels = emptyList(),
                partialDownloads = mapOf("main.litertlm" to 500000L),
                allValid = false,
                directoryError = false,
            )

        val allModels = mapOf(ModelType.MAIN to asset)

        // When
        val result = useCase(scanResult, allModels)

        // Then
        assertEquals(1, result.fileProgressList.size)
        assertEquals(500000L, result.fileProgressList.first().bytesDownloaded)
        assertEquals(FileStatus.DOWNLOADING, result.fileProgressList.first().status)
    }

    @Test
    fun invoke_calculatesOverallProgress() {
        // Given
        val mainAsset =
            createLocalModelAsset(
                modelType = ModelType.MAIN,
                localFileName = "main.litertlm",
                sha256 = "abc123",
                sizeInBytes = 1000000L,
            )

        val visionAsset =
            createLocalModelAsset(
                modelType = ModelType.VISION,
                localFileName = "vision.litertlm",
                sha256 = "vision123",
                sizeInBytes = 2000000L,
            )

        val scanResult =
            ModelScanResult(
                missingModels = listOf(mainAsset, visionAsset),
                partialDownloads = emptyMap(),
                allValid = false,
                directoryError = false,
            )

        val allModels =
            mapOf(
                ModelType.MAIN to mainAsset,
                ModelType.VISION to visionAsset,
            )

        // When
        val result = useCase(scanResult, allModels)

        // Then
        assertEquals(2, result.fileProgressList.size)
        assertEquals(2, result.modelsTotal)
    }

    @Test
    fun invoke_handlesExistingFailedDownloads() {
        // Given
        val asset =
            createLocalModelAsset(
                modelType = ModelType.MAIN,
                localFileName = "main.litertlm",
                sha256 = "abc123",
                sizeInBytes = 1000000L,
            )

        val scanResult =
            ModelScanResult(
                missingModels = listOf(asset),
                partialDownloads = emptyMap(),
                allValid = false,
                directoryError = false,
            )

        val allModels = mapOf(ModelType.MAIN to asset)

        val existingDownloads =
            listOf(
                FileProgress(
                    filename = "main.litertlm",
                    sha256 = "abc123",
                    modelTypes = listOf(ModelType.MAIN),
                    bytesDownloaded = 750000L,
                    totalBytes = 1000000L,
                    status = FileStatus.FAILED,
                ),
            )

        // When
        val result = useCase(scanResult, allModels, existingDownloads)

        // Then
        assertEquals(1, result.fileProgressList.size)
        assertEquals(750000L, result.fileProgressList.first().bytesDownloaded)
    }

    @Test
    fun invoke_handlesMultipleModelTypes() {
        // Given - Multiple configurations with same remote file
        val mainAsset =
            createLocalModelAsset(
                modelType = ModelType.MAIN,
                localFileName = "shared.litertlm",
                sha256 = "abc123",
                sizeInBytes = 1000000L,
            )

        val fastAsset =
            createLocalModelAsset(
                modelType = ModelType.DEFAULT,
                localFileName = "shared.litertlm",
                sha256 = "abc123",
                sizeInBytes = 1000000L,
            )

        val scanResult =
            ModelScanResult(
                missingModels = listOf(mainAsset), // Only need one in missingModels since they share SHA
                partialDownloads = emptyMap(),
                allValid = false,
                directoryError = false,
            )

        val allModels =
            mapOf(
                ModelType.MAIN to mainAsset,
                ModelType.DEFAULT to fastAsset,
            )

        // When
        val result = useCase(scanResult, allModels)

        // Then
        assertEquals(1, result.fileProgressList.size)
        assertTrue(
            result.fileProgressList
                .first()
                .modelTypes
                .contains(ModelType.MAIN),
        )
        assertTrue(
            result.fileProgressList
                .first()
                .modelTypes
                .contains(ModelType.DEFAULT),
        )
    }

    @Test
    fun invoke_tracksUtilityAssetsWithoutModelTypes() {
        val utilityAsset =
            createLocalModelAsset(
                modelType = ModelType.MAIN,
                localFileName = "ggml-base.en.bin",
                sha256 = "whisper-sha",
                sizeInBytes = 147_964_211L,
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
                        utilityType = UtilityType.WHISPER,
                    ),
                configurations = emptyList(),
            )
        val scanResult =
            ModelScanResult(
                missingModels = listOf(utilityAsset),
                partialDownloads = emptyMap(),
                allValid = false,
                directoryError = false,
            )

        val result =
            useCase(
                scanResult = scanResult,
                allModels = emptyMap(),
                utilityAssets = listOf(utilityAsset),
            )

        assertEquals(1, result.fileProgressList.size)
        assertEquals("ggml-base.en.bin", result.fileProgressList.first().filename)
        assertTrue(
            result.fileProgressList
                .first()
                .modelTypes
                .isEmpty(),
        )
        assertEquals(1, result.modelsTotal)
        assertEquals(0, result.modelsComplete)
    }

    @Test
    fun `invoke includes localZipInstallModels in progress list and missing count`() {
        val localZipAsset =
            createLocalModelAsset(
                modelType = ModelType.IMAGE_GENERATION,
                localFileName = "AnythingV5.zip",
                sha256 = "sd15-zip-sha",
                sizeInBytes = 1_000_000L,
            ).copy(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("sd15-qnn"),
                        huggingFaceModelName = "xororz/sd-mnn",
                        remoteFileName = "AnythingV5.zip",
                        localFileName = "AnythingV5.zip",
                        sha256 = "sd15-zip-sha",
                        sizeInBytes = 1_000_000L,
                        modelFileFormat = ModelFileFormat.BIN,
                        utilityType = UtilityType.SD15_QNN_PACK,
                    ),
                configurations = emptyList(),
            )
        val scanResult =
            ModelScanResult(
                missingModels = emptyList(),
                partialDownloads = emptyMap(),
                localZipInstallModels = listOf(localZipAsset),
                allValid = false,
                directoryError = false,
            )

        val result =
            useCase(
                scanResult = scanResult,
                allModels = emptyMap(),
                utilityAssets = listOf(localZipAsset),
            )

        assertEquals(1, result.fileProgressList.size)
        assertEquals("AnythingV5.zip", result.fileProgressList.single().filename)
        assertEquals(1, result.modelsTotal)
        assertEquals(0, result.modelsComplete)
    }

    private fun createLocalModelAsset(
        modelType: ModelType,
        localFileName: String,
        sha256: String,
        sizeInBytes: Long,
    ): LocalModelAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("1"),
                    huggingFaceModelName = "test/model",
                    remoteFileName = localFileName,
                    localFileName = localFileName,
                    sha256 = sha256,
                    sizeInBytes = sizeInBytes,
                    modelFileFormat = ModelFileFormat.LITERTLM,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        localModelId = LocalModelId("1"),
                        displayName = "${modelType.name} Config",
                        maxTokens = 2048,
                        contextWindow = 2048,
                        temperature = 0.7,
                        topP = 0.9,
                        topK = 40,
                        repetitionPenalty = 1.0,
                        systemPrompt = "You are a helpful assistant.",
                    ),
                ),
        )
}
