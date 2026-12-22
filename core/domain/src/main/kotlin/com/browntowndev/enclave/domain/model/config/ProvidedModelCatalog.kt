package com.browntowndev.enclave.domain.model.config

/**
 * One Android-side mirror row of the server Provided catalog.
 *
 * Sync: mirror of `INFERENCE_CATALOG` in `functions/src/inference/catalog.ts`,
 * which is the source of truth. Keep [modelId] and [displayName] in lockstep
 * with that file; `ProvidedModelCatalogTest` pins both so drift fails loudly.
 * Server-only pricing/context fields are not mirrored until a surface needs
 * them.
 */
data class ProvidedCatalogModel(
    val modelId: String,
    val displayName: String,
    /** Mirrors the server `capabilities.vision` flag. */
    val isMultimodal: Boolean,
)

/**
 * Android-side Provided catalog (ENC-1154).
 *
 * Lives in `:core:domain` next to [DefaultModelTarget.Provided] because the
 * catalog id is a domain assignment value: the application-layer
 * `SetDefaultModelUseCase` validates against it and presentation mappers
 * resolve display names from it, with no Android/UI dependencies.
 */
object ProvidedModelCatalog {
    val models: List<ProvidedCatalogModel> =
        listOf(
            ProvidedCatalogModel(
                modelId = "google/gemini-3-flash-preview",
                displayName = "Google: Gemini 3 Flash Preview",
                isMultimodal = true,
            ),
            ProvidedCatalogModel(
                modelId = "google/gemini-3.1-pro-preview",
                displayName = "Google: Gemini 3.1 Pro Preview",
                isMultimodal = true,
            ),
            ProvidedCatalogModel(
                modelId = "anthropic/claude-sonnet-4.5",
                displayName = "Anthropic: Claude Sonnet 4.5",
                isMultimodal = true,
            ),
            ProvidedCatalogModel(
                modelId = "openai/gpt-5",
                displayName = "OpenAI: GPT-5",
                isMultimodal = true,
            ),
            ProvidedCatalogModel(
                modelId = "deepseek/deepseek-chat-v3.1",
                displayName = "DeepSeek: DeepSeek V3.1",
                isMultimodal = false,
            ),
            ProvidedCatalogModel(
                modelId = "x-ai/grok-4.20",
                displayName = "SpaceXSI: Grok 4.20",
                isMultimodal = true,
            ),
        )

    fun findByModelId(modelId: String?): ProvidedCatalogModel? = models.firstOrNull { it.modelId == modelId }
}
