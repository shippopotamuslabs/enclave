package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.core.testing.FakeModelFileScanner
import com.browntowndev.enclave.domain.exception.ModelsDirectoryException
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Recording [CheckModelEligibilityUseCase] fake (ENC-28): returns [checkResult] for every call. */
private class FakeCheckModelEligibilityUseCase : CheckModelEligibilityUseCase() {
    var checkResult: List<LocalModelAsset> = emptyList()

    override fun check(
        newModels: Map<ModelType, LocalModelAsset>,
        utilityAssets: List<LocalModelAsset>,
        scanResult: ModelScanResult,
    ): List<LocalModelAsset> = checkResult
}

class CheckModelsUseCaseTest {
    private lateinit var fileScanner: FakeModelFileScanner
    private lateinit var checkModelEligibilityUseCase: FakeCheckModelEligibilityUseCase
    private lateinit var checkModelsUseCase: CheckModelsUseCase

    private val testAsset =
        LocalModelAsset(
            metadata =
                LocalModelMetadata(
                    id = LocalModelId("1"),
                    huggingFaceModelName = "TheBloke/Mistral-7B-v0.1-GGUF",
                    remoteFileName = "mistral-7b-v0.1.Q4_K_M.gguf",
                    localFileName = "mistral-7b-v0.1.Q4_K_M.gguf",
                    sha256 = "abc123",
                    sizeInBytes = 1024L,
                    modelFileFormat = ModelFileFormat.GGUF,
                ),
            configurations =
                listOf(
                    LocalModelConfiguration(
                        localModelId = LocalModelId("1"),
                        displayName = "Test Config",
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

    private val emptyScanResult =
        ModelScanResult(
            missingModels = emptyList(),
            partialDownloads = emptyMap(),
            invalidModels = emptyList(),
            allValid = true,
        )

    @BeforeEach
    fun setUp() {
        fileScanner = FakeModelFileScanner()
        checkModelEligibilityUseCase = FakeCheckModelEligibilityUseCase()
        checkModelsUseCase = CheckModelsUseCase(fileScanner, checkModelEligibilityUseCase)
    }

    @Test
    fun `all models ready returns empty models to download`() =
        runTest {
            // Given
            val scanResult = emptyScanResult.copy(allValid = true)

            fileScanner.scanResult = scanResult
            checkModelEligibilityUseCase.checkResult = emptyList()

            // When
            val result =
                checkModelsUseCase(
                    mapOf(ModelType.FAST to testAsset),
                )

            // Then
            assertTrue(result.modelsToDownload.isEmpty())
        }

    @Test
    fun `some models missing returns missing models`() =
        runTest {
            // Given
            val scanResult =
                ModelScanResult(
                    missingModels = listOf(testAsset),
                    partialDownloads = emptyMap(),
                    invalidModels = emptyList(),
                    allValid = false,
                )

            fileScanner.scanResult = scanResult
            checkModelEligibilityUseCase.checkResult = listOf(testAsset)

            // When
            val result = checkModelsUseCase(mapOf(ModelType.FAST to testAsset))

            // Then
            assertEquals(1, result.modelsToDownload.size)
            assertEquals(
                "TheBloke/Mistral-7B-v0.1-GGUF",
                result.modelsToDownload
                    .first()
                    .metadata.huggingFaceModelName,
            )
        }

    @Test
    fun `directory error throws ModelsDirectoryException`() =
        runTest {
            // Given
            val scanResultWithError =
                ModelScanResult(
                    missingModels = emptyList(),
                    partialDownloads = emptyMap(),
                    invalidModels = emptyList(),
                    allValid = true,
                    directoryError = true,
                )

            fileScanner.scanResult = scanResultWithError

            // When/Then - Should throw ModelsDirectoryException
            var exception: ModelsDirectoryException? = null
            try {
                checkModelsUseCase(mapOf(ModelType.FAST to testAsset))
            } catch (e: ModelsDirectoryException) {
                exception = e
            }

            assertNotNull(exception)
            assertTrue(exception!!.message!!.contains("models directory"))
        }

    @Test
    fun `missing models are returned for download`() =
        runTest {
            // Given
            fileScanner.scanResult = emptyScanResult
            checkModelEligibilityUseCase.checkResult = listOf(testAsset)

            // When
            val result = checkModelsUseCase(mapOf(ModelType.FAST to testAsset))

            // Then (ENC-270: domain returns values; it no longer logs)
            assertEquals(1, result.modelsToDownload.size)
        }

    @Test
    fun `returns empty download list when all ready`() =
        runTest {
            // Given
            fileScanner.scanResult = emptyScanResult
            checkModelEligibilityUseCase.checkResult = emptyList()

            // When
            val result = checkModelsUseCase(mapOf(ModelType.FAST to testAsset))

            // Then
            assertTrue(result.modelsToDownload.isEmpty())
        }

    @Test
    fun `utility assets are scanned and returned in result`() =
        runTest {
            val utilityAsset =
                testAsset.copy(
                    metadata =
                        testAsset.metadata.copy(
                            localFileName = "ggml-base.en.bin",
                            remoteFileName = "ggml-base.en.bin",
                            modelFileFormat = ModelFileFormat.BIN,
                            utilityType = UtilityType.WHISPER,
                        ),
                    configurations = emptyList(),
                )
            val scanResult =
                ModelScanResult(
                    missingModels = listOf(utilityAsset),
                    partialDownloads = emptyMap(),
                    invalidModels = emptyList(),
                    allValid = false,
                )

            fileScanner.scanResult = scanResult
            checkModelEligibilityUseCase.checkResult = listOf(utilityAsset)

            val result =
                checkModelsUseCase(
                    expectedModels = mapOf(ModelType.FAST to testAsset),
                    utilityAssets = listOf(utilityAsset),
                )

            assertEquals(listOf(utilityAsset), result.utilityAssets)
            assertEquals(listOf(utilityAsset), result.modelsToDownload)
        }
}
