package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.GenerationQuality
import com.browntowndev.enclave.domain.model.media.ImageGenerationSettings
import com.browntowndev.enclave.domain.model.media.MusicGenerationSettings
import com.browntowndev.enclave.domain.model.media.StudioModelOverride
import com.browntowndev.enclave.domain.model.media.VideoGenerationSettings
import com.browntowndev.enclave.application.port.repository.ActiveStudioGeneration
import org.json.JSONObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * Byte-identical check against Android `org.json.JSONObject`, which is what
 * [ActiveStudioGenerationCodec] used to call. Robolectric supplies the real
 * org.json implementation; the codec tests themselves are plain JUnit.
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ActiveStudioGenerationCodecOrgJsonParityTest {
    @Test
    fun encode_matchesOrgJsonForEachSettingsShape() {
        val samples =
            listOf(
                ActiveStudioGeneration(
                    id = "gen-42",
                    prompt = "sunset over mountains",
                    mediaType = MediaCapability.IMAGE,
                    settings = ImageGenerationSettings(generationCount = 2),
                ),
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
                ),
                ActiveStudioGeneration(
                    id = "m",
                    prompt = "beat",
                    mediaType = MediaCapability.MUSIC,
                    settings = MusicGenerationSettings(duration = 45, tempo = 90),
                ),
                ActiveStudioGeneration(
                    id = "gen-42",
                    prompt = "sunset over mountains",
                    mediaType = MediaCapability.IMAGE,
                    settings =
                        ImageGenerationSettings(
                            generationCount = 2,
                            referenceImageUri = "file://ref",
                            imageResolution = "1024",
                            diffusionSteps = 20,
                            img2ImgDenoiseStrength = 0.35f,
                        ),
                    override = StudioModelOverride.Local(LocalModelConfigurationId("local-1"), "Local"),
                ),
                ActiveStudioGeneration(
                    id = "api",
                    prompt = "p",
                    mediaType = MediaCapability.IMAGE,
                    settings = ImageGenerationSettings(),
                    override = StudioModelOverride.Api(ApiModelConfigurationId("api-1"), "Api"),
                ),
                ActiveStudioGeneration(
                    id = "prov",
                    prompt = "p",
                    mediaType = MediaCapability.IMAGE,
                    settings = ImageGenerationSettings(),
                    override = StudioModelOverride.MediaProvider(MediaProviderId("fal-1"), "Fal Aura"),
                ),
            )
        samples.forEach { generation ->
            assertEquals(legacyOrgJson(generation), ActiveStudioGenerationCodec.encode(generation))
        }
    }

    /**
     * The previous production encoder, kept here only as the oracle.
     */
    private fun legacyOrgJson(generation: ActiveStudioGeneration): String {
        val json =
            JSONObject()
                .put("id", generation.id)
                .put("prompt", generation.prompt)
                .put("mediaType", generation.mediaType.name)
        when (val settings = generation.settings) {
            is ImageGenerationSettings -> {
                json.put("settingsKind", "image")
                json.put("aspectRatio", settings.aspectRatio.name)
                json.put("quality", settings.quality.name)
                settings.referenceImageUri?.let { json.put("referenceImageUri", it) }
                json.put("seed", settings.seed)
                json.put("generationCount", settings.generationCount)
                settings.imageResolution?.let { json.put("imageResolution", it) }
                settings.diffusionSteps?.let { json.put("diffusionSteps", it) }
                json.put("img2ImgDenoiseStrength", settings.img2ImgDenoiseStrength.toDouble())
            }
            is VideoGenerationSettings -> {
                json.put("settingsKind", "video")
                json.put("aspectRatio", settings.aspectRatio.name)
                json.put("quality", settings.quality.name)
                settings.referenceImageUri?.let { json.put("referenceImageUri", it) }
                json.put("seed", settings.seed)
                json.put("videoDuration", settings.videoDuration)
                json.put("videoResolution", settings.videoResolution)
                json.put("autoGenerateVideo", settings.autoGenerateVideo)
            }
            is MusicGenerationSettings -> {
                json.put("settingsKind", "music")
                json.put("duration", settings.duration)
                json.put("tempo", settings.tempo)
            }
        }
        generation.override?.let { override ->
            val overrideJson = JSONObject().put("displayName", override.displayName)
            when (override) {
                is StudioModelOverride.Local -> {
                    overrideJson.put("kind", "local")
                    overrideJson.put("id", override.configId.value)
                }
                is StudioModelOverride.Api -> {
                    overrideJson.put("kind", "api")
                    overrideJson.put("id", override.configId.value)
                }
                is StudioModelOverride.MediaProvider -> {
                    overrideJson.put("kind", "media_provider")
                    overrideJson.put("id", override.providerId.value)
                }
            }
            json.put("override", overrideJson)
        }
        return json.toString()
    }
}
