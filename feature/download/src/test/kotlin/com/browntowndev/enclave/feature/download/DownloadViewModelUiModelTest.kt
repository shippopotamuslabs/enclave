package com.browntowndev.enclave.feature.download

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.LocalModelMetadata
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadModelsResult
import com.browntowndev.enclave.domain.model.download.FileProgress
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.core.testing.download.FakeModelDownloadOrchestrator
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(MainDispatcherRule::class)
class DownloadViewModelUiModelTest {
    private val orchestrator = FakeModelDownloadOrchestrator()
    private val errorHandler = FakeViewModelErrorHandler()
    private val optionalPackDecisionPort = FakeOptionalPackDecisionPort()

    private fun buildViewModel(result: DownloadModelsResult): DownloadViewModel =
        DownloadViewModel(
            orchestratorDeps = DownloadOrchestratorDeps(
            modelDownloadOrchestrator = orchestrator,
            observeDownloadWork =
                com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase(
                    com.browntowndev.enclave.core.testing.download
                        .FakeDownloadWorkObserverPort(),
                ),
            parseDownloadProgress =
                com.browntowndev.enclave.application.usecase.download.ParseDownloadProgressUseCase(
                    object : com.browntowndev.enclave.application.port.download.DownloadProgressParserPort {
                        override suspend fun parseProgress(currentDownloads: List<FileProgress>) = null
                    },
                ),
            ),
            optionalPackDeps = DownloadOptionalPackDeps(
            observeOptionalPackDecisions =
                com.browntowndev.enclave.application.usecase.download
                    .ObserveOptionalPackDecisionsUseCase(optionalPackDecisionPort),
            setOptionalPackDecision =
                com.browntowndev.enclave.application.usecase.download
                    .SetOptionalPackDecisionUseCase(optionalPackDecisionPort),
            errorHandler = errorHandler,
            loggingPort = FakeLoggingPort(),
            ),
            modelsResult = result,
            initialErrorMessage = null,
            autoStartDownloads = false,
        )

    private val emptyResult =
        DownloadModelsResult(
            allModels = emptyMap(),
            modelsToDownload = emptyList(),
            scanResult =
                ModelScanResult(
                    missingModels = emptyList(),
                    partialDownloads = emptyMap(),
                    allValid = true,
                ),
        )

    @Test
    fun `ModelType displayName returns correct names`() {
        assertEquals("Vision", ModelType.VISION.displayName())
        assertEquals("Draft One", ModelType.DRAFT_ONE.displayName())
        assertEquals("Draft Two", ModelType.DRAFT_TWO.displayName())
        assertEquals("Synthesis", ModelType.MAIN.displayName())
        assertEquals("Fast", ModelType.FAST.displayName())
        assertEquals("Thinking", ModelType.THINKING.displayName())
        assertEquals("Final Review", ModelType.FINAL_SYNTHESIS.displayName())
    }

    @Test
    fun `toUiModel uses role display name for single role`() {
        // Given - a FileProgress with a single ModelType
        val progress =
            FileProgress(
                filename = "test.bin",
                sha256 = "test_sha",
                bytesDownloaded = 100,
                totalBytes = 1000,
                status = FileStatus.DOWNLOADING,
                modelTypes = listOf(ModelType.DRAFT_ONE),
            )

        val result = emptyResult

        val viewModel = buildViewModel(emptyResult)

        // When
        val uiModel = with(viewModel) { progress.toUiModel() }

        // Then
        assertEquals("Draft One", uiModel.displayName)
    }

    @Test
    fun `toUiModel joins multiple roles with plus sign`() {
        // Given - a FileProgress with multiple ModelTypes
        val progress =
            FileProgress(
                filename = "test.bin",
                sha256 = "test_sha",
                bytesDownloaded = 100,
                totalBytes = 1000,
                status = FileStatus.DOWNLOADING,
                modelTypes = listOf(ModelType.VISION, ModelType.DRAFT_ONE),
            )

        val result = emptyResult

        val viewModel = buildViewModel(emptyResult)

        // When
        val uiModel = with(viewModel) { progress.toUiModel() }

        // Then
        assertEquals("Vision + Draft One", uiModel.displayName)
    }

