package com.browntowndev.enclave.domain.model.inference

/** DeepSeek model-id classification and parameter support, extracted from [ApiProviderModelPolicy] (ENC-1431). */
object DeepSeekModelPolicy {
    fun isDeepSeekReasonerModel(modelId: String): Boolean = normalizeDeepSeekModelId(modelId) == "deepseek-reasoner"

    fun isDeepSeekChatModel(modelId: String): Boolean = normalizeDeepSeekModelId(modelId) == "deepseek-chat"

    fun isDeepSeekV4FamilyModel(modelId: String): Boolean = normalizeDeepSeekModelId(modelId).startsWith("deepseek-v4")

    fun isDeepSeekDirectReasoningEngaged(
        modelId: String,
        reasoningBudget: Int,
    ): Boolean = isDeepSeekV4FamilyModel(modelId) && reasoningBudget > 0

    fun supportsDeepSeekClientTools(modelId: String): Boolean = !isDeepSeekReasonerModel(modelId)

    fun shouldStripReasoningContentOnAssistantReplay(modelId: String): Boolean = isDeepSeekReasonerModel(modelId)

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

    fun parameterSupport(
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
}
