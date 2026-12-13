package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ApiPresetDraftConversionTest {
    private val credentialsId = ApiCredentialsId("creds-1")

    @Test
    fun `gate and pin resets routing for non-openrouter providers`() {
        val draft =
            ApiPresetDraft(
                modelId = "gpt-4o",
                displayName = "GPT-4o",
                openRouterRouting =
                    OpenRouterRoutingConfiguration(
                        providerSort = OpenRouterProviderSort.PRICE,
                        allowFallbacks = false,
                    ),
            )

        val config =
            draft.toApiModelConfiguration(
                apiCredentialsId = credentialsId,
                provider = ApiProvider.OPENAI,
                routingPolicy = ApiPresetRoutingPolicy.GATE_AND_PIN,
            )

        assertEquals(OpenRouterRoutingConfiguration(), config.openRouterRouting)
    }

    @Test
    fun `gate and pin enforces pinning invariant for openrouter`() {
        val draft =
            ApiPresetDraft(
                modelId = "openrouter/gpt-4o",
                displayName = "GPT-4o",
                openRouterRouting =
                    OpenRouterRoutingConfiguration(
                        allowFallbacks = true,
                        preferredProvider = "anthropic",
                    ),
            )

        val config =
            draft.toApiModelConfiguration(
                apiCredentialsId = credentialsId,
                provider = ApiProvider.OPENROUTER,
                routingPolicy = ApiPresetRoutingPolicy.GATE_AND_PIN,
            )

        assertEquals("anthropic", config.openRouterRouting.preferredProvider)
        assertEquals(false, config.openRouterRouting.allowFallbacks)
    }

    @Test
    fun `verbatim preserves routing without a provider`() {
        val routing =
            OpenRouterRoutingConfiguration(
                providerSort = OpenRouterProviderSort.PRICE,
                allowFallbacks = true,
                preferredProvider = "anthropic",
            )
        val draft = ApiPresetDraft(modelId = "m", displayName = "M", openRouterRouting = routing)

        val config =
            draft.toApiModelConfiguration(
                apiCredentialsId = credentialsId,
                routingPolicy = ApiPresetRoutingPolicy.VERBATIM,
            )

        assertEquals(routing, config.openRouterRouting)
    }

    @Test
    fun `gate and pin without provider throws`() {
        val draft = ApiPresetDraft(modelId = "m", displayName = "M")

        assertThrows(IllegalArgumentException::class.java) {
            draft.toApiModelConfiguration(apiCredentialsId = credentialsId)
        }
    }

    @Test
    fun `reasoning effort falls back to default only when draft is null`() {
        val draftWithoutEffort = ApiPresetDraft(modelId = "m", displayName = "M")
        val draftWithEffort =
            ApiPresetDraft(modelId = "m", displayName = "M", reasoningEffort = ApiReasoningEffort.HIGH)

        assertEquals(
            ApiReasoningEffort.MEDIUM,
            draftWithoutEffort
                .toApiModelConfiguration(
                    apiCredentialsId = credentialsId,
                    provider = ApiProvider.OPENAI,
                    defaultReasoningEffort = ApiReasoningEffort.MEDIUM,
                ).reasoningEffort,
        )
        assertEquals(
            ApiReasoningEffort.HIGH,
            draftWithEffort
                .toApiModelConfiguration(
                    apiCredentialsId = credentialsId,
                    provider = ApiProvider.OPENAI,
                    defaultReasoningEffort = ApiReasoningEffort.MEDIUM,
                ).reasoningEffort,
        )
    }
}
