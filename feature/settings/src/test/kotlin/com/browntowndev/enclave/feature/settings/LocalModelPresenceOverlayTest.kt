package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.modelconfig.LocalModelPresenceRow
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.download.PackPresenceState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LocalModelPresenceOverlayTest {
    private val asset =
        LocalModelAssetUi(
            metadataId = "qwen-model",
            huggingFaceModelName = "test/qwen.gguf",
            friendlyName = "Qwen 3.5 2B",
            providerName = "test",
            format = "GGUF",
            remoteFileName = "qwen.gguf",
            sizeInBytes = 1_000_000L,
            configurations = listOf(LocalModelConfigUi(id = "cfg-1", displayName = "Default")),
        )

    @Test
    fun `absent on disk overlays not-present even with presets registered`() {
        val presence =
            mapOf(
                LocalModelId("qwen-model") to
                    LocalModelPresenceRow(
                        assetId = LocalModelId("qwen-model"),
                        presence = PackPresenceState.NEEDS_DOWNLOAD,
                        hasFailedDownload = false,
                    ),
            )

        val result = asset.withLocalModelPresence(presence)

        assertFalse(result.isFilesPresent)
        assertFalse(result.hasFailedDownload)
    }

    @Test
    fun `present on disk overlays installed`() {
        val presence =
            mapOf(
                LocalModelId("qwen-model") to
                    LocalModelPresenceRow(
                        assetId = LocalModelId("qwen-model"),
                        presence = PackPresenceState.INSTALLED,
                        hasFailedDownload = false,
                    ),
            )

        val result = asset.withLocalModelPresence(presence)

        assertTrue(result.isFilesPresent)
    }

    @Test
    fun `failed download flag overlays with not-present`() {
        val presence =
            mapOf(
                LocalModelId("qwen-model") to
                    LocalModelPresenceRow(
                        assetId = LocalModelId("qwen-model"),
                        presence = PackPresenceState.NEEDS_DOWNLOAD,
                        hasFailedDownload = true,
                    ),
            )

        val result = asset.withLocalModelPresence(presence)

        assertFalse(result.isFilesPresent)
        assertTrue(result.hasFailedDownload)
    }

    @Test
    fun `missing row keeps installed default`() {
        val result = asset.withLocalModelPresence(emptyMap())

        assertTrue(result.isFilesPresent)
        assertEquals(asset, result)
    }
}
