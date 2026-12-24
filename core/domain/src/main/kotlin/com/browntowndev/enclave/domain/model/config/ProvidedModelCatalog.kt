package com.browntowndev.enclave.domain.model.config

/**
 * One Android-side mirror row of the server Provided catalog.
 *
 * Sync: mirror of `INFERENCE_CATALOG` in `functions/src/inference/catalog.ts`,
 * which is the source of truth. Keep [modelId] and [displayName] in lockstep
 * with that file; `ProvidedModelCatalogTest` pins both so drift fails loudly.
 * Pricing, context, and reasoning fields mirror the server `pricing` and
 * `capabilities` values for the Enabled Models surface (ENC-644); they are
 * display data only and never meter inference.
 */
data class ProvidedCatalogModel(
    val modelId: String,
    val displayName: String,
    /** Mirrors the server `capabilities.vision` flag. */
    val isMultimodal: Boolean,
    /** Mirrors the server `contextLength` value. */
    val contextLength: Int = 0,
    /** Mirrors the server `pricing.promptUsdPerMillion` value. */
    val promptUsdPerMillion: Double = 0.0,
    /** Mirrors the server `pricing.completionUsdPerMillion` value. */
    val completionUsdPerMillion: Double = 0.0,
    /** Mirrors the server `capabilities.reasoning` flag. */
    val supportsReasoning: Boolean = false,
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
                contextLength = 1048576,
                promptUsdPerMillion = 0.5,
                completionUsdPerMillion = 3.0,
                supportsReasoning = true,
            ),
            ProvidedCatalogModel(
                modelId = "google/gemini-3.1-pro-preview",
                displayName = "Google: Gemini 3.1 Pro Preview",
                isMultimodal = true,
                contextLength = 1048576,
                promptUsdPerMillion = 2.0,
                completionUsdPerMillion = 12.0,
                supportsReasoning = true,
            ),
            ProvidedCatalogModel(
                modelId = "anthropic/claude-sonnet-4.5",
                displayName = "Anthropic: Claude Sonnet 4.5",
                isMultimodal = true,
                contextLength = 1000000,
                promptUsdPerMillion = 3.0,
                completionUsdPerMillion = 15.0,
                supportsReasoning = true,
            ),
            ProvidedCatalogModel(
                modelId = "openai/gpt-5",
                displayName = "OpenAI: GPT-5",
                isMultimodal = true,
                contextLength = 400000,
                promptUsdPerMillion = 1.25,
                completionUsdPerMillion = 10.0,
                supportsReasoning = true,
            ),
            ProvidedCatalogModel(
                modelId = "deepseek/deepseek-chat-v3.1",
                displayName = "DeepSeek: DeepSeek V3.1",
                isMultimodal = false,
                contextLength = 163840,
                promptUsdPerMillion = 0.25,
                completionUsdPerMillion = 0.95,
                supportsReasoning = true,
            ),
            ProvidedCatalogModel(
                modelId = "x-ai/grok-4.20",
                displayName = "SpaceXSI: Grok 4.20",
                isMultimodal = true,
                contextLength = 2000000,
                promptUsdPerMillion = 1.25,
                completionUsdPerMillion = 2.5,
                supportsReasoning = true,
            ),
        )

    val modelIds: Set<String> get() = models.map { it.modelId }.toSet()

    fun findByModelId(modelId: String?): ProvidedCatalogModel? = models.firstOrNull { it.modelId == modelId }
}
