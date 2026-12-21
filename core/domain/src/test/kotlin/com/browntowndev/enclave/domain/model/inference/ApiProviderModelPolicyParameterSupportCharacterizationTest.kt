package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * ENC-934 characterization pins for [ApiProviderModelPolicy.parameterSupport],
 * taken before extracting its per-provider branches into private helpers.
 *
 * Expected flags are hand-derived from the branch table in the production
 * source (each branch lists only the flags it overrides; every unlisted flag
 * keeps the [ApiModelParameterSupport] default of `true`), not copied from a
 * run of the implementation. Wrong-looking pins are called out inline; they
 * pin current behavior and are not fixed here.
 *
 * Flag order below: maxTokens, temperature, topP, topK, minP,
 * frequencyPenalty, presencePenalty, reasoningEffort.
 */
@Tag("characterization")
class ApiProviderModelPolicyParameterSupportCharacterizationTest {
    private fun flags(support: ApiModelParameterSupport): List<Boolean> =
        listOf(
            support.supportsMaxTokens,
            support.supportsTemperature,
            support.supportsTopP,
            support.supportsTopK,
            support.supportsMinP,
            support.supportsFrequencyPenalty,
            support.supportsPresencePenalty,
            support.supportsReasoningEffort,
        )

    private fun assertFlags(
        provider: ApiProvider,
        modelId: String,
        reasoningBudget: Int = 0,
        expected: List<Boolean>,
    ) {
        assertEquals(
            expected,
            flags(
                ApiProviderModelPolicy.parameterSupport(
                    provider = provider,
                    modelId = modelId,
                    reasoningBudget = reasoningBudget,
                ),
            ),
            "$provider/$modelId budget=$reasoningBudget",
        )
    }

    @Test
    @DisplayName("characterization: DeepSeek reasoner hides sampling and reasoning effort, keeps penalties")
    fun deepSeekReasonerFlags() {
        assertFlags(
            ApiProvider.DEEPSEEK, "deepseek-reasoner",
            expected = listOf(true, false, false, true, true, true, true, false),
        )
    }

    @Test
    @DisplayName("characterization: prefixed DeepSeek reasoner id still matches after normalization")
    fun deepSeekPrefixedReasonerFlags() {
        assertFlags(
            ApiProvider.DEEPSEEK, "deepseek/deepseek-reasoner",
            expected = listOf(true, false, false, true, true, true, true, false),
        )
    }

    @Test
    @DisplayName("characterization: DeepSeek chat ignores reasoning budget (direct reasoning is V4-only)")
    fun deepSeekChatIgnoresBudget() {
        assertFlags(
            ApiProvider.DEEPSEEK, "deepseek-chat", reasoningBudget = 2048,
            expected = listOf(true, true, true, true, true, true, true, false),
        )
    }

    @Test
    @DisplayName("characterization: DeepSeek V4 with zero budget keeps sampling")
    fun deepSeekV4ZeroBudgetFlags() {
        assertFlags(
            ApiProvider.DEEPSEEK, "deepseek-v4-pro", reasoningBudget = 0,
            expected = listOf(true, true, true, true, true, true, true, false),
        )
    }

    @Test
    @DisplayName("characterization: DeepSeek V4 with positive budget hides sampling")
    fun deepSeekV4PositiveBudgetFlags() {
        assertFlags(
            ApiProvider.DEEPSEEK, "deepseek-v4-pro", reasoningBudget = 1,
            expected = listOf(true, false, false, true, true, true, true, false),
        )
    }

    @Test
    @DisplayName("characterization: DeepSeek V4 with negative budget keeps sampling (budget > 0 check)")
    fun deepSeekV4NegativeBudgetFlags() {
        assertFlags(
            ApiProvider.DEEPSEEK, "deepseek-v4-pro", reasoningBudget = -1,
            expected = listOf(true, true, true, true, true, true, true, false),
        )
    }

    @Test
    @DisplayName("characterization: Anthropic hides all sampling controls, keeps reasoning effort")
    fun anthropicFlags() {
        assertFlags(
            ApiProvider.ANTHROPIC, "claude-sonnet-4-20250514",
            expected = listOf(true, false, false, false, false, false, false, true),
        )
    }

    @Test
    @DisplayName("characterization: Z.ai keeps temperature and topP only")
    fun zaiFlags() {
        assertFlags(
            ApiProvider.ZAI, "glm-4.6",
            expected = listOf(true, true, true, false, false, false, false, true),
        )
    }

    @Test
    @DisplayName("characterization: Google keeps temperature/topP via defaults while hiding minP and penalties")
    fun googleFlags() {
        // Pin: temperature and topP are not listed in the GOOGLE branch, so
        // they stay at the `true` default even though minP is hidden.
        assertFlags(
            ApiProvider.GOOGLE, "gemini-2.5-flash",
            expected = listOf(true, true, true, true, false, false, false, false),
        )
    }

