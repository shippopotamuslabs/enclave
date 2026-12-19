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
    fun `fallback factory matches the null resolution`() {
        assertEquals(fallbackDownloadModelsResult(), (null as DownloadModelsResultUi?).toDomainOrFallback())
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
}
