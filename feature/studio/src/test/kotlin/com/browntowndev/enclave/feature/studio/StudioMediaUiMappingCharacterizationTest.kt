package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.port.repository.StudioMediaAsset
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Characterization tests pinning the current [StudioMediaAsset.toUi] media-type
 * mapping before StudioMediaUi.mediaType moves off the domain type (ENC-796).
 */
@Tag("characterization")
class StudioMediaUiMappingCharacterizationTest {
    private fun asset(mediaType: String): StudioMediaAsset =
        StudioMediaAsset(
            id = "asset-1",
            localUri = "file:///missing-media",
            prompt = "Prompt",
            mediaType = mediaType,
            createdAt = 1L,
        )

    @Test
    fun toUi_videoAsset_mapsToVideo() {
        assertEquals(AlbumMediaTypeUi.VIDEO, asset("VIDEO").toUi().mediaType)
    }

    @Test
    fun toUi_musicAsset_mapsToMusic() {
        assertEquals(AlbumMediaTypeUi.MUSIC, asset("MUSIC").toUi().mediaType)
    }

    @Test
    fun toUi_imageAsset_mapsToImage() {
        assertEquals(AlbumMediaTypeUi.IMAGE, asset("IMAGE").toUi().mediaType)
    }

    @Test
    fun toUi_unknownAssetType_fallsBackToImage() {
        assertEquals(AlbumMediaTypeUi.IMAGE, asset("NOT_A_TYPE").toUi().mediaType)
    }

    @Test
    fun toUi_lowercaseAssetType_fallsBackToImage() {
        assertEquals(AlbumMediaTypeUi.IMAGE, asset("video").toUi().mediaType)
    }
}
