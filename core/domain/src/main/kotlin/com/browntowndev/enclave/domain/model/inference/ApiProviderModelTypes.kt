package com.browntowndev.enclave.domain.model.inference

data class ApiReasoningPolicy(
    val controlStyle: ApiReasoningControlStyle,
    val supportedEfforts: List<ApiReasoningEffort>,
    val defaultEffort: ApiReasoningEffort,
)

data class ApiModelParameterSupport(
    val reasoningPolicy: ApiReasoningPolicy,
    val supportsMaxTokens: Boolean = true,
    val supportsTemperature: Boolean = true,
    val supportsTopP: Boolean = true,
    val supportsTopK: Boolean = true,
    val supportsMinP: Boolean = true,
    val supportsFrequencyPenalty: Boolean = true,
    val supportsPresencePenalty: Boolean = true,
    val supportsReasoningEffort: Boolean = true,
) {
    companion object {
        val DEFAULT =
            ApiModelParameterSupport(
                reasoningPolicy =
                    ApiReasoningPolicy(
                        controlStyle = ApiReasoningControlStyle.STANDARD,
                        supportedEfforts =
                            listOf(
                                ApiReasoningEffort.LOW,
                                ApiReasoningEffort.MEDIUM,
                                ApiReasoningEffort.HIGH,
                                ApiReasoningEffort.XHIGH,
                            ),
                        defaultEffort = ApiReasoningEffort.LOW,
                    ),
            )
    }
}

enum class ApiReasoningControlStyle {
    STANDARD,
    XAI_MULTI_AGENT,
}
