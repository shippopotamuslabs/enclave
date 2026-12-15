package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class CheckModelEligibilityUseCaseTest {
    private lateinit var useCase: CheckModelEligibilityUseCase
    private lateinit var mockLogger: FakeLoggingPort

    @BeforeEach
    fun setup() {
        mockLogger = FakeLoggingPort()
        useCase = CheckModelEligibilityUseCase()
    }

    private fun createModelAsset(
        sha256: String,
        sizeInBytes: Long = 1000000L,
        modelFileFormat: ModelFileFormat = ModelFileFormat.LITERTLM,
        localFileName: String = "model.litertlm",
        displayName: String = "Test Config",
        thinkingEnabled: Boolean = false,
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
                    modelFileFormat = modelFileFormat,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        localModelId = LocalModelId("1"),
                        displayName = displayName,
                        maxTokens = 2048,
                        contextWindow = 2048,
                        temperature = 0.7,
                        topP = 0.95,
                        topK = 40,
                        repetitionPenalty = 1.0,
                        thinkingEnabled = thinkingEnabled,
                        systemPrompt = "You are helpful.",
                    ),
                ),
        )

    @Test
    fun `check returns models for missing files`() {
        val asset =
            createModelAsset(
                sha256 = "abc123",
                localFileName = "main.litertlm",
            )
        val scanResult =
            ModelScanResult(
                missingModels = listOf(asset),
                partialDownloads = emptyMap(),
                invalidModels = emptyList(),
                allValid = false,
                directoryError = false,
            )

        val result =
            useCase.check(
                newModels = mapOf(ModelType.MAIN to asset),
                scanResult = scanResult,
            )

        assertTrue(result.isNotEmpty())
        assertEquals(1, result.size)
    }

    @Test
    fun `check handles empty scan result (all valid)`() {
        val asset = createModelAsset(sha256 = "abc123")
        val scanResult =
            ModelScanResult(
                missingModels = emptyList(),
                partialDownloads = emptyMap(),
                invalidModels = emptyList(),
                allValid = true,
                directoryError = false,
            )

        val result =
            useCase.check(
                newModels = mapOf(ModelType.MAIN to asset),
                scanResult = scanResult,
            )

        assertTrue(result.isEmpty())
    }

    @Test
    fun `check handles multiple missing models`() {
        val asset1 =
            createModelAsset(
                sha256 = "abc123",
                localFileName = "main1.litertlm",
            )
        val asset2 =
            createModelAsset(
                sha256 = "def456",
                localFileName = "vision.litertlm",
            )
        val scanResult =
            ModelScanResult(
                missingModels = listOf(asset1, asset2),
                partialDownloads = emptyMap(),
                invalidModels = emptyList(),
                allValid = false,
                directoryError = false,
            )

        val result =
            useCase.check(
                newModels = mapOf(ModelType.MAIN to asset1, ModelType.VISION to asset2),
                scanResult = scanResult,
            )

        assertEquals(2, result.size)
    }

    @Test
    fun `check returns empty list when no missing partial or invalid`() {
        val asset =
            createModelAsset(
                sha256 = "abc123",
                localFileName = "main.litertlm",
            )
        val scanResult =
            ModelScanResult(
                missingModels = emptyList(),
                partialDownloads = emptyMap(),
                invalidModels = emptyList(),
                allValid = true,
                directoryError = false,
            )

        val result =
            useCase.check(
                newModels = mapOf(ModelType.MAIN to asset),
                scanResult = scanResult,
            )

        assertTrue(result.isEmpty())
    }

    @Test
    fun `check includes models with partial downloads`() {
        val asset =
            createModelAsset(
                sha256 = "abc123",
                localFileName = "main.litertlm",
            )
        val scanResult =
            ModelScanResult(
                missingModels = emptyList(),
                partialDownloads = mapOf("main.litertlm" to 500000L),
                invalidModels = emptyList(),
                allValid = false,
                directoryError = false,
            )

        val result =
            useCase.check(
                newModels = mapOf(ModelType.MAIN to asset),
                scanResult = scanResult,
            )

        assertTrue(result.any { it.metadata.sha256 == "abc123" })
    }

    @Test
    fun `check includes invalid models due to MD5 mismatch`() {
        val asset =
            createModelAsset(
                sha256 = "abc123",
                localFileName = "main.litertlm",
            )

        val scanResult =
            ModelScanResult(
                missingModels = emptyList(),
                partialDownloads = emptyMap(),
                invalidModels = listOf(asset),
                allValid = false,
                directoryError = false,
            )

        val result =
            useCase.check(
                newModels = mapOf(ModelType.MAIN to asset),
                scanResult = scanResult,
            )

        assertTrue(result.any { it.metadata.sha256 == "abc123" })
    }

    @Test
    fun `check preserves slot specific assets with same SHA256`() {
        val asset1 =
            createModelAsset(
                sha256 = "shared-sha256",
                localFileName = "shared.litertlm",
                displayName = "Gemma 4 E4B (Vision)",
            )
        val asset2 =
            createModelAsset(
                sha256 = "shared-sha256",
                localFileName = "shared.litertlm",
                displayName = "Gemma 4 E4B (Fast)",
            )
        val asset3 =
            createModelAsset(
                sha256 = "shared-sha256",
                localFileName = "shared.litertlm",
                displayName = "Gemma 4 E4B (Thinking)",
                thinkingEnabled = true,
            )
        val scanResult =
            ModelScanResult(
                missingModels = listOf(asset1, asset2, asset3),
                partialDownloads = emptyMap(),
                invalidModels = emptyList(),
                allValid = false,
                directoryError = false,
            )

        val result =
            useCase.check(
                newModels =
                    mapOf(
                        ModelType.VISION to asset1,
                        ModelType.FAST to asset2,
                        ModelType.THINKING to asset3,
                    ),
                scanResult = scanResult,
            )

        assertEquals(3, result.size)
        assertEquals(
            setOf("Gemma 4 E4B (Vision)", "Gemma 4 E4B (Fast)", "Gemma 4 E4B (Thinking)"),
            result.map { it.configurations.first().displayName }.toSet(),
        )
    }

    @Test
    fun `check includes utility assets with partial downloads`() {
        val baseAsset =
            createModelAsset(
                sha256 = "whisper-sha",
                modelFileFormat = ModelFileFormat.BIN,
                localFileName = "ggml-base.en.bin",
            )
        val utilityAsset =
            baseAsset.copy(
                metadata = baseAsset.metadata.copy(utilityType = UtilityType.WHISPER),
                configurations = emptyList(),
            )
        val scanResult =
            ModelScanResult(
                missingModels = emptyList(),
                partialDownloads = mapOf("ggml-base.en.bin" to 50L),
                invalidModels = emptyList(),
                allValid = false,
                directoryError = false,
            )

        val result =
            useCase.check(
                newModels = emptyMap(),
                utilityAssets = listOf(utilityAsset),
                scanResult = scanResult,
            )

        assertEquals(listOf(utilityAsset), result)
    }

    @Test
    fun `check includes localZipInstallModels and deduplicates with missingModels`() {
        val missingChat =
            createModelAsset(
                sha256 = "chat-sha",
                localFileName = "chat.litertlm",
            )
        val localZipPack =
            createModelAsset(
                sha256 = "sdxl-zip-sha",
                modelFileFormat = ModelFileFormat.BIN,
                localFileName = "sdxl.zip",
            ).copy(
                metadata =
                    createModelAsset(
                        sha256 = "sdxl-zip-sha",
                        modelFileFormat = ModelFileFormat.BIN,
                        localFileName = "sdxl.zip",
                    ).metadata.copy(utilityType = UtilityType.SDXL_QNN_PACK),
                configurations = emptyList(),
            )
        val scanResult =
            ModelScanResult(
                missingModels = listOf(missingChat, localZipPack),
                partialDownloads = emptyMap(),
                invalidModels = emptyList(),
                localZipInstallModels = listOf(localZipPack),
                allValid = false,
                directoryError = false,
            )

        val result =
            useCase.check(
                newModels = mapOf(ModelType.MAIN to missingChat),
                utilityAssets = listOf(localZipPack),
                scanResult = scanResult,
            )

        assertEquals(listOf(missingChat, localZipPack), result)
    }

    @Test
    fun `check returns localZipInstallModels when only local zips need extraction`() {
        val localZipPack =
            createModelAsset(
                sha256 = "sd15-zip-sha",
                modelFileFormat = ModelFileFormat.BIN,
                localFileName = "AnythingV5.zip",
            ).copy(
                metadata =
                    createModelAsset(
                        sha256 = "sd15-zip-sha",
                        modelFileFormat = ModelFileFormat.BIN,
                        localFileName = "AnythingV5.zip",
                    ).metadata.copy(utilityType = UtilityType.SD15_QNN_PACK),
                configurations = emptyList(),
            )
        val scanResult =
            ModelScanResult(
                missingModels = emptyList(),
                partialDownloads = emptyMap(),
                invalidModels = emptyList(),
                localZipInstallModels = listOf(localZipPack),
                allValid = false,
                directoryError = false,
            )

        val result =
            useCase.check(
                newModels = emptyMap(),
                utilityAssets = listOf(localZipPack),
                scanResult = scanResult,
            )

        assertEquals(listOf(localZipPack), result)
    }
}
