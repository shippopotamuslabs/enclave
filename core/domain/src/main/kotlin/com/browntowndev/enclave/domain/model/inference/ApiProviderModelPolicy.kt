package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaTask

// DeepSeek classification lives in DeepSeekModelPolicy and xAI classification in XaiModelPolicy (ENC-1431).
object ApiProviderModelPolicy {
    fun supportsModelDiscovery(provider: ApiProvider): Boolean =
        provider == ApiProvider.OPENAI ||
            provider == ApiProvider.ANTHROPIC ||
            provider == ApiProvider.GOOGLE ||
            provider == ApiProvider.OPENROUTER ||
            provider == ApiProvider.XAI ||
            provider == ApiProvider.FAL ||
            provider == ApiProvider.ZAI ||
            provider == ApiProvider.DEEPSEEK

    fun isOpenAiReasoningModel(modelId: String): Boolean {
        val normalized = modelId.substringAfterLast('/')
        return normalized.startsWith("o1") ||
            normalized.startsWith("o3") ||
            normalized.endsWith("-nano")
    }

    /**
     * Anthropic ephemeral prompt-cache breakpoints are only valid on documented Claude 3.5+ / 3.7 / 4 families.
     * Strips an optional `anthropic/` OpenRouter-style prefix before matching.
     */
    fun supportsAnthropicPromptCaching(modelId: String): Boolean {
        val normalized = modelId.substringAfter('/').lowercase()
        return ANTHROPIC_PROMPT_CACHE_MODEL_PREFIXES.any { normalized.startsWith(it) }
    }

    fun parameterSupport(
        provider: ApiProvider,
        modelId: String,
        reasoningBudget: Int = 0,
    ): ApiModelParameterSupport {
        val reasoningPolicy = reasoningPolicy(provider = provider, modelId = modelId)
        return when (provider) {
            ApiProvider.DEEPSEEK ->
                DeepSeekModelPolicy.parameterSupport(
                    reasoningPolicy = reasoningPolicy,
                    modelId = modelId,
                    reasoningBudget = reasoningBudget,
                )
            ApiProvider.ANTHROPIC -> anthropicParameterSupport(reasoningPolicy = reasoningPolicy)
            ApiProvider.ZAI -> zaiParameterSupport(reasoningPolicy = reasoningPolicy)
            ApiProvider.GOOGLE -> googleParameterSupport(reasoningPolicy = reasoningPolicy)
            ApiProvider.OPENAI if isOpenAiReasoningModel(modelId) ->
                openAiReasoningParameterSupport(reasoningPolicy = reasoningPolicy)
            ApiProvider.XAI -> XaiModelPolicy.parameterSupport(reasoningPolicy = reasoningPolicy, modelId = modelId)
            else -> ApiModelParameterSupport(reasoningPolicy = reasoningPolicy)
        }
    }

    fun reasoningPolicy(
        provider: ApiProvider,
        modelId: String,
    ): ApiReasoningPolicy =
        if (provider == ApiProvider.XAI && XaiModelPolicy.isXaiMultiAgentModel(modelId)) {
            ApiReasoningPolicy(
                controlStyle = ApiReasoningControlStyle.XAI_MULTI_AGENT,
                supportedEfforts = xaiMultiAgentEfforts,
                defaultEffort = ApiReasoningEffort.LOW,
            )
        } else if (provider == ApiProvider.XAI && modelId.startsWith("grok-4.3")) {
            ApiReasoningPolicy(
                controlStyle = ApiReasoningControlStyle.STANDARD,
                supportedEfforts =
                    listOf(
                        ApiReasoningEffort.NONE,
                        ApiReasoningEffort.LOW,
                        ApiReasoningEffort.MEDIUM,
                        ApiReasoningEffort.HIGH,
                    ),
                defaultEffort = ApiReasoningEffort.LOW,
            )
        } else {
            ApiReasoningPolicy(
                controlStyle = ApiReasoningControlStyle.STANDARD,
                supportedEfforts = standardReasoningEfforts,
                defaultEffort = ApiReasoningEffort.LOW,
            )
        }

    fun isGoogleTtsModelCandidate(modelId: String): Boolean = modelId.endsWith("-tts") || modelId.endsWith("-tts-preview")

    /**
     * Provider-level TTS candidacy for a single model id: Google matches the
     * `-tts`/`-tts-preview` suffixes, fal.ai matches its speech endpoints,
     * and every other provider accepts a Google-shaped id or an
     * audio-generation-capable model.
     */
    fun isTtsModelCandidate(
        provider: ApiProvider,
        modelId: String,
        isAudioGenerationCapable: Boolean = false,
    ): Boolean =
        when (provider) {
            ApiProvider.GOOGLE -> isGoogleTtsModelCandidate(modelId)
            // ENC-1168: fal TTS assignments are unsupported everywhere;
            // no fal model is a TTS candidate (music/audio models remain
            // reachable through media discovery, not TTS filtering).
            ApiProvider.FAL -> false
            else -> isGoogleTtsModelCandidate(modelId) || isAudioGenerationCapable
        }

    fun filterTtsModels(
        models: List<DiscoveredApiModel>,
        provider: ApiProvider,
    ): List<DiscoveredApiModel> = models.filter { model -> isTtsModelCandidate(provider, model.id, model.isAudioGenerationCapable) }

    /**
     * Media-discovery candidacy shared by Settings and onboarding: the
     * model's discovered capability flag for [capability] (every provider,
     * including fal — ENC-950 removed the id-substring candidacy), optionally
     * narrowed to models offering one of [requiredTasks] when the draft's
     * tasks are known.
     */
    fun filterMediaModels(
        models: List<DiscoveredApiModel>,
        capability: MediaCapability,
        requiredTasks: Set<MediaTask> = emptySet(),
    ): List<DiscoveredApiModel> =
        models.filter { model ->
            val matchesCapability =
                when (capability) {
                    MediaCapability.IMAGE -> model.isImageGenerationCapable
                    MediaCapability.VIDEO -> model.isVideoGenerationCapable
                    MediaCapability.MUSIC -> model.isAudioGenerationCapable
                }
            matchesCapability &&
                (requiredTasks.isEmpty() || model.tasks.any { it in requiredTasks })
        }

    /** Replaces the catalog entry matching [detail], or appends it when absent. */
    fun mergeDiscoveredModel(
        models: List<DiscoveredApiModel>,
        detail: DiscoveredApiModel,
    ): List<DiscoveredApiModel> =
        if (models.any { it.id == detail.id }) {
            models.map { if (it.id == detail.id) detail else it }
        } else {
            models + detail
        }
}
