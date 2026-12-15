package com.browntowndev.enclave.domain.model.config

enum class UtilityType(
    val apiValue: String,
) {
    WHISPER("whisper"),

    ONNX("onnx"),

    ONNX_MODEL("onnx_model"),

    ONNX_VOCAB("onnx_vocab"),

    TITLE_GENERATOR_ENCODER("title_generator_encoder"),

    TITLE_GENERATOR_DECODER("title_generator_decoder"),

    TITLE_GENERATOR_TOKENIZER("title_generator_tokenizer"),

    FLUX2_VAE("flux2_vae"),

    QWEN3_TEXT_ENCODER("qwen3_text_encoder"),

    SD15_QNN_PACK("sd15_qnn_pack"),

    SDXL_QNN_PACK("sdxl_qnn_pack"),

    JUGGERNAUT_XL_QNN_PACK("juggernaut_xl_qnn_pack"),
    ;

    /**
     * Whether this utility type is an essential app-owned utility required for
     * core app functionality (voice-to-text, embeddings, chat title naming) as
     * opposed to an optional local capability pack member (image generation).
     */
    val isEssentialUtility: Boolean
        get() =
            when (this) {
                WHISPER,
                ONNX,
                ONNX_MODEL,
                ONNX_VOCAB,
                TITLE_GENERATOR_ENCODER,
                TITLE_GENERATOR_DECODER,
                TITLE_GENERATOR_TOKENIZER,
                -> true
                FLUX2_VAE,
                QWEN3_TEXT_ENCODER,
                SD15_QNN_PACK,
                SDXL_QNN_PACK,
                JUGGERNAUT_XL_QNN_PACK,
                -> false
            }

    /**
     * Whether this utility asset ships as a `.zip` QNN/MNN package whose on-disk
     * presence requires the two-step dual check (extracted runtime artifacts, then
     * source zip ready to extract locally).
     */
    val isQnnZipPack: Boolean
        get() =
            when (this) {
                SD15_QNN_PACK,
                SDXL_QNN_PACK,
                JUGGERNAUT_XL_QNN_PACK,
                -> true
                else -> false
            }

    /**
     * Returns the human-readable display name for download UI and notifications.
     */
    fun displayName(): String =
        when (this) {
            WHISPER -> "Speech Recognition"
            ONNX_MODEL -> "Embeddings"
            ONNX_VOCAB -> "Embedding Vocabulary"
            ONNX -> "Utility Model"
            TITLE_GENERATOR_ENCODER -> "Chat Title Model"
            TITLE_GENERATOR_DECODER -> "Chat Title Weights"
            TITLE_GENERATOR_TOKENIZER -> "Chat Title Tokenizer"
            FLUX2_VAE -> "Flux.2 VAE"
            QWEN3_TEXT_ENCODER -> "Qwen3 Text Encoder"
            SD15_QNN_PACK -> "SD 1.5 NPU weights"
            SDXL_QNN_PACK -> "SDXL NPU weights"
            JUGGERNAUT_XL_QNN_PACK -> "Juggernaut XL NPU weights"
        }

    companion object {
        fun fromApiValue(value: String?): UtilityType? =
            entries.firstOrNull { type ->
                type.apiValue.equals(value, ignoreCase = true) ||
                    type.name.equals(value, ignoreCase = true)
            }
    }
}
