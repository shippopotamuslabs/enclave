package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaTask

@Suppress("TooManyFunctions")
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

    fun isDeepSeekReasonerModel(modelId: String): Boolean =
        normalizeDeepSeekModelId(modelId) == "deepseek-reasoner"

    fun isDeepSeekChatModel(modelId: String): Boolean =
        normalizeDeepSeekModelId(modelId) == "deepseek-chat"

    fun isDeepSeekV4FamilyModel(modelId: String): Boolean =
        normalizeDeepSeekModelId(modelId).startsWith("deepseek-v4")

    fun isDeepSeekDirectReasoningEngaged(
        modelId: String,
        reasoningBudget: Int,
    ): Boolean = isDeepSeekV4FamilyModel(modelId) && reasoningBudget > 0

    fun supportsDeepSeekClientTools(modelId: String): Boolean =
        !isDeepSeekReasonerModel(modelId)

    fun shouldStripReasoningContentOnAssistantReplay(modelId: String): Boolean =
        isDeepSeekReasonerModel(modelId)

    fun shouldReplayExactReasoningContentOnToolTurns(
        modelId: String,
        reasoningBudget: Int,
    ): Boolean = isDeepSeekDirectReasoningEngaged(modelId, reasoningBudget)

    fun deepSeekReasoningEffortForApi(effort: ApiReasoningEffort): String =
        when (effort) {
            ApiReasoningEffort.XHIGH -> "max"
            ApiReasoningEffort.LOW,
            ApiReasoningEffort.MEDIUM,
            ApiReasoningEffort.HIGH,
            -> "high"
            ApiReasoningEffort.NONE -> "high"
        }

    fun isXaiMultiAgentModel(modelId: String): Boolean = modelId.matchesXaiMultiAgent()

    fun isXaiGrok420ReasoningModel(modelId: String): Boolean = modelId.matchesXaiGrok420Reasoning()

    fun isXaiGrok4ReasoningFamily(modelId: String): Boolean = modelId.matchesXaiGrok4ReasoningFamily()

    fun isXaiGrok4NonReasoningFamily(modelId: String): Boolean = modelId.matchesXaiGrok4NonReasoningFamily()

    fun isXaiGrok3MiniModel(modelId: String): Boolean = modelId.matchesXaiGrok3Mini()

    fun isXaiGrok3Model(modelId: String): Boolean = modelId.matchesXaiGrok3()

    fun isXaiReasoningModel(modelId: String): Boolean = modelId.matchesXaiReasoningModel()

    fun isXaiGrok420Family(modelId: String): Boolean = modelId.matchesXaiGrok420Family()

    fun isXaiChatReasoningContentModel(modelId: String): Boolean = modelId.matchesXaiChatReasoningContentModel()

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
                deepSeekParameterSupport(
                    reasoningPolicy = reasoningPolicy,
                    modelId = modelId,
                    reasoningBudget = reasoningBudget,
                )
            ApiProvider.ANTHROPIC -> anthropicParameterSupport(reasoningPolicy = reasoningPolicy)
            ApiProvider.ZAI -> zaiParameterSupport(reasoningPolicy = reasoningPolicy)
            ApiProvider.GOOGLE -> googleParameterSupport(reasoningPolicy = reasoningPolicy)
            ApiProvider.OPENAI if isOpenAiReasoningModel(modelId) ->
                openAiReasoningParameterSupport(reasoningPolicy = reasoningPolicy)
            ApiProvider.XAI -> xaiParameterSupport(reasoningPolicy = reasoningPolicy, modelId = modelId)
            else -> ApiModelParameterSupport(reasoningPolicy = reasoningPolicy)
        }
    }

    private fun deepSeekParameterSupport(
        reasoningPolicy: ApiReasoningPolicy,
        modelId: String,
        reasoningBudget: Int,
    ): ApiModelParameterSupport {
        val hideSampling =
            isDeepSeekReasonerModel(modelId) ||
                isDeepSeekDirectReasoningEngaged(modelId, reasoningBudget)
        return ApiModelParameterSupport(
            reasoningPolicy = reasoningPolicy,
            supportsTemperature = !hideSampling,
            supportsTopP = !hideSampling,
            supportsReasoningEffort = false,
            supportsMaxTokens = true,
        )
    }

    private fun xaiParameterSupport(
        reasoningPolicy: ApiReasoningPolicy,
        modelId: String,
    ): ApiModelParameterSupport {
        // xAI only accepts user-controlled reasoning effort on the grok-3-mini, grok-4.3, and multi-agent families.
        val reasoningEffortSupported =
            when {
                isXaiGrok3MiniModel(modelId) -> true
                isXaiMultiAgentModel(modelId) -> true
                modelId.startsWith("grok-4.3") -> true
                else -> false
            }

        return ApiModelParameterSupport(
            reasoningPolicy = reasoningPolicy,
            supportsMaxTokens = !isXaiMultiAgentModel(modelId) && !isXaiGrok420Family(modelId) && !modelId.startsWith("grok-4.3"),
            supportsTopK = false,
            supportsMinP = false,
            supportsFrequencyPenalty = !isXaiReasoningModel(modelId),
            supportsPresencePenalty = !isXaiReasoningModel(modelId),
            supportsReasoningEffort = reasoningEffortSupported,
        )
    }

    fun reasoningPolicy(
        provider: ApiProvider,
        modelId: String,
    ): ApiReasoningPolicy =
        if (provider == ApiProvider.XAI && isXaiMultiAgentModel(modelId)) {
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

    fun isGoogleTtsModelCandidate(modelId: String): Boolean =
        modelId.endsWith("-tts") || modelId.endsWith("-tts-preview")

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
    ): List<DiscoveredApiModel> =
        models.filter { model -> isTtsModelCandidate(provider, model.id, model.isAudioGenerationCapable) }

    fun isFalTtsModelCandidate(modelId: String): Boolean {
        val lower = modelId.lowercase()
        return (lower.contains("tts") || lower.contains("speech")) &&
            !lower.contains("stable-audio") &&
            !lower.contains("ace-step") &&
            !lower.contains("elevenlabs")
    }

    /**
     * Media-discovery candidacy shared by Settings and onboarding: capability
     * flags per provider (FAL music uses the id-based music candidacy instead
     * of the audio flag), optionally narrowed to models offering one of
     * [requiredTasks] when the draft's tasks are known.
     */
    fun filterMediaModels(
        models: List<DiscoveredApiModel>,
        capability: MediaCapability,
        provider: ApiProvider,
        requiredTasks: Set<MediaTask> = emptySet(),
    ): List<DiscoveredApiModel> =
        models.filter { model ->
            val matchesCapability =
                when (capability) {
                    MediaCapability.IMAGE -> model.isImageGenerationCapable
                    MediaCapability.VIDEO -> model.isVideoGenerationCapable
                    MediaCapability.MUSIC -> {
                        if (provider == ApiProvider.FAL) {
                            isFalMusicModelCandidate(model.id)
                        } else {
                            model.isAudioGenerationCapable
                        }
                    }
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

    fun isFalMusicModelCandidate(modelId: String): Boolean {
        val lower = modelId.lowercase()
        val isTtsOrSpeech = lower.contains("tts") || lower.contains("speech") || lower.contains("elevenlabs")
        val hasMusicHints =
            lower.contains("stable-audio") ||
                lower.contains("ace-step") ||
                lower.contains("music") ||
                lower.contains("audio")
        return hasMusicHints && !isTtsOrSpeech
    }
}
