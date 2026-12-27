package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EnabledModelsSourceSegmentLabelsTest {
    @Test
    fun `each segment count equals its catalog size`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(enabledModelIds = emptySet(), isSeeded = true),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog =
                    listOf(
                        providedModel("openai/gpt-5"),
                        providedModel("anthropic/claude-sonnet-4.5"),
                        providedModel("google/gemini-3-flash-preview"),
                    ),
                byokCatalog =
                    listOf(
                        ByokEnabledModelCatalogEntry(
                            configId = "cfg-or-1",
                            displayName = "GPT-5.2 Reliability",
                            modelId = "openai/gpt-5.2",
                            isMultimodal = true,
                        ),
                        ByokEnabledModelCatalogEntry(
                            configId = "cfg-or-2",
                            displayName = "Claude Sonnet via OpenRouter",
                            modelId = "anthropic/claude-sonnet-4.5",
                            isMultimodal = false,
                        ),
                    ),
                localCatalog =
                    listOf(
                        LocalEnabledModelCatalogEntry(
                            configId = "cfg-loc-1",
                            displayName = "Default",
                            assetDisplayName = "Meta Llama 3 8B Instruct",
                        ),
                    ),
                mediaCatalogState =
                    ProvidedMediaCatalogLoadState.Loaded(
                        listOf(
                            DiscoveredApiModel(id = "fal-ai/flux/schnell"),
                            DiscoveredApiModel(id = "fal-ai/kling-video"),
                        ),
                    ),
            )

        assertEquals(
            listOf("Cloud · 3", "BYOK · 2", "Local · 1", "Media · 2"),
            enabledModelsSourceSegmentLabels(state),
        )
    }

    @Test
    fun `media segment count is zero until the media catalog loads`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(enabledModelIds = emptySet(), isSeeded = true),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = emptyList(),
            )

        assertEquals(
            listOf("Cloud · 0", "BYOK · 0", "Local · 0", "Media · 0"),
            enabledModelsSourceSegmentLabels(state),
        )
    }

    private fun providedModel(modelId: String) =
        ProvidedRosterModel(
            modelId = modelId,
            displayName = modelId,
            isMultimodal = false,
            contextLength = 0,
            promptUsdPerMillion = 0.0,
            completionUsdPerMillion = 0.0,
            supportsReasoning = false,
        )
}
