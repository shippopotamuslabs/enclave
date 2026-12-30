package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogPort
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.application.usecase.media.FalCatalogRateLimitBackoff
import com.browntowndev.enclave.application.usecase.settings.ObserveProvidedMediaCatalogUseCase
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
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
    fun `unseeded media search results render enabled and contribute to pinned enabled count`() {
        val trending = listOf(DiscoveredApiModel(id = "fal-ai/flux", name = "FLUX", category = "text-to-image"))
        val searchRow = toMediaSearchRowUi(DiscoveredApiModel(id = "fal-ai/veo3", name = "Veo 3", category = "text-to-video"))
        val state =
            buildEnabledModelsUiState(
                accountPresence = AccountPresenceUi.SIGNED_IN,
                enabledState = EnabledModelsState(isSeeded = true),
                transient =
                    EnabledModelsTransientState(
                        sourceTab = EnabledModelsSourceTabUi.MEDIA,
                        mediaSearchStatus = MediaSearchStatusUi.LOADED,
                        mediaSearchResults = listOf(searchRow),
                    ),
                defaultModels = emptyList(),
                catalog = emptyList(),
                mediaState = ProvidedMediaEnabledModelsState(isSeeded = false, disabledModelIds = emptySet()),
                mediaCatalogState = ProvidedMediaCatalogLoadState.Loaded(trending),
            )

        assertEquals(true, state.mediaSearch.results.single().isEnabled)
        assertEquals(setOf("fal-ai/flux", "fal-ai/veo3"), state.mediaEnabledModels.map { it.id }.toSet())
        assertEquals(2, state.mediaEnabledCount)
    }

    @Test
    fun `withSourceTabClampedSort resets disallowed sort and preserves allowed sort`() {
        val cloudPrice =
            EnabledModelsTransientState(
                sourceTab = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
                sortOption = EnabledModelsSortOptionUi.PRICE_DESCENDING,
            )
        val switchedToMedia = withSourceTabClampedSort(cloudPrice, EnabledModelsSourceTabUi.MEDIA)
        assertEquals(EnabledModelsSourceTabUi.MEDIA, switchedToMedia.sourceTab)
        assertEquals(EnabledModelsSortOptionUi.NAME_ASCENDING, switchedToMedia.sortOption)

        val cloudContext =
            EnabledModelsTransientState(
                sourceTab = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
                sortOption = EnabledModelsSortOptionUi.CONTEXT_DESCENDING,
            )
        val switchedToLocal = withSourceTabClampedSort(cloudContext, EnabledModelsSourceTabUi.LOCAL)
        assertEquals(EnabledModelsSourceTabUi.LOCAL, switchedToLocal.sourceTab)
        assertEquals(EnabledModelsSortOptionUi.CONTEXT_DESCENDING, switchedToLocal.sortOption)
    }

    @Test
    fun `media search coordinator handles loaded, backoff rounding, and unexpected errors`() =
        runTest {
            val loadedModel = DiscoveredApiModel(id = "fal-ai/flux-2", name = "FLUX 2", category = "text-to-image")
            val port =
                object : ApiModelCatalogPort {
                    var next: suspend () -> ApiModelCatalogResult = { ApiModelCatalogResult(listOf(loadedModel)) }

                    override suspend fun fetchModels(
                        provider: ApiProvider,
                        credential: String,
                        baseUrl: String?,
                    ): ApiModelCatalogResult = error("unused")

                    override suspend fun fetchModel(
                        provider: ApiProvider,
                        credential: String,
                        modelId: String,
                        baseUrl: String?,
                    ): DiscoveredApiModel? = error("unused")

                    override suspend fun fetchFalCatalogPage(
                        credential: String,
                        category: String?,
                        query: String?,
                        status: String,
                    ): ApiModelCatalogResult = next()
                }
            val clock = TestClock()
            val backoff = FalCatalogRateLimitBackoff(clock)
            val useCase = ObserveProvidedMediaCatalogUseCase(port, backoff)
            val errorHandler = FakeViewModelErrorHandler()
            val coordinator = MediaCatalogSearchCoordinator()
            val transient = MutableStateFlow(EnabledModelsTransientState(mediaSearchQuery = "flux"))

            coordinator.submit(this, useCase, errorHandler, transient)
            advanceUntilIdle()
            assertEquals(MediaSearchStatusUi.LOADED, transient.value.mediaSearchStatus)
            assertEquals(listOf("fal-ai/flux-2"), transient.value.mediaSearchResults.map { it.id })

            port.next = { throw IllegalStateException("boom") }
            coordinator.submit(this, useCase, errorHandler, transient)
            advanceUntilIdle()
            assertEquals(MediaSearchStatusUi.FAILED, transient.value.mediaSearchStatus)

            port.next = {
                throw ApiModelCatalogException(
                    errorCode = ApiModelCatalogErrorCode.RATE_LIMITED,
                    message = "429",
                    retryAfterMs = 1_200L,
                )
            }
            coordinator.submit(this, useCase, errorHandler, transient)
            advanceUntilIdle()
            assertEquals(MediaSearchStatusUi.FAILED, transient.value.mediaSearchStatus)

            coordinator.submit(this, useCase, errorHandler, transient)
            advanceUntilIdle()
            assertEquals(MediaSearchStatusUi.BACKOFF, transient.value.mediaSearchStatus)
            assertEquals("Rate limited by Fal. Try again in 2s.", transient.value.mediaSearchMessage)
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
