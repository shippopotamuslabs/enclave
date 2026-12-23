package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.media.ImageInputRequirement
import com.browntowndev.enclave.domain.model.media.ModelGenerationInputSchema
import com.browntowndev.enclave.domain.model.media.ModelGenerationOutputSchema
import com.browntowndev.enclave.domain.model.media.OutputMediaKind
import com.browntowndev.enclave.domain.model.media.OutputMediaUrlPath
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

class DiscoveredApiModelCapabilitySupportTest {
    @Test
    @Tag("characterization")
    fun `blacklisted OpenAI ids return null`() {
        val model = DiscoveredApiModel(id = "dall-e-2", name = "DALL-E 2")

        val result = model.applyCatalogCapabilities(provider = ApiProvider.OPENAI)

        assertNull(result)
    }

    @Test
    @Tag("characterization")
    fun `dall-e-3 is image capable with derived image tasks and not chat`() {
        val model = DiscoveredApiModel(id = "dall-e-3", name = "DALL-E 3")

        val result = model.applyCatalogCapabilities(provider = ApiProvider.OPENAI)

        assertTrue(result?.isImageGenerationCapable == true)
        assertFalse(result?.isChatCapable == true)
        assertEquals(setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE), result?.tasks)
    }

    @Test
    @Tag("characterization")
    fun `plain chat model stays chat capable without media tasks`() {
        val model = DiscoveredApiModel(id = "gpt-4o", name = "GPT-4o")

        val result = model.applyCatalogCapabilities(provider = ApiProvider.OPENAI)

        assertTrue(result?.isChatCapable == true)
        assertFalse(result?.isImageGenerationCapable == true)
        assertEquals(emptySet<MediaTask>(), result?.tasks)
    }

    @Test
    @Tag("characterization")
    fun `google veo is video capable with derived video tasks`() {
        val model = DiscoveredApiModel(id = "veo-3", name = "Veo 3")

        val result = model.applyCatalogCapabilities(provider = ApiProvider.GOOGLE)

        assertTrue(result?.isVideoGenerationCapable == true)
        assertEquals(setOf(MediaTask.TEXT_TO_VIDEO, MediaTask.IMAGE_TO_VIDEO), result?.tasks)
    }

    @Test
    @Tag("characterization")
    fun `fal models keep declared flags and tasks without name derivation`() {
        val model =
            DiscoveredApiModel(
                id = "fal-ai/flux-pro/kontext",
                name = "FLUX Pro Kontext",
                isImageGenerationCapable = true,
                tasks = setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE),
            )

        val result = model.applyCatalogCapabilities(provider = ApiProvider.FAL)

        assertTrue(result?.isImageGenerationCapable == true)
        assertEquals(setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE), result?.tasks)
    }

    @Test
    @Tag("characterization")
    fun `fal image capability derives from output schema kind alone`() {
        val model =
            DiscoveredApiModel(
                id = "vendor/custom-1",
                outputSchema =
                    ModelGenerationOutputSchema(
                        mediaUrlPaths =
                            listOf(
                                OutputMediaUrlPath(
                                    segments = listOf("images", OutputMediaUrlPath.ARRAY_ANY, "url"),
                                    kind = OutputMediaKind.IMAGE,
                                ),
                            ),
                    ),
            )

        val result = model.applyCatalogCapabilities(provider = ApiProvider.FAL)

        assertTrue(result?.isImageGenerationCapable == true)
        assertEquals(setOf(MediaTask.TEXT_TO_IMAGE), result?.tasks)
    }

    @Test
    @Tag("characterization")
    fun `fal video tasks derive from output kind and required image input`() {
        val model =
            DiscoveredApiModel(
                id = "vendor/custom-2",
                inputSchema = ModelGenerationInputSchema(imageInput = ImageInputRequirement.REQUIRED),
                outputSchema =
                    ModelGenerationOutputSchema(
                        mediaUrlPaths =
                            listOf(
                                OutputMediaUrlPath(
                                    segments = listOf("video", "url"),
                                    kind = OutputMediaKind.VIDEO,
                                ),
                            ),
                    ),
            )

        val result = model.applyCatalogCapabilities(provider = ApiProvider.FAL)

        assertTrue(result?.isVideoGenerationCapable == true)
        // PR-Agent A: REQUIRED input cannot run text-only generation, so
        // only the reference-image task is derived (no TEXT_TO_VIDEO).
        assertEquals(setOf(MediaTask.IMAGE_TO_VIDEO), result?.tasks)
    }

    @Test
    @Tag("characterization")
    fun `fal flag-only image model gains text-to-image task`() {
        val model =
            DiscoveredApiModel(
                id = "vendor/custom-5",
                isImageGenerationCapable = true,
            )

        val result = model.applyCatalogCapabilities(provider = ApiProvider.FAL)

        assertTrue(result?.isImageGenerationCapable == true)
        assertEquals(setOf(MediaTask.TEXT_TO_IMAGE), result?.tasks)
    }

    @Test
    @Tag("characterization")
    fun `fal flag-only image model with required input gains edit task only`() {
        val model =
            DiscoveredApiModel(
                id = "vendor/custom-6",
                isImageGenerationCapable = true,
                inputSchema = ModelGenerationInputSchema(imageInput = ImageInputRequirement.REQUIRED),
            )

        val result = model.applyCatalogCapabilities(provider = ApiProvider.FAL)

        assertTrue(result?.isImageGenerationCapable == true)
        assertEquals(setOf(MediaTask.EDIT_IMAGE), result?.tasks)
    }

    @Test
    @Tag("characterization")
    fun `fal any-kind output schema grants no capability`() {
        val model =
            DiscoveredApiModel(
                id = "vendor/custom-7",
                outputSchema =
                    ModelGenerationOutputSchema(
                        mediaUrlPaths =
                            listOf(
                                OutputMediaUrlPath(
                                    segments = listOf("url"),
                                    kind = OutputMediaKind.ANY,
                                ),
                            ),
                    ),
            )

        val result = model.applyCatalogCapabilities(provider = ApiProvider.FAL)

        assertFalse(result?.isImageGenerationCapable == true)
        assertFalse(result?.isVideoGenerationCapable == true)
        assertFalse(result?.isAudioGenerationCapable == true)
        assertEquals(emptySet<MediaTask>(), result?.tasks)
    }

    @Test
    @Tag("characterization")
    fun `fal audio capability derives from audio output kind`() {
        val model =
            DiscoveredApiModel(
                id = "vendor/custom-3",
                outputSchema =
                    ModelGenerationOutputSchema(
                        mediaUrlPaths =
                            listOf(
                                OutputMediaUrlPath(
                                    segments = listOf("audio", "url"),
                                    kind = OutputMediaKind.AUDIO,
                                ),
                            ),
                    ),
            )

        val result = model.applyCatalogCapabilities(provider = ApiProvider.FAL)

        assertTrue(result?.isAudioGenerationCapable == true)
    }

    @Test
    @Tag("characterization")
    fun `fal edit task derives from image input requirement on declared image model`() {
        val model =
            DiscoveredApiModel(
                id = "vendor/custom-4",
                isImageGenerationCapable = true,
                tasks = setOf(MediaTask.TEXT_TO_IMAGE),
                inputSchema = ModelGenerationInputSchema(imageInput = ImageInputRequirement.OPTIONAL),
            )

        val result = model.applyCatalogCapabilities(provider = ApiProvider.FAL)

        assertEquals(setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE), result?.tasks)
    }

    @Test
    @Tag("characterization")
    fun `fal model id substrings alone grant no media capability`() {
        val model = DiscoveredApiModel(id = "fal-ai/flux-pro/video-audio-music")

        val result = model.applyCatalogCapabilities(provider = ApiProvider.FAL)

        assertFalse(result?.isImageGenerationCapable == true)
        assertFalse(result?.isVideoGenerationCapable == true)
        assertFalse(result?.isAudioGenerationCapable == true)
        assertFalse(result?.isChatCapable == true)
        assertEquals(emptySet<MediaTask>(), result?.tasks)
    }

    @Test
    @Tag("characterization")
    fun `xai overrides drive image capability`() {
        val model = DiscoveredApiModel(id = "grok-imagine", name = "Grok Imagine")

        val result =
            model.applyCatalogCapabilities(
                provider = ApiProvider.XAI,
                isImageGenOverride = true,
            )

        assertTrue(result?.isImageGenerationCapable == true)
    }
}
