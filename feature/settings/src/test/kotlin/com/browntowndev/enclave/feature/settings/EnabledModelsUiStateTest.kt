package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogModel
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EnabledModelsUiStateTest {
    private val catalog =
        listOf(
            ProvidedCatalogModel(
                modelId = "openai/gpt-5",
                displayName = "OpenAI: GPT-5",
                isMultimodal = true,
                contextLength = 400000,
                promptUsdPerMillion = 1.25,
                completionUsdPerMillion = 10.0,
                supportsReasoning = true,
            ),
            ProvidedCatalogModel(
                modelId = "deepseek/deepseek-chat-v3.1",
                displayName = "DeepSeek: DeepSeek V3.1",
                isMultimodal = false,
                contextLength = 163840,
                promptUsdPerMillion = 0.25,
                completionUsdPerMillion = 0.95,
                supportsReasoning = true,
            ),
            ProvidedCatalogModel(
                modelId = "google/gemini-3-flash-preview",
                displayName = "Google: Gemini 3 Flash Preview",
                isMultimodal = true,
                contextLength = 1048576,
                promptUsdPerMillion = 0.5,
                completionUsdPerMillion = 3.0,
                supportsReasoning = true,
            ),
        )

    @Test
    fun `unseeded allowlist enables the full catalog`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
            )

        assertEquals(3, state.enabledCount)
        assertEquals(3, state.totalCount)
        assertTrue(state.models.all { it.isEnabled })
    }

    @Test
    fun `seeded empty allowlist enables nothing`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(enabledModelIds = emptySet(), isSeeded = true),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
            )

        assertEquals(0, state.enabledCount)
        assertTrue(state.models.none { it.isEnabled })
    }

    @Test
    fun `search matches display name id and lab`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(searchQuery = "GEMINI"),
                defaultModels = emptyList(),
                catalog = catalog,
            )

        assertEquals(listOf("google/gemini-3-flash-preview"), state.models.map { it.id })
    }

    @Test
    fun `lab filter keeps only the selected lab prefix`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(selectedLab = "openai"),
                defaultModels = emptyList(),
                catalog = catalog,
            )

        assertEquals(listOf("openai/gpt-5"), state.models.map { it.id })
        assertEquals(listOf("deepseek", "google", "openai"), state.labs)
    }

    @Test
    fun `sort by price orders cheapest first`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(sort = EnabledModelsSortUi.PRICE),
                defaultModels = emptyList(),
                catalog = catalog,
            )

        assertEquals("deepseek/deepseek-chat-v3.1", state.models.first().id)
        assertEquals("openai/gpt-5", state.models.last().id)
    }

    @Test
    fun `sort by context orders largest first`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(sort = EnabledModelsSortUi.CONTEXT),
                defaultModels = emptyList(),
                catalog = catalog,
            )

        assertEquals("google/gemini-3-flash-preview", state.models.first().id)
    }

    @Test
    fun `rows carry price context and capability labels`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
            )

        val gpt5 = state.models.single { it.id == "openai/gpt-5" }
        assertEquals("$1.25 in / $10.00 out per 1M tokens", gpt5.priceLabel)
        assertEquals("400,000 context", gpt5.contextLabel)
        assertEquals("Vision · Reasoning", gpt5.capabilityLabel)
        assertEquals("openai", gpt5.lab)

        val deepseek = state.models.single { it.id == "deepseek/deepseek-chat-v3.1" }
        assertEquals("Reasoning", deepseek.capabilityLabel)
    }

    @Test
    fun `zero price model row has empty price label`() {
        val zeroPriced =
            listOf(
                ProvidedCatalogModel(
                    modelId = "x-ai/grok-4.20",
                    displayName = "SpaceXSI: Grok 4.20",
                    isMultimodal = true,
                    contextLength = 2000000,
                    promptUsdPerMillion = 0.0,
                    completionUsdPerMillion = 0.0,
                    supportsReasoning = true,
                ),
            )
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = zeroPriced,
            )

        assertEquals("", state.models.single().priceLabel)
    }

    @Test
    fun `assigned provided slots are labeled on the row`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels =
                    listOf(
                        DefaultModelAssignment(
                            modelType = ModelType.FAST,
                            source = ModelSource.PROVIDED,
                            providedModelId = "openai/gpt-5",
                        ),
                    ),
                catalog = catalog,
            )

        assertEquals(listOf("Fast"), state.models.single { it.id == "openai/gpt-5" }.assignedSlotLabels)
        assertTrue(state.models.single { it.id == "deepseek/deepseek-chat-v3.1" }.assignedSlotLabels.isEmpty())
    }

    @Test
    fun `partner line is the verbatim catalog line`() {
        assertEquals("Runs on partner infrastructure via OpenRouter", ENABLED_MODELS_PARTNER_LINE)
    }
}
