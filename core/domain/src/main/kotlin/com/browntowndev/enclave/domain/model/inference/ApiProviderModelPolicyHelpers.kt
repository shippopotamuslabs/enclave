package com.browntowndev.enclave.domain.model.inference

internal val standardReasoningEfforts =
    listOf(
        ApiReasoningEffort.LOW,
        ApiReasoningEffort.MEDIUM,
        ApiReasoningEffort.HIGH,
        ApiReasoningEffort.XHIGH,
    )

internal val xaiMultiAgentEfforts =
    listOf(
        ApiReasoningEffort.LOW,
        ApiReasoningEffort.MEDIUM,
        ApiReasoningEffort.HIGH,
        ApiReasoningEffort.XHIGH,
    )

internal fun normalizeDeepSeekModelId(modelId: String): String = modelId.substringAfterLast('/')

internal fun anthropicParameterSupport(
    reasoningPolicy: ApiReasoningPolicy,
): ApiModelParameterSupport =
    ApiModelParameterSupport(
        reasoningPolicy = reasoningPolicy,
        supportsTemperature = false,
        supportsTopP = false,
        supportsTopK = false,
        supportsMinP = false,
        supportsFrequencyPenalty = false,
        supportsPresencePenalty = false,
        supportsReasoningEffort = true,
    )

// OpenAI Chat Completions path; limited sampling per https://docs.z.ai/guides/overview/concept-param.
internal fun zaiParameterSupport(
    reasoningPolicy: ApiReasoningPolicy,
): ApiModelParameterSupport =
    ApiModelParameterSupport(
        reasoningPolicy = reasoningPolicy,
        supportsTemperature = true,
        supportsTopP = true,
        supportsTopK = false,
        supportsMinP = false,
        supportsFrequencyPenalty = false,
        supportsPresencePenalty = false,
        supportsReasoningEffort = true,
    )

internal fun googleParameterSupport(
    reasoningPolicy: ApiReasoningPolicy,
): ApiModelParameterSupport =
    ApiModelParameterSupport(
        reasoningPolicy = reasoningPolicy,
        supportsTopK = true,
        supportsMinP = false,
        supportsFrequencyPenalty = false,
        supportsPresencePenalty = false,
        supportsReasoningEffort = false,
    )

internal fun openAiReasoningParameterSupport(
    reasoningPolicy: ApiReasoningPolicy,
): ApiModelParameterSupport =
    ApiModelParameterSupport(
        reasoningPolicy = reasoningPolicy,
        supportsTemperature = false,
        supportsTopP = false,
        supportsMinP = false,
        supportsFrequencyPenalty = false,
        supportsPresencePenalty = false,
        supportsReasoningEffort = true,
    )

/**
 * Prefixes for model IDs that support Anthropic `cache_control` (see Anthropic prompt caching docs).
 * Date-suffixed snapshot IDs (e.g. `claude-sonnet-4-20250514`) match via prefix.
 */
internal val ANTHROPIC_PROMPT_CACHE_MODEL_PREFIXES =
    listOf(
        "claude-sonnet-4-",
        "claude-opus-4-",
        "claude-haiku-4-",
        "claude-3-7-sonnet-",
        "claude-3-5-sonnet-",
        "claude-3-5-haiku-",
        "claude-3-opus-",
        "claude-3-sonnet-20240229",
        "claude-3-sonnet-20241022",
        "claude-3-haiku-20240307",
    )
