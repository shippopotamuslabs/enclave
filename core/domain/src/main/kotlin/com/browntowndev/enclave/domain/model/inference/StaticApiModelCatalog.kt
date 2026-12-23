package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.model.config.MediaTask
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
 * Fal rows are the featured media models with their maintained task
 * sets. `ZAI` has no in-repo model-id constant and serves an empty list.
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
            ApiProvider.FAL -> featuredFalModels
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

    private val featuredFalModels: List<DiscoveredApiModel> =
        listOf(
            DiscoveredApiModel(
                id = "fal-ai/flux-pro/kontext",
                name = "FLUX Pro Kontext",
                isChatCapable = false,
                isImageGenerationCapable = true,
                tasks = setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE),
            ),
            DiscoveredApiModel(
                id = "fal-ai/recraft/v3",
                name = "Recraft V3",
                isChatCapable = false,
                isImageGenerationCapable = true,
                tasks = setOf(MediaTask.TEXT_TO_IMAGE),
            ),
            DiscoveredApiModel(
                id = "fal-ai/kling-video/v2.1/master/image-to-video",
                name = "Kling Video 2.1",
                isChatCapable = false,
                isVideoGenerationCapable = true,
                tasks = setOf(MediaTask.IMAGE_TO_VIDEO),
            ),
            DiscoveredApiModel(
                id = "fal-ai/minimax/video-01",
                name = "MiniMax Video 01",
                isChatCapable = false,
                isVideoGenerationCapable = true,
                tasks = setOf(MediaTask.TEXT_TO_VIDEO),
            ),
            DiscoveredApiModel(
                id = "fal-ai/minimax/speech-02-hd",
                name = "MiniMax Speech 02 HD",
                isChatCapable = false,
                isAudioGenerationCapable = true,
            ),
            DiscoveredApiModel(
                id = "fal-ai/stable-audio",
                name = "Stable Audio",
                isChatCapable = false,
                isAudioGenerationCapable = true,
            ),
            DiscoveredApiModel(
                id = "fal-ai/ace-step",
                name = "ACE-Step",
                isChatCapable = false,
                isAudioGenerationCapable = true,
            ),
        )
}
