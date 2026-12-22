package com.browntowndev.enclave.feature.studio.service

import android.content.Intent
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.GenerationQuality
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.MusicGenerationSettings
import com.browntowndev.enclave.domain.model.media.VideoGenerationSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class StudioGenerationIntentCodecTest {
    @Test
    fun `music settings round trip through intent extras`() {
        val intent = Intent()
        val settings = MusicGenerationSettings(duration = 45, tempo = 95)

        StudioGenerationIntentCodec.writeSettings(intent, settings)

        assertEquals(settings, StudioGenerationIntentCodec.readSettings(intent))
    }

    @Test
    fun `video settings round trip through intent extras`() {
        val intent = Intent()
        val settings =
            VideoGenerationSettings(
                aspectRatio = AspectRatio.SIXTEEN_NINE,
                quality = GenerationQuality.HIGH,
                videoDuration = 12,
                videoResolution = "720p",
                autoGenerateVideo = true,
                referenceImageUri = "content://image",
                seed = "42",
            )

        StudioGenerationIntentCodec.writeSettings(intent, settings)

        assertEquals(settings, StudioGenerationIntentCodec.readSettings(intent))
    }

    @Test
    fun `INT-SVC-001 foreground intent round trips diffusion steps for studio service`() {
        val intent = Intent()
        val settings =
            ImageGenerationSettings(
                aspectRatio = AspectRatio.THREE_FOUR,
                quality = GenerationQuality.QUALITY,
                referenceImageUri = "content://ref",
                seed = "seed",
                generationCount = 3,
                imageResolution = "1024x1024",
                diffusionSteps = 24,
                img2ImgDenoiseStrength = 0.4f,
            )

        StudioGenerationIntentCodec.writeSettings(intent, settings)

        assertEquals(settings, StudioGenerationIntentCodec.readSettings(intent))
    }
}
