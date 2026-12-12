package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.usecase.media.GetProviderCapabilitiesUseCase
import com.browntowndev.enclave.domain.model.inference.GenerateImageToolParams
import com.browntowndev.enclave.domain.model.inference.GenerateVideoToolParams
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.media.AspectRatio
import com.browntowndev.enclave.domain.model.media.GenerationQuality
import com.browntowndev.enclave.domain.model.media.ProviderCapabilities
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MediaToolDefinitionFactoryImplTest {
    private val getProviderCapabilitiesUseCase = FakeGetProviderCapabilitiesUseCase()
    private val factory = MediaToolDefinitionFactoryImpl(getProviderCapabilitiesUseCase)

    @Test
    fun `buildImageToolDefinition creates restricted schema for OpenAI`() {
        val caps =
            ProviderCapabilities(
                supportedAspectRatios = listOf(AspectRatio.ONE_ONE, AspectRatio.SIXTEEN_NINE),
                supportedImageQualities = listOf(GenerationQuality.SPEED, GenerationQuality.HD),
                supportedVideoQualities = emptyList(),
                supportedVideoResolutions = emptyList(),
                supportedVideoDurations = emptyList(),
                supportsVideo = false,
            )
        getProviderCapabilitiesUseCase.capabilitiesByProviderId["openai"] = caps

        val toolDef = factory.buildImageToolDefinition("openai")

        val schema = toolDef.schema
        val properties = schema.properties

        // Check aspect_ratio enum
        val aspectRatioEnum = properties["aspect_ratio"]!!.jsonObject["enum"]!!.jsonArray
        assertEquals(2, aspectRatioEnum.size)
        assertTrue(aspectRatioEnum.any { it.jsonPrimitive.content == "1:1" })
        assertTrue(aspectRatioEnum.any { it.jsonPrimitive.content == "16:9" })

        // Check quality enum
        val qualityEnum = properties["quality"]!!.jsonObject["enum"]!!.jsonArray
        assertEquals(2, qualityEnum.size)
        assertTrue(qualityEnum.any { it.jsonPrimitive.content == "speed" })
        assertTrue(qualityEnum.any { it.jsonPrimitive.content == "hd" })

        // Byte-identical to the former application factory for the same caps:
        // property/enum order and spelling, descriptions, integer min/max,
        // required list, parameters class, and schemaOverride wire form.
        assertEquals("generate_image", toolDef.name)
        assertEquals(
            "Generate an image from a text description. " +
                "Use this when the user asks you to create, draw, or generate an image, illustration, or picture.",
            toolDef.description,
        )
        assertEquals(GenerateImageToolParams::class, toolDef.parametersClass)
        assertEquals(listOf("prompt"), schema.required)
        assertEquals(
            """{"prompt":{"type":"string","description":"A detailed description of the image to generate."},"aspect_ratio":{"type":"string","description":"Aspect ratio for the generated image.","enum":["1:1","16:9"]},"quality":{"type":"string","description":"Quality preset for generation.","enum":["speed","hd"]},"count":{"type":"integer","description":"Number of images to generate (1-4).","minimum":1,"maximum":4}}""",
            properties.toString(),
        )
        assertEquals(
            """{"type":"object","properties":{"prompt":{"type":"string","description":"A detailed description of the image to generate."},"aspect_ratio":{"type":"string","description":"Aspect ratio for the generated image.","enum":["1:1","16:9"]},"quality":{"type":"string","description":"Quality preset for generation.","enum":["speed","hd"]},"count":{"type":"integer","description":"Number of images to generate (1-4).","minimum":1,"maximum":4}},"required":["prompt"]}""",
            toolDef.schemaOverride.toString(),
        )
    }

    @Test
    fun `buildVideoToolDefinition creates restricted schema for Google`() {
        val caps =
            ProviderCapabilities(
                supportedAspectRatios = listOf(AspectRatio.SIXTEEN_NINE),
                supportedImageQualities = emptyList(),
                supportedVideoQualities = listOf(GenerationQuality.QUALITY),
                supportedVideoResolutions = listOf("1080p"),
                supportedVideoDurations = listOf(6, 12),
                supportsVideo = true,
            )
        getProviderCapabilitiesUseCase.capabilitiesByProviderId["google"] = caps

        val toolDef = factory.buildVideoToolDefinition("google")

        val schema = toolDef.schema
        val properties = schema.properties

        // Check duration enum
        val durationEnum = properties["duration"]!!.jsonObject["enum"]!!.jsonArray
        assertEquals(2, durationEnum.size)
        assertTrue(durationEnum.any { it.jsonPrimitive.content == "6" })
        assertTrue(durationEnum.any { it.jsonPrimitive.content == "12" })

        // Check resolution enum
        val resolutionEnum = properties["resolution"]!!.jsonObject["enum"]!!.jsonArray
        assertEquals(1, resolutionEnum.size)
        assertEquals("1080p", resolutionEnum[0].jsonPrimitive.content)

        // Byte-identical to the former application factory for the same caps.
        assertEquals("generate_video", toolDef.name)
        assertEquals(
            "Generate a video from a text description. " +
                "Use this when the user asks you to create or generate a video or animation.",
            toolDef.description,
        )
        assertEquals(GenerateVideoToolParams::class, toolDef.parametersClass)
        assertEquals(listOf("prompt"), schema.required)
        assertEquals(
            """{"prompt":{"type":"string","description":"A detailed description of the video to generate."},"aspect_ratio":{"type":"string","description":"Aspect ratio for the generated video.","enum":["16:9"]},"quality":{"type":"string","description":"Quality preset for generation.","enum":["quality"]},"duration":{"type":"integer","description":"Video duration in seconds.","enum":[6,12]},"resolution":{"type":"string","description":"Video resolution.","enum":["1080p"]}}""",
            properties.toString(),
        )
        assertEquals(
            """{"type":"object","properties":{"prompt":{"type":"string","description":"A detailed description of the video to generate."},"aspect_ratio":{"type":"string","description":"Aspect ratio for the generated video.","enum":["16:9"]},"quality":{"type":"string","description":"Quality preset for generation.","enum":["quality"]},"duration":{"type":"integer","description":"Video duration in seconds.","enum":[6,12]},"resolution":{"type":"string","description":"Video resolution.","enum":["1080p"]}},"required":["prompt"]}""",
            toolDef.schemaOverride.toString(),
        )
    }

    @Test
    fun `buildMusicToolDefinition copies GENERATE_MUSIC with the chat description`() {
        val toolDef = factory.buildMusicToolDefinition()

        assertEquals(
            ToolDefinition.GENERATE_MUSIC.copy(
                description =
                    "Generate music or audio from a text description. " +
                        "Use this when the user asks you to create, compose, or generate music, a beat, or a soundtrack.",
            ),
            toolDef,
        )
        assertEquals("generate_music", toolDef.name)
        assertNull(toolDef.schemaOverride)
    }

    /** Subclass fake returning canned capabilities per provider id. */
    private class FakeGetProviderCapabilitiesUseCase : GetProviderCapabilitiesUseCase() {
        val capabilitiesByProviderId = mutableMapOf<String?, ProviderCapabilities>()

        override fun invoke(providerId: String?): ProviderCapabilities = capabilitiesByProviderId[providerId] ?: super.invoke(providerId)
    }
}
