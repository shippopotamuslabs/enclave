package com.browntowndev.enclave.domain.model.inference

/**
 * Enum representing the logical model slots in the inference pipeline.
 */
enum class ModelType(
    val apiValue: String,
) {
    /**
     * Vision model for image understanding (e.g., Qwen2.5-VL).
     */
    VISION("vision"),

    /**
     * First draft model for fast initial generation (e.g., small distilled model).
     */
    DRAFT_ONE("draft_one"),

    /**
     * Second draft model for fast initial generation.
     */
    DRAFT_TWO("draft_two"),

    /**
     * Main model for final high-quality output (e.g., Qwen3.5).
     */
    MAIN("main"),

    /**
     * Fast model for immediate, non-thinking, responses
     */
    FAST("fast"),

    /**
     * Thinking model for reasoning tasks with extended context.
     */
    THINKING("thinking"),

    /**
     * Final synthesis model for producing polished final output.
     */
    FINAL_SYNTHESIS("final_synthesis"),

    /**
     * Text-to-speech model for audio synthesis.
     */
    TTS("tts"),

    /**
     * Realtime speech-to-speech voice conversation.
     */
    LIVE_VOICE("live_voice"),

    /**
     * Image generation model.
     */
    IMAGE_GENERATION("image_generation"),

    /**
     * Image editing model.
     */
    IMAGE_EDIT("image_edit"),

    /**
     * Video generation model.
     */
    VIDEO_GENERATION("video_generation"),

    /**
     * Image-to-video model.
     */
    IMAGE_TO_VIDEO("image_to_video"),

    /**
     * Music generation model.
     */
    MUSIC_GENERATION("music_generation"),

    /**
     * Used for models that are being re-downloaded but are not yet assigned to a role.
     */
    UNASSIGNED("unassigned"),
    ;

    /**
     * Returns the human-readable display name for this model role.
     */
    fun displayName(): String =
        when (this) {
            VISION -> "Vision"
            DRAFT_ONE -> "Draft One"
            DRAFT_TWO -> "Draft Two"
            MAIN -> "Synthesis"
            FAST -> "Fast"
            THINKING -> "Thinking"
            FINAL_SYNTHESIS -> "Final Review"
            TTS -> "Text-to-Speech"
            LIVE_VOICE -> "Live Voice"
            IMAGE_GENERATION -> "Image Generation"
            IMAGE_EDIT -> "Image Edit"
            VIDEO_GENERATION -> "Video Generation"
            IMAGE_TO_VIDEO -> "Image to Video"
            MUSIC_GENERATION -> "Music Generation"
            UNASSIGNED -> "Unassigned"
        }

    /**
     * Returns a human-readable description for this model role.
     */
    val description: String
        get() =
            when (this) {
                VISION -> "Model that can analyze images for non-multimodal models."
                DRAFT_ONE -> "Quick initial drafting of responses."
                DRAFT_TWO -> "Refining initial drafts for better quality."
                MAIN -> "Produces the primary, high-quality chat response."
                FAST -> "Immediate, non-thinking, responses for simple queries."
                THINKING -> "Deep reasoning and logic for complex tasks."
                FINAL_SYNTHESIS -> "Polishing and final synthesis of the response."
                TTS -> "Synthesize text responses into natural-sounding speech."
                LIVE_VOICE -> "Realtime speech-to-speech voice conversation."
                IMAGE_GENERATION -> "Generate images from text prompts."
                IMAGE_EDIT -> "Edit or transform images using a reference image."
                VIDEO_GENERATION -> "Generate videos from text prompts."
                IMAGE_TO_VIDEO -> "Animate a reference image into video."
                MUSIC_GENERATION -> "Generate music from text prompts."
                UNASSIGNED -> "Models not yet assigned to a role."
            }

    /**
     * Chat slots a Provided catalog model may fill (ENC-1154, F4): the single
     * domain definition shared by `SetDefaultModelUseCase` validation and the
     * settings picker. Vision, TTS, Live Voice, and media slots stay out.
     */
    val isProvidedEligible: Boolean
        get() = this in PROVIDED_ELIGIBLE_SLOTS

    val isTextModel: Boolean
        get() =
            when (this) {
                FAST, THINKING, MAIN, DRAFT_ONE, DRAFT_TWO, FINAL_SYNTHESIS, VISION -> true
                else -> false
            }

    companion object {
        /** The Provided-eligible chat slots (ENC-1154); see [isProvidedEligible]. */
        val PROVIDED_ELIGIBLE_SLOTS: Set<ModelType> =
            setOf(FAST, THINKING, MAIN, DRAFT_ONE, DRAFT_TWO, FINAL_SYNTHESIS)

        /**
         * Maps a string value to a ModelType enum.
         * Defaults to MAIN if the value doesn't match any type.
         */
        fun fromApiValue(value: String): ModelType = entries.firstOrNull { it.apiValue == value } ?: MAIN
    }
}