    @Test
    fun `toUiModel uses utility display name when model types are empty`() {
        val whisperSha = "whisper-sha256"
        val utilityAsset =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("whisper"),
                        huggingFaceModelName = "ggerganov/whisper.cpp",
                        remoteFileName = "ggml-base.en.bin",
                        localFileName = "ggml-base.en.bin",
                        sha256 = whisperSha,
                        sizeInBytes = 147_964_211L,
                        modelFileFormat = ModelFileFormat.BIN,
                        utilityType = UtilityType.WHISPER,
                    ),
                configurations = emptyList(),
            )
        val modelsResult =
            DownloadModelsResult(
                allModels = emptyMap(),
                utilityAssets = listOf(utilityAsset),
                modelsToDownload = emptyList(),
                scanResult =
                    ModelScanResult(
                        missingModels = emptyList(),
                        partialDownloads = emptyMap(),
                        allValid = true,
                    ),
            )
        val progress =
            FileProgress(
                filename = "ggml-base.en.bin",
                sha256 = whisperSha,
                bytesDownloaded = 0,
                totalBytes = 147_964_211L,
                status = FileStatus.QUEUED,
                modelTypes = emptyList(),
            )

        val viewModel = buildViewModel(modelsResult)

        val uiModel = with(viewModel) { progress.toUiModel() }

        assertEquals("Speech Recognition", uiModel.displayName)
    }

    @Test
    fun `toUiModel uses embeddings display name from catalog or utility type`() {
        val embeddingSha = "6fd5d72fe4589f189f8ebc006442dbb529bb7ce38f8082112682524616046452"
        val utilityAsset =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("embeddings"),
                        huggingFaceModelName = "",
                        remoteFileName = "model_quantized.onnx",
                        localFileName = "model_quantized.onnx",
                        sha256 = embeddingSha,
                        sizeInBytes = 90_405_214L,
                        modelFileFormat = ModelFileFormat.ONNX,
                        displayName = "Embeddings",
                        utilityType = UtilityType.ONNX_MODEL,
                    ),
                configurations = emptyList(),
            )
        val modelsResult =
            DownloadModelsResult(
                allModels = emptyMap(),
                utilityAssets = listOf(utilityAsset),
                modelsToDownload = emptyList(),
                scanResult =
                    ModelScanResult(
                        missingModels = emptyList(),
                        partialDownloads = emptyMap(),
                        allValid = true,
                    ),
            )
        val progress =
            FileProgress(
                filename = "model_quantized.onnx",
                sha256 = embeddingSha,
                bytesDownloaded = 0,
                totalBytes = 90_405_214L,
                status = FileStatus.QUEUED,
                modelTypes = emptyList(),
            )

        val viewModel = buildViewModel(modelsResult)

        val uiModel = with(viewModel) { progress.toUiModel() }

        assertEquals("Embeddings", uiModel.displayName)
        assertEquals(UtilityType.ONNX_MODEL.displayName(), uiModel.displayName)
    }

    @Test
    fun `toUiModel maps sha256 from FileProgress to FileProgressUiModel`() {
        // Given - a FileProgress with a specific SHA256
        val progress =
            FileProgress(
                filename = "test.bin",
                sha256 = "abc123def456",
                bytesDownloaded = 100,
                totalBytes = 1000,
                status = FileStatus.DOWNLOADING,
                modelTypes = listOf(ModelType.MAIN),
            )

        val result = emptyResult

        val viewModel = buildViewModel(emptyResult)

        // When
        val uiModel = with(viewModel) { progress.toUiModel() }

        // Then - sha256 is properly mapped for use as LazyColumn key
        assertEquals("abc123def456", uiModel.sha256)
        assertEquals("test.bin", uiModel.filename)
    }

    @Test
    fun `FileProgressUiModel progress calculates correctly`() {
        // Given
        val uiModel =
            DownloadViewModel.FileProgressUiModel(
                filename = "test.bin",
                sha256 = "sha-test",
                displayName = "Main",
                bytesDownloaded = 500,
                totalBytes = 1000,
                status = FileStatusUi.DOWNLOADING,
                speedMBs = 10.0,
            )

        // Then
        assertEquals(0.5f, uiModel.progress)
    }

    @Test
    fun `FileProgressUiModel progress returns zero when totalBytes is zero`() {
        // Given
        val uiModel =
            DownloadViewModel.FileProgressUiModel(
                filename = "test.bin",
                sha256 = "sha-test",
                displayName = "Main",
                bytesDownloaded = 0,
                totalBytes = 0,
                status = FileStatusUi.QUEUED,
            )

        // Then
        assertEquals(0f, uiModel.progress)
    }

    @Test
    fun `ModelScanResult missingOrInvalidFileNames survive the ui roundtrip`() {
        val names = listOf("model.gguf", "mmproj.gguf")
        val domain =
            emptyResult.copy(
                scanResult =
                    ModelScanResult(
                        missingModels = emptyList(),
                        partialDownloads = emptyMap(),
                        allValid = false,
                        missingOrInvalidFileNames = names,
                    ),
            )

        val ui = domain.toUi()
        val roundTripped = ui.toDomain()

        assertEquals(names, ui.scanResult.missingOrInvalidFileNames)
        assertEquals(names, roundTripped.scanResult.missingOrInvalidFileNames)
    }

    @Test
    fun `viewModelKey is stable for equal results and changes when carried optionals change`() {
        val carriedAsset =
            LocalModelAsset(
                metadata =
                    LocalModelMetadata(
                        id = LocalModelId("chat"),
                        huggingFaceModelName = "hf/chat",
                        remoteFileName = "chat.gguf",
                        localFileName = "chat.gguf",
                        sha256 = "chat-sha",
                        sizeInBytes = 512L,
                        modelFileFormat = ModelFileFormat.GGUF,
                    ),
                configurations = emptyList(),
            )
        val withoutCarried = emptyResult.copy()
        val withCarried = emptyResult.copy(optionalModelsToDownload = listOf(carriedAsset))

        assertEquals(withoutCarried.toUi().viewModelKey(), withoutCarried.copy().toUi().viewModelKey())
        assertNotEquals(withoutCarried.toUi().viewModelKey(), withCarried.toUi().viewModelKey())
    }
}
