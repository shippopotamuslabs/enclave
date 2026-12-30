package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EnabledModelsNavSubtitleTest {
    private val catalog =
        listOf(
            ProvidedRosterModel(
                modelId = "openai/gpt-5",
                displayName = "OpenAI: GPT-5",
                isMultimodal = true,
                contextLength = 400000,
                promptUsdPerMillion = 1.25,
                completionUsdPerMillion = 10.0,
                supportsReasoning = true,
            ),
            ProvidedRosterModel(
                modelId = "deepseek/deepseek-chat-v3.1",
                displayName = "DeepSeek: DeepSeek V3.1",
                isMultimodal = false,
                contextLength = 163840,
                promptUsdPerMillion = 0.25,
                completionUsdPerMillion = 0.95,
                supportsReasoning = true,
            ),
            ProvidedRosterModel(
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
    fun `subtitle matches a known enabled set over the catalog total`() {
        val state =
            buildEnabledModelsUiState(
                enabledState =
                    EnabledModelsState(
                        enabledModelIds = setOf("openai/gpt-5", "google/gemini-3-flash-preview"),
                        isSeeded = true,
                    ),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
                mediaCatalogState = ProvidedMediaCatalogLoadState.Loaded(emptyList()),
            )

        assertEquals("2 of 3 models enabled", enabledModelsNavSubtitle(state))
    }

    @Test
    fun `subtitle is null while the catalog is loading and nothing is countable`() {
        assertEquals(null, enabledModelsNavSubtitle(EnabledModelsUiState()))
    }

    @Test
    fun `subtitle is null when the catalog failed with no rows`() {
        val state = EnabledModelsUiState(catalogStatus = EnabledModelsCatalogStatusUi.FAILED)

        assertEquals(null, enabledModelsNavSubtitle(state))
    }

    @Test
    fun `subtitle is null while loading even when byok and local rows are countable`() {
        // The Provided roster contributes no rows until LOADED, so a
        // total built from BYOK/Local rows alone is partial.
        val state =
            EnabledModelsUiState(
                catalogStatus = EnabledModelsCatalogStatusUi.LOADING,
                cloud = EnabledModelsSectionRowsUi(enabledCount = 1, totalCount = 2),
            )

        assertEquals(null, enabledModelsNavSubtitle(state))
    }

    @Test
    fun `subtitle is null when the catalog failed even when byok and local rows are countable`() {
        val state =
            EnabledModelsUiState(
                catalogStatus = EnabledModelsCatalogStatusUi.FAILED,
                cloud = EnabledModelsSectionRowsUi(enabledCount = 1, totalCount = 2),
            )

        assertEquals(null, enabledModelsNavSubtitle(state))
    }

    @Test
    fun `subtitle renders a loaded empty catalog as a real zero count`() {
        val state =
            EnabledModelsUiState(
                catalogStatus = EnabledModelsCatalogStatusUi.LOADED,
                media = MediaSectionUi(catalogStatus = EnabledModelsCatalogStatusUi.LOADED),
            )

        assertEquals("0 of 0 models enabled", enabledModelsNavSubtitle(state))
    }

    @Test
    fun `subtitle renders counts signed out when local rows are countable`() {
        val state =
            EnabledModelsUiState(
                catalogStatus = EnabledModelsCatalogStatusUi.SIGNED_OUT,
                media = MediaSectionUi(catalogStatus = EnabledModelsCatalogStatusUi.LOADED),
                cloud = EnabledModelsSectionRowsUi(enabledCount = 1, totalCount = 2),
            )

        assertEquals("1 of 2 models enabled", enabledModelsNavSubtitle(state))
    }

    @Test
    fun `subtitle is null while the media catalog is loading even when the provided catalog loaded`() {
        // Media rows contribute nothing until the media catalog is
        // LOADED, so the headline total would be partial (ENC-1158).
        val state =
            EnabledModelsUiState(
                catalogStatus = EnabledModelsCatalogStatusUi.LOADED,
                media = MediaSectionUi(catalogStatus = EnabledModelsCatalogStatusUi.LOADING),
                cloud = EnabledModelsSectionRowsUi(enabledCount = 2, totalCount = 3),
            )

        assertEquals(null, enabledModelsNavSubtitle(state))
    }

    @Test
    fun `subtitle is null when the media catalog failed even when the provided catalog loaded`() {
        val state =
            EnabledModelsUiState(
                catalogStatus = EnabledModelsCatalogStatusUi.LOADED,
                media = MediaSectionUi(catalogStatus = EnabledModelsCatalogStatusUi.FAILED),
                cloud = EnabledModelsSectionRowsUi(enabledCount = 2, totalCount = 3),
            )

        assertEquals(null, enabledModelsNavSubtitle(state))
    }

    @Test
    fun `subtitle spans media rows once the media catalog loaded`() {
        val state =
            buildEnabledModelsUiState(
                enabledState =
                    EnabledModelsState(
                        enabledModelIds = setOf("openai/gpt-5"),
                        isSeeded = true,
                    ),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
                mediaState =
                    ProvidedMediaEnabledModelsState(
                        enabledModelIds = setOf("fal-ai/flux/schnell"),
                        isSeeded = true,
                    ),
                mediaCatalogState =
                    ProvidedMediaCatalogLoadState.Loaded(
                        listOf(
                            DiscoveredApiModel(id = "fal-ai/flux/schnell"),
                            DiscoveredApiModel(id = "fal-ai/kling-video"),
                        ),
                    ),
            )

        assertEquals("2 of 5 models enabled", enabledModelsNavSubtitle(state))
    }

    @Test
    fun `subtitle spans provided byok and local rows`() {
        val state =
            buildEnabledModelsUiState(
                enabledState =
                    EnabledModelsState(
                        enabledModelIds = setOf("openai/gpt-5"),
                        isSeeded = true,
                    ),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
                byokState =
                    ByokEnabledModelsState(
                        enabledConfigIds = setOf("cfg-or-1"),
                        isSeeded = true,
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
                localState =
                    LocalEnabledModelsState(
                        enabledConfigIds = emptySet(),
                        isSeeded = true,
                    ),
                localCatalog =
                    listOf(
                        LocalEnabledModelCatalogEntry(
                            configId = "cfg-loc-1",
                            displayName = "Default",
                            assetDisplayName = "Meta Llama 3 8B Instruct",
                        ),
                    ),
                mediaCatalogState = ProvidedMediaCatalogLoadState.Loaded(emptyList()),
            )

        assertEquals("2 of 6 models enabled", enabledModelsNavSubtitle(state))
    }
}
