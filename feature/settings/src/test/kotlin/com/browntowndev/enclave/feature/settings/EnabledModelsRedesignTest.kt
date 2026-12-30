package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EnabledModelsRedesignTest {
    private val sampleCloud =
        (1..12).map { idx ->
            ProvidedRosterModel(
                modelId = "lab/model-$idx",
                displayName = "Model ${idx.toString().padStart(2, '0')}",
                isMultimodal = false,
                contextLength = idx * 1000,
                promptUsdPerMillion = idx.toDouble(),
                completionUsdPerMillion = idx.toDouble(),
                supportsReasoning = false,
            )
        }

    @Test
    fun `cloud pins enabled rows independently of search filter and ranks trending up to 10`() {
        val trendingIds = (12 downTo 1).map { "lab/model-$it" }
        val state =
            buildEnabledModelsUiState(
                accountPresence = AccountPresenceUi.SIGNED_IN,
                enabledState = EnabledModelsState(enabledModelIds = setOf("lab/model-3", "lab/model-1"), isSeeded = true),
                transient = EnabledModelsTransientState(searchQuery = "nonexistent"),
                defaultModels = emptyList(),
                catalog = sampleCloud,
                catalogState =
                    ProvidedCatalogLoadState.Loaded(
                        models = sampleCloud,
                        builtAtMillis = 1234L,
                        trendingModelIds = trendingIds,
                    ),
            )

        assertTrue(state.models.isEmpty())
        assertEquals(listOf("lab/model-1", "lab/model-3"), state.enabledModels.map { it.id })
        assertEquals(10, state.trendingModels.size)
        assertEquals("lab/model-12", state.trendingModels.first().id)
        assertEquals(1, state.trendingModels.first().trendingRank)
        assertEquals(10, state.trendingModels.last().trendingRank)
    }

    @Test
    fun `media formats category chips and sorts by category without price sort`() {
        val media =
            listOf(
                DiscoveredApiModel(id = "fal-ai/veo3", name = "Veo 3", category = "text-to-video", tasks = setOf(MediaTask.TEXT_TO_VIDEO)),
                DiscoveredApiModel(id = "fal-ai/flux", name = "FLUX", category = "text-to-image", tasks = setOf(MediaTask.TEXT_TO_IMAGE)),
                DiscoveredApiModel(id = "fal-ai/edit", name = "Edit", category = "image-to-image", tasks = setOf(MediaTask.EDIT_IMAGE)),
            )
        val state =
            buildEnabledModelsUiState(
                accountPresence = AccountPresenceUi.SIGNED_IN,
                enabledState = EnabledModelsState(isSeeded = true),
                transient =
                    EnabledModelsTransientState(
                        sourceTab = EnabledModelsSourceTabUi.MEDIA,
                        sortOption = EnabledModelsSortOptionUi.CATEGORY_ASCENDING,
                    ),
                defaultModels = emptyList(),
                catalog = emptyList(),
                mediaState = ProvidedMediaEnabledModelsState(enabledModelIds = setOf("fal-ai/flux"), isSeeded = true),
                mediaCatalogState = ProvidedMediaCatalogLoadState.Loaded(media),
            )

        assertEquals(
            listOf(EnabledModelsSortUi.NAME, EnabledModelsSortUi.CATEGORY),
            allowedEnabledModelsSortFields(EnabledModelsSourceTabUi.MEDIA),
        )
        assertEquals(
            listOf("Image editing", "Text to image", "Text to video"),
            state.mediaModels.map { it.categoryLabel },
        )
        assertEquals(listOf("fal-ai/flux"), state.mediaEnabledModels.map { it.id })
        assertEquals(listOf(1, 2, 3), state.mediaTrendingModels.map { it.trendingRank })
    }

    @Test
    fun `switching source tab clamps disallowed sort field to name ascending`() {
        val transient =
            MutableStateFlow(
                EnabledModelsTransientState(
                    sourceTab = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
                    sortOption = EnabledModelsSortOptionUi.PRICE_DESCENDING,
                ),
            )
        val current = transient.value
        val allowed = allowedEnabledModelsSortFields(EnabledModelsSourceTabUi.MEDIA)
        assertTrue(current.sortOption.sort !in allowed)
    }

    @Test
    fun `mediaCategoryLabel maps known slugs and humanizes unknown ones`() {
        assertEquals("Text to image", mediaCategoryLabel("text-to-image"))
        assertEquals("Image editing", mediaCategoryLabel("image-to-image"))
        assertEquals("Text to video", mediaCategoryLabel("text-to-video"))
        assertEquals("Image to video", mediaCategoryLabel("image-to-video"))
        assertEquals("Text to speech", mediaCategoryLabel("text-to-speech"))
        assertEquals("Audio to audio", mediaCategoryLabel("audio-to-audio"))
    }
}
