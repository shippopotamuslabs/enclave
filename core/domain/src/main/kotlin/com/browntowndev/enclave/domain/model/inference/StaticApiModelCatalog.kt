package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.model.config.ProvidedModelCatalog

/**
 * Static per-provider model lists served by the API catalog repository
 * (ENC-1168): the single catalog layer behind `ApiModelCatalogPort`.
 *
 * Native-provider rows for OpenAI, Google, and xAI are derived from the
 * [ProvidedModelCatalog] OpenRouter-shaped ids by stripping the vendor
 * prefix, instead of re-hardcoding them. Anthropic and DeepSeek keep
 * the model ids already named by [ApiProviderModelPolicy]. Google also
 * appends its TTS default from [TtsProviderPolicy]; capability
 * derivation marks that row non-chat so chat pickers never offer it.
 * Fal is discovery-only (ENC-950): no curated model ids live in code,
 * so `FAL` serves an empty list until a server catalog function
 * exists (the ENC-1168 named gap). The media configure UI handles the
 * empty catalog by falling back to manual model-ID entry with manual
 * task toggles, and generation forwards only the user-selected id.
 * `ZAI` likewise serves an empty list.
 *
 * Dynamic provider fields (live pricing, context windows, endpoint
 * routing) are a named gap until a server catalog function exists.
 */
object StaticApiModelCatalog {
    fun modelsFor(provider: ApiProvider): List<DiscoveredApiModel> =
        when (provider) {
            ApiProvider.OPENAI -> derivedFromProvided(prefix = "openai/")
            ApiProvider.GOOGLE ->
                derivedFromProvided(prefix = "google/") + listOfNotNull(
                    TtsProviderPolicy.defaultModelId(ApiProvider.GOOGLE)?.let { ttsModelId ->
                        DiscoveredApiModel(id = ttsModelId, name = ttsModelId)
                    },
                )
            ApiProvider.ANTHROPIC ->
                listOf(
                    DiscoveredApiModel(id = "claude-3-5-sonnet-20240620", name = "Claude 3.5 Sonnet"),
                    DiscoveredApiModel(id = "claude-3-haiku-20240307", name = "Claude 3 Haiku"),
                )
            ApiProvider.OPENROUTER ->
                ProvidedModelCatalog.models.map { catalogModel ->
                    DiscoveredApiModel(
                        id = catalogModel.modelId,
                        name = catalogModel.displayName,
                        isMultimodal = catalogModel.isMultimodal,
                    )
                }
            ApiProvider.XAI -> derivedFromProvided(prefix = "x-ai/")
            ApiProvider.DEEPSEEK ->
                listOf(
                    DiscoveredApiModel(id = "deepseek-chat", name = "DeepSeek Chat"),
                    DiscoveredApiModel(id = "deepseek-reasoner", name = "DeepSeek Reasoner"),
                )
            ApiProvider.FAL -> emptyList()
            ApiProvider.ZAI, ApiProvider.PROVIDED -> emptyList()
        }

    private fun derivedFromProvided(prefix: String): List<DiscoveredApiModel> =
        ProvidedModelCatalog.models
            .filter { it.modelId.startsWith(prefix) }
            .map { catalogModel ->
                DiscoveredApiModel(
                    id = catalogModel.modelId.removePrefix(prefix),
                    name = catalogModel.displayName.substringAfter(": ", catalogModel.displayName),
                    isMultimodal = catalogModel.isMultimodal,
                )
            }

}
