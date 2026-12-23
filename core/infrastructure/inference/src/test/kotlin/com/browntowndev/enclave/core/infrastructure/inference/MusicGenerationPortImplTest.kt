package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.infrastructure.inference.media.MusicGenerationPortImpl
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.media.MusicGenerationSettings
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MusicGenerationPortImplTest {
    private val port = MusicGenerationPortImpl()

    @Test
    fun generateMusic_withoutSelectedModel_returnsConfigFailure() =
        runTest {
            // ENC-950: an unselected model is a visible configuration
            // failure, distinct from the unsupported-generation failure.
            val result = port.generateMusic("song", provider(modelName = null), MusicGenerationSettings())

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertTrue(
                result.exceptionOrNull()?.message?.contains("No model selected") == true,
            )
        }

    @Test
    fun generateMusic_blankModelName_returnsConfigFailure() =
        runTest {
            val result = port.generateMusic("song", provider(modelName = "  "), MusicGenerationSettings())

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertTrue(
                result.exceptionOrNull()?.message?.contains("No model selected") == true,
            )
        }

    @Test
    fun generateMusic_withSelectedModel_returnsUnsupportedFailure() =
        runTest {
            val result =
                port.generateMusic(
                    "song",
                    provider(modelName = "vendor/custom-music"),
                    MusicGenerationSettings(),
                )

            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull() is UnsupportedOperationException)
            assertTrue(
                result.exceptionOrNull()?.message ==
                    "Music generation is not available through Enclave functions yet.",
            )
        }

    private fun provider(modelName: String?): MediaProviderAsset =
        MediaProviderAsset(
            id = MediaProviderId("music-provider"),
            displayName = "Music",
            provider = ApiProvider.FAL,
            capability = MediaCapability.MUSIC,
            modelName = modelName,
            credentialAlias = "alias",
        )
}
