package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.GenerationQuality
import com.browntowndev.enclave.domain.model.media.MusicGenerationSettings
import com.browntowndev.enclave.domain.model.media.VideoGenerationSettings
import org.junit.jupiter.api.Test

@Tag("slow")
class ActiveStudioGenerationCodecTest {
    @Test
    fun encodeDecode_roundTripsActiveGeneration() {
        val original =
            ActiveStudioGeneration(
                id = "gen-42",
                prompt = "sunset over mountains",
                mediaType = MediaCapability.IMAGE,
                settings = ImageGenerationSettings(generationCount = 2),
            )

        val encoded = ActiveStudioGenerationCodec.encode(original)
        val decoded = ActiveStudioGenerationCodec.decode(encoded)

        val roundTripped = requireNotNull(decoded) { "decode failed for: $encoded" }
        assertEquals(original.id, roundTripped.id)
        assertEquals(original.prompt, roundTripped.prompt)
        assertEquals(original.mediaType, roundTripped.mediaType)
        val originalSettings = original.settings as ImageGenerationSettings
        val decodedSettings = roundTripped.settings as ImageGenerationSettings
        assertEquals(originalSettings.generationCount, decodedSettings.generationCount)
        assertEquals(
            """{"id":"gen-42","prompt":"sunset over mountains","mediaType":"IMAGE","settingsKind":"image","aspectRatio":"ONE_ONE","quality":"SPEED","seed":"","generationCount":2,"img2ImgDenoiseStrength":0.75}""",
            encoded,
        )
    }

    @Test
    fun encodeDecode_roundTripsVideoMusicAndEscapes() {
        val video =
            ActiveStudioGeneration(
                id = "id\"\\",
                prompt = "a\"b\\c\n/\u0001",
                mediaType = MediaCapability.VIDEO,
                settings =
                    VideoGenerationSettings(
                        aspectRatio = AspectRatio.SIXTEEN_NINE,
                        quality = GenerationQuality.HD,
                        videoDuration = 8,
                        videoResolution = "720p",
                        autoGenerateVideo = true,
                        referenceImageUri = "content://ref",
                        seed = "42",
                    ),
            )
        val videoEncoded = ActiveStudioGenerationCodec.encode(video)
        assertEquals(video, ActiveStudioGenerationCodec.decode(videoEncoded))
        assertFalse(videoEncoded.contains(" "))
        assertTrue(videoEncoded.contains("\\n"))
        assertTrue(videoEncoded.contains("\\u0001"))

        val music =
            ActiveStudioGeneration(
                id = "m",
                prompt = "beat",
                mediaType = MediaCapability.MUSIC,
                settings = MusicGenerationSettings(duration = 45, tempo = 90),
            )
        val musicEncoded = ActiveStudioGenerationCodec.encode(music)
        assertEquals(
            """{"id":"m","prompt":"beat","mediaType":"MUSIC","settingsKind":"music","duration":45,"tempo":90}""",
            musicEncoded,
        )
        assertEquals(music, ActiveStudioGenerationCodec.decode(musicEncoded))
    }
}
