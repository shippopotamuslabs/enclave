package com.browntowndev.enclave.domain.model.inference

/** xAI (Grok) model-id classification and parameter support, extracted from [ApiProviderModelPolicy] (ENC-1431). */
object XaiModelPolicy {
    fun isXaiMultiAgentModel(modelId: String): Boolean = modelId.matchesXaiMultiAgent()

    fun isXaiGrok420ReasoningModel(modelId: String): Boolean = modelId.matchesXaiGrok420Reasoning()

    fun isXaiGrok4ReasoningFamily(modelId: String): Boolean = modelId.matchesXaiGrok4ReasoningFamily()

    fun isXaiGrok4NonReasoningFamily(modelId: String): Boolean = modelId.matchesXaiGrok4NonReasoningFamily()

    fun isXaiGrok3MiniModel(modelId: String): Boolean = modelId.matchesXaiGrok3Mini()

    fun isXaiGrok3Model(modelId: String): Boolean = modelId.matchesXaiGrok3()

    fun isXaiReasoningModel(modelId: String): Boolean = modelId.matchesXaiReasoningModel()

    fun isXaiGrok420Family(modelId: String): Boolean = modelId.matchesXaiGrok420Family()

    fun isXaiChatReasoningContentModel(modelId: String): Boolean = modelId.matchesXaiChatReasoningContentModel()

    fun parameterSupport(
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
}