    @Test
    @DisplayName("characterization: OpenAI o-series hides temperature/topP/minP/penalties, keeps topK")
    fun openAiReasoningFlags() {
        assertFlags(
            ApiProvider.OPENAI, "o1-mini",
            expected = listOf(true, false, false, true, false, false, false, true),
        )
    }

    @Test
    @DisplayName("characterization: OpenAI nano suffix counts as a reasoning model")
    fun openAiNanoFlags() {
        assertFlags(
            ApiProvider.OPENAI, "gpt-5.4-nano",
            expected = listOf(true, false, false, true, false, false, false, true),
        )
    }

    @Test
    @DisplayName("characterization: non-reasoning OpenAI falls through to all-default support")
    fun openAiNonReasoningFallsThrough() {
        // Pin: the OPENAI branch is guarded by isOpenAiReasoningModel, so a
        // plain chat model gets the `else` result — every flag true,
        // including reasoning effort.
        assertFlags(
            ApiProvider.OPENAI, "gpt-4o",
            expected = listOf(true, true, true, true, true, true, true, true),
        )
    }

    @Test
    @DisplayName("characterization: OPENROUTER and FAL fall through to all-default support")
    fun unlistedProvidersFallThrough() {
        val allTrue = listOf(true, true, true, true, true, true, true, true)
        assertFlags(ApiProvider.OPENROUTER, "some/model", expected = allTrue)
        assertFlags(ApiProvider.FAL, "fal-ai/some/model", expected = allTrue)
    }

    @Test
    @DisplayName("characterization: xAI multi-agent drops maxTokens and penalties, keeps reasoning effort")
    fun xaiMultiAgentFlags() {
        assertFlags(
            ApiProvider.XAI, "grok-4.20-multi-agent-0309",
            expected = listOf(false, true, true, false, false, false, false, true),
        )
    }

    @Test
    @DisplayName("characterization: xAI grok-4.3 drops maxTokens, keeps reasoning effort, hides penalties")
    fun xaiGrok43Flags() {
        assertFlags(
            ApiProvider.XAI, "grok-4.3",
            expected = listOf(false, true, true, false, false, false, false, true),
        )
    }

    @Test
    @DisplayName("characterization: xAI plain grok-4.20 keeps maxTokens and penalties (family needs the trailing dash)")
    fun xaiPlainGrok420Flags() {
        // Pin: matchesXaiGrok420Family requires the "grok-4.20-" prefix, and
        // the reasoning-family matcher does not claim bare "grok-4.20", so
        // this id keeps maxTokens and both penalties.
        assertFlags(
            ApiProvider.XAI, "grok-4.20",
            expected = listOf(true, true, true, false, false, true, true, false),
        )
    }

    @Test
    @DisplayName("characterization: xAI grok-3 hides penalties but not reasoning effort (mini-only)")
    fun xaiGrok3Flags() {
        assertFlags(
            ApiProvider.XAI, "grok-3",
            expected = listOf(true, true, true, false, false, false, false, false),
        )
    }

    @Test
    @DisplayName("characterization: xAI grok-code-fast-1 is not a reasoning model for penalty purposes")
    fun xaiCodeFastFlags() {
        assertFlags(
            ApiProvider.XAI, "grok-code-fast-1",
            expected = listOf(true, true, true, false, false, true, true, false),
        )
    }

    @Test
    @DisplayName("characterization: parameterSupport embeds the reasoningPolicy for the same provider and model")
    fun reasoningPolicyPropagation() {
        fun embedded(
            provider: ApiProvider,
            modelId: String,
        ): ApiReasoningPolicy =
            ApiProviderModelPolicy.parameterSupport(provider = provider, modelId = modelId).reasoningPolicy

        assertEquals(
            ApiReasoningControlStyle.XAI_MULTI_AGENT,
            embedded(ApiProvider.XAI, "grok-4.20-multi-agent-0309").controlStyle,
        )
        assertEquals(
            listOf(
                ApiReasoningEffort.NONE,
                ApiReasoningEffort.LOW,
                ApiReasoningEffort.MEDIUM,
                ApiReasoningEffort.HIGH,
            ),
            embedded(ApiProvider.XAI, "grok-4.3").supportedEfforts,
        )
        val standard = embedded(ApiProvider.ANTHROPIC, "claude-sonnet-4-20250514")
        assertEquals(ApiReasoningControlStyle.STANDARD, standard.controlStyle)
        assertEquals(
            listOf(
                ApiReasoningEffort.LOW,
                ApiReasoningEffort.MEDIUM,
                ApiReasoningEffort.HIGH,
                ApiReasoningEffort.XHIGH,
            ),
            standard.supportedEfforts,
        )
        assertEquals(ApiReasoningEffort.LOW, standard.defaultEffort)
        // The embedded policy is exactly what reasoningPolicy() returns.
        assertEquals(
            ApiProviderModelPolicy.reasoningPolicy(ApiProvider.XAI, "grok-4.3"),
            embedded(ApiProvider.XAI, "grok-4.3"),
        )
    }
}
