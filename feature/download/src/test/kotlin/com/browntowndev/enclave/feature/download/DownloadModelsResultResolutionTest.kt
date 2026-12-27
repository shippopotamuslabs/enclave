package com.browntowndev.enclave.feature.download

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1047: the UI-to-domain resolution for the download route's
 * ViewModel factory argument lives in the presentation-models layer
 * ([toDomainOrFallback]); the composable Route constructs no domain
 * result and performs no mapping itself.
 */
class DownloadModelsResultResolutionTest {
    @Test
    fun `null ui result resolves to the empty fallback domain result`() {
        val resolved = (null as DownloadModelsResultUi?).toDomainOrFallback()

        assertTrue(resolved.allModels.isEmpty())
        assertTrue(resolved.modelsToDownload.isEmpty())
        assertTrue(resolved.scanResult.missingModels.isEmpty())
        assertTrue(resolved.scanResult.partialDownloads.isEmpty())
        assertTrue(resolved.scanResult.allValid)
    }

    @Test
    fun `ui result resolves through the domain mapper`() {
        val ui =
            DownloadModelsResultUi(
                allModels = emptyMap(),
                modelsToDownload = emptyList(),
                scanResult =
                    ModelScanResultUi(
                        missingModels = emptyList(),
                        partialDownloads = mapOf("model.gguf" to 42L),
                        allValid = false,
                    ),
            )

        val resolved = ui.toDomainOrFallback()

        assertEquals(mapOf("model.gguf" to 42L), resolved.scanResult.partialDownloads)
        assertEquals(false, resolved.scanResult.allValid)
    }

    @Test
    fun `ui result drops assets with unresolvable utilityType`() {
        fun asset(
            fileName: String,
            utilityType: String?,
        ) = DownloadLocalModelAssetUi(
            metadata =
                DownloadLocalModelMetadataUi(
                    id = fileName,
                    huggingFaceModelName = "org/model",
                    remoteFileName = fileName,
                    localFileName = fileName,
                    sha256 = "abc123",
                    sizeInBytes = 1L,
                    modelFileFormat = "GGUF",
                    source = "HUGGING_FACE",
                    utilityType = utilityType,
                    requirement = "ESSENTIAL",
                ),
            configurations = emptyList(),
        )

        val dropped = asset("retired.zip", "RETIRED_UTILITY_TYPE")
        val kept = asset("model.gguf", null)
        val ui =
            DownloadModelsResultUi(
                allModels = mapOf("MAIN" to dropped, "DEFAULT" to kept),
                utilityAssets = listOf(dropped),
                modelsToDownload = listOf(dropped, kept),
                scanResult =
                    ModelScanResultUi(
                        missingModels = listOf(dropped, kept),
                        partialDownloads = emptyMap(),
                        allValid = false,
                    ),
                optionalModelsToDownload = listOf(dropped),
                availableToRedownload = listOf(dropped),
            )

        val resolved = ui.toDomainOrFallback()

        assertEquals(listOf("DEFAULT"), resolved.allModels.keys.map { it.name })
        assertTrue(resolved.utilityAssets.isEmpty())
        assertEquals(listOf("model.gguf"), resolved.modelsToDownload.map { it.metadata.localFileName })
        assertEquals(listOf("model.gguf"), resolved.scanResult.missingModels.map { it.metadata.localFileName })
        assertTrue(resolved.optionalModelsToDownload.isEmpty())
        assertTrue(resolved.availableToRedownload.isEmpty())
    }

    @Test
    fun `ui result keeps assets with resolvable utilityType name`() {
        val kept =
            DownloadLocalModelAssetUi(
                metadata =
                    DownloadLocalModelMetadataUi(
                        id = "whisper.bin",
                        huggingFaceModelName = "org/model",
                        remoteFileName = "whisper.bin",
                        localFileName = "whisper.bin",
                        sha256 = "abc123",
                        sizeInBytes = 1L,
                        modelFileFormat = "GGUF",
                        source = "HUGGING_FACE",
                        utilityType = "WHISPER",
                        requirement = "ESSENTIAL",
                    ),
                configurations = emptyList(),
            )
        val ui =
            DownloadModelsResultUi(
                allModels = emptyMap(),
                utilityAssets = listOf(kept),
                modelsToDownload = emptyList(),
                scanResult =
                    ModelScanResultUi(
                        missingModels = emptyList(),
                        partialDownloads = emptyMap(),
                        allValid = true,
                    ),
            )

        val resolved = ui.toDomainOrFallback()

        assertEquals(listOf("whisper.bin"), resolved.utilityAssets.map { it.metadata.localFileName })
    }
}
