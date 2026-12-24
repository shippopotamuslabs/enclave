package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Unit tests for ModelType enum.
 */
class ModelTypeTest {
    @Test
    fun `ModelType has exactly 16 values`() {
        assertEquals(16, ModelType.entries.size)
    }

    @Test
    fun `ModelType fromApiValue returns correct type`() {
        assertEquals(ModelType.VISION, ModelType.fromApiValue("vision"))
        assertEquals(ModelType.DRAFT_ONE, ModelType.fromApiValue("draft_one"))
        assertEquals(ModelType.DRAFT_TWO, ModelType.fromApiValue("draft_two"))
        assertEquals(ModelType.MAIN, ModelType.fromApiValue("main"))
        assertEquals(ModelType.DEFAULT, ModelType.fromApiValue("default"))
        assertEquals(ModelType.FAST, ModelType.fromApiValue("fast"))
        assertEquals(ModelType.THINKING, ModelType.fromApiValue("thinking"))
        assertEquals(ModelType.FINAL_SYNTHESIS, ModelType.fromApiValue("final_synthesis"))
        assertEquals(ModelType.TTS, ModelType.fromApiValue("tts"))
        assertEquals(ModelType.IMAGE_GENERATION, ModelType.fromApiValue("image_generation"))
        assertEquals(ModelType.IMAGE_EDIT, ModelType.fromApiValue("image_edit"))
        assertEquals(ModelType.VIDEO_GENERATION, ModelType.fromApiValue("video_generation"))
        assertEquals(ModelType.IMAGE_TO_VIDEO, ModelType.fromApiValue("image_to_video"))
        assertEquals(ModelType.MUSIC_GENERATION, ModelType.fromApiValue("music_generation"))
        assertEquals(ModelType.UNASSIGNED, ModelType.fromApiValue("unassigned"))
    }

    @Test
    fun `isTextModel returns true for all LLM slots`() {
        assert(ModelType.DEFAULT.isTextModel)
        assert(ModelType.FAST.isTextModel)
        assert(ModelType.THINKING.isTextModel)
        assert(ModelType.MAIN.isTextModel)
        assert(ModelType.VISION.isTextModel)
        assert(ModelType.DRAFT_ONE.isTextModel)
        assert(ModelType.DRAFT_TWO.isTextModel)
        assert(ModelType.FINAL_SYNTHESIS.isTextModel)
    }

    @Test
    @Tag("characterization")
    fun `displayName returns the pinned human-readable name for every entry`() {
        assertEquals("Vision", ModelType.VISION.displayName())
        assertEquals("Draft One", ModelType.DRAFT_ONE.displayName())
        assertEquals("Draft Two", ModelType.DRAFT_TWO.displayName())
        assertEquals("Synthesis", ModelType.MAIN.displayName())
        assertEquals("Default", ModelType.DEFAULT.displayName())
        assertEquals("Fast", ModelType.FAST.displayName())
        assertEquals("Thinking", ModelType.THINKING.displayName())
        assertEquals("Final Review", ModelType.FINAL_SYNTHESIS.displayName())
        assertEquals("Text-to-Speech", ModelType.TTS.displayName())
        assertEquals("Live Voice", ModelType.LIVE_VOICE.displayName())
        assertEquals("Image Generation", ModelType.IMAGE_GENERATION.displayName())
        assertEquals("Image Edit", ModelType.IMAGE_EDIT.displayName())
        assertEquals("Video Generation", ModelType.VIDEO_GENERATION.displayName())
        assertEquals("Image to Video", ModelType.IMAGE_TO_VIDEO.displayName())
        assertEquals("Music Generation", ModelType.MUSIC_GENERATION.displayName())
        assertEquals("Unassigned", ModelType.UNASSIGNED.displayName())
    }

    @Test
    @Tag("characterization")
    fun `description returns the pinned description for every entry`() {
        assertEquals("Model that can analyze images for non-multimodal models.", ModelType.VISION.description)
        assertEquals("Quick initial drafting of responses.", ModelType.DRAFT_ONE.description)
        assertEquals("Refining initial drafts for better quality.", ModelType.DRAFT_TWO.description)
        assertEquals("Produces the primary, high-quality chat response.", ModelType.MAIN.description)
        assertEquals("Primary model for everyday chat responses.", ModelType.DEFAULT.description)
        assertEquals("Immediate, non-thinking, responses for simple queries.", ModelType.FAST.description)
        assertEquals("Deep reasoning and logic for complex tasks.", ModelType.THINKING.description)
        assertEquals("Polishing and final synthesis of the response.", ModelType.FINAL_SYNTHESIS.description)
        assertEquals("Synthesize text responses into natural-sounding speech.", ModelType.TTS.description)
        assertEquals("Realtime speech-to-speech voice conversation.", ModelType.LIVE_VOICE.description)
        assertEquals("Generate images from text prompts.", ModelType.IMAGE_GENERATION.description)
        assertEquals("Edit or transform images using a reference image.", ModelType.IMAGE_EDIT.description)
        assertEquals("Generate videos from text prompts.", ModelType.VIDEO_GENERATION.description)
        assertEquals("Animate a reference image into video.", ModelType.IMAGE_TO_VIDEO.description)
        assertEquals("Generate music from text prompts.", ModelType.MUSIC_GENERATION.description)
        assertEquals("Models not yet assigned to a role.", ModelType.UNASSIGNED.description)
    }

    @Test
    fun `isTextModel returns false for utility or generation slots`() {
        assert(!ModelType.TTS.isTextModel)
        assert(!ModelType.IMAGE_GENERATION.isTextModel)
        assert(!ModelType.IMAGE_EDIT.isTextModel)
        assert(!ModelType.VIDEO_GENERATION.isTextModel)
        assert(!ModelType.IMAGE_TO_VIDEO.isTextModel)
        assert(!ModelType.MUSIC_GENERATION.isTextModel)
        assert(!ModelType.UNASSIGNED.isTextModel)
    }
}
