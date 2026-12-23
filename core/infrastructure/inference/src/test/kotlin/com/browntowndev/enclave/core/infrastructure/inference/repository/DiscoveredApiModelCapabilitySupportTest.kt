package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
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
    fun `fal models keep their declared tasks`() {
        val model =
            DiscoveredApiModel(
                id = "fal-ai/flux-pro/kontext",
                name = "FLUX Pro Kontext",
                tasks = setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE),
            )

        val result =
            model.applyCatalogCapabilities(
                provider = ApiProvider.FAL,
                supportedGenerationMethods = listOf("image"),
            )

        assertTrue(result?.isImageGenerationCapable == true)
        assertEquals(setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE), result?.tasks)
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
