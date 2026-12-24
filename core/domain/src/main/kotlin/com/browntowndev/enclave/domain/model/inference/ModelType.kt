package com.browntowndev.enclave.domain.model.inference

/**
 * Enum representing the logical model slots in the inference pipeline.
 */
enum class ModelType(
    val apiValue: String,
    private val displayNameText: String,
    private val descriptionText: String,
) {
    /**
     * Vision model for image understanding (e.g., Qwen2.5-VL).
     */
    VISION("vision", "Vision", "Model that can analyze images for non-multimodal models."),

    /**
     * First draft model for fast initial generation (e.g., small distilled model).
     */
    DRAFT_ONE("draft_one", "Draft One", "Quick initial drafting of responses."),

    /**
     * Second draft model for fast initial generation.
     */
    DRAFT_TWO("draft_two", "Draft Two", "Refining initial drafts for better quality."),

    /**
     * Main model for final high-quality output (e.g., Qwen3.5).
     */
    MAIN("main", "Synthesis", "Produces the primary, high-quality chat response."),

    /**
     * Default chat model slot (ENC-659): the single everyday slot that
     * replaces [FAST] as the fast assignment. The FAST assignment becomes
     * DEFAULT unconditionally; THINKING is captured into the enabled-models
     * set at migration time, not consulted.
     */
    DEFAULT("default", "Default", "Primary model for everyday chat responses."),

    /**
     * Fast model for immediate, non-thinking, responses
     *
     * @deprecated Legacy slot kept resolvable for one release (ENC-659) so
     * stored rows and sync documents written before the DEFAULT migration
     * still decode. Removal is scheduled after one release; new code must
     * use [DEFAULT].
     */
    @Deprecated("Legacy slot; use DEFAULT.", level = DeprecationLevel.WARNING)
    FAST("fast", "Fast", "Immediate, non-thinking, responses for simple queries."),

    /**
     * Thinking model for reasoning tasks with extended context.
     *
     * @deprecated Legacy slot kept resolvable for one release (ENC-659) so
     * stored rows and sync documents written before the DEFAULT migration
     * still decode. Its assignment is captured into the enabled-models set
     * and the row deleted at migration; removal is scheduled after one
     * release.
     */
    @Deprecated("Legacy slot; use DEFAULT.", level = DeprecationLevel.WARNING)
    THINKING("thinking", "Thinking", "Deep reasoning and logic for complex tasks."),

    /**
     * Final synthesis model for producing polished final output.
     */
    FINAL_SYNTHESIS("final_synthesis", "Final Review", "Polishing and final synthesis of the response."),

    /**
     * Text-to-speech model for audio synthesis.
     */
    TTS("tts", "Text-to-Speech", "Synthesize text responses into natural-sounding speech."),

    /**
     * Realtime speech-to-speech voice conversation.
     */
    LIVE_VOICE("live_voice", "Live Voice", "Realtime speech-to-speech voice conversation."),

    /**
     * Image generation model.
     */
    IMAGE_GENERATION("image_generation", "Image Generation", "Generate images from text prompts."),

    /**
     * Image editing model.
     */
    IMAGE_EDIT("image_edit", "Image Edit", "Edit or transform images using a reference image."),

    /**
     * Video generation model.
     */
    VIDEO_GENERATION("video_generation", "Video Generation", "Generate videos from text prompts."),

    /**
     * Image-to-video model.
     */
    IMAGE_TO_VIDEO("image_to_video", "Image to Video", "Animate a reference image into video."),

    /**
     * Music generation model.
     */
    MUSIC_GENERATION("music_generation", "Music Generation", "Generate music from text prompts."),

    /**
     * Used for models that are being re-downloaded but are not yet assigned to a role.
     */
    UNASSIGNED("unassigned", "Unassigned", "Models not yet assigned to a role."),
    ;

    /**
     * Returns the human-readable display name for this model role.
     */
    fun displayName(): String = displayNameText

    /**
     * Returns a human-readable description for this model role.
     */
    val description: String
        get() = descriptionText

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
                FAST, THINKING, DEFAULT, MAIN, DRAFT_ONE, DRAFT_TWO, FINAL_SYNTHESIS, VISION -> true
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
