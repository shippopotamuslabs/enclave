package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.application.usecase.media.FalCatalogRateLimitBackoff
import com.browntowndev.enclave.application.usecase.settings.ObserveProvidedMediaCatalogUseCase
import com.browntowndev.enclave.core.testing.FakeApiModelCatalogPort
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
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

        assertTrue(state.cloud.models.isEmpty())
        assertEquals(listOf("lab/model-1", "lab/model-3"), state.cloud.enabledModels.map { it.id })
        assertEquals(10, state.cloud.trendingModels.size)
        assertEquals("lab/model-12", state.cloud.trendingModels.first().id)
        assertEquals(1, state.cloud.trendingModels.first().trendingRank)
        assertEquals(10, state.cloud.trendingModels.last().trendingRank)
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
            state.media.rows.models.map { it.categoryLabel },
        )
        assertEquals(listOf("fal-ai/flux"), state.media.rows.enabledModels.map { it.id })
        assertEquals(listOf(1, 2, 3), state.media.rows.trendingModels.map { it.trendingRank })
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
                        mediaSearch =
                            MediaSearchUiState(
                                status = MediaSearchStatusUi.LOADED,
                                results = listOf(searchRow),
                            ),
                    ),
                defaultModels = emptyList(),
                catalog = emptyList(),
                mediaState = ProvidedMediaEnabledModelsState(isSeeded = false, disabledModelIds = emptySet()),
                mediaCatalogState = ProvidedMediaCatalogLoadState.Loaded(trending),
            )

        assertEquals(true, state.media.search.results.single().isEnabled)
        assertEquals(setOf("fal-ai/flux", "fal-ai/veo3"), state.media.rows.enabledModels.map { it.id }.toSet())
        // Catalog count stays bounded by totalCount so "X of Y enabled" never exceeds Y.
        assertEquals(1, state.media.rows.enabledCount)
        assertEquals(1, state.media.rows.totalCount)
        // The pinned Enabled header count source equals the merged pinned list size.
        assertEquals(state.media.rows.enabledModels.size, 2)
    }

    @Test
    fun `search-only enabled media model stays pinned when later search fails`() {
        val trending = listOf(DiscoveredApiModel(id = "fal-ai/flux", name = "FLUX", category = "text-to-image"))
        val searchRow = toMediaSearchRowUi(DiscoveredApiModel(id = "fal-ai/veo3", name = "Veo 3", category = "text-to-video"))
        val state =
            buildEnabledModelsUiState(
                accountPresence = AccountPresenceUi.SIGNED_IN,
                enabledState = EnabledModelsState(isSeeded = true),
                transient =
                    EnabledModelsTransientState(
                        sourceTab = EnabledModelsSourceTabUi.MEDIA,
                        mediaSearch =
                            MediaSearchUiState(
                                status = MediaSearchStatusUi.FAILED,
                                results = listOf(searchRow),
                            ),
                    ),
                defaultModels = emptyList(),
                catalog = emptyList(),
                mediaState = ProvidedMediaEnabledModelsState(isSeeded = false, disabledModelIds = emptySet()),
                mediaCatalogState = ProvidedMediaCatalogLoadState.Loaded(trending),
            )

        assertEquals(setOf("fal-ai/flux", "fal-ai/veo3"), state.media.rows.enabledModels.map { it.id }.toSet())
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
                FakeApiModelCatalogPort().apply {
                    falPageHandler = { ApiModelCatalogResult(listOf(loadedModel)) }
                }
            val clock = TestClock()
            val backoff = FalCatalogRateLimitBackoff(clock)
            val useCase = ObserveProvidedMediaCatalogUseCase(port, backoff)
            val errorHandler = FakeViewModelErrorHandler()
            val transient = MutableStateFlow(EnabledModelsTransientState(mediaSearch = MediaSearchUiState(query = "flux")))
            val coordinator = MediaCatalogSearchCoordinator(useCase, errorHandler, transient)

            coordinator.submit(this)
            advanceUntilIdle()
            assertEquals(MediaSearchStatusUi.LOADED, transient.value.mediaSearch.status)
            assertEquals(listOf("fal-ai/flux-2"), transient.value.mediaSearch.results.map { it.id })

            port.falPageHandler = { throw IllegalStateException("boom") }
            coordinator.submit(this)
            advanceUntilIdle()
            assertEquals(MediaSearchStatusUi.FAILED, transient.value.mediaSearch.status)

            port.falPageHandler = {
                throw ApiModelCatalogException(
                    errorCode = ApiModelCatalogErrorCode.RATE_LIMITED,
                    message = "429",
                    retryAfterMs = 1_200L,
                )
            }
            coordinator.submit(this)
            advanceUntilIdle()
            assertEquals(MediaSearchStatusUi.BACKOFF, transient.value.mediaSearch.status)
            assertEquals("Rate limited by Fal. Try again in 2s.", transient.value.mediaSearch.message)

            coordinator.submit(this)
            advanceUntilIdle()
            assertEquals(MediaSearchStatusUi.BACKOFF, transient.value.mediaSearch.status)
            assertEquals("Rate limited by Fal. Try again in 2s.", transient.value.mediaSearch.message)
        }

    @Test
    fun `media search filters changed mid-flight discard the stale search`() =
        runTest {
            val loadedModel = DiscoveredApiModel(id = "fal-ai/flux-2", name = "FLUX 2", category = "text-to-image")
            lateinit var transient: MutableStateFlow<EnabledModelsTransientState>
            val port =
                FakeApiModelCatalogPort().apply {
                    falPageHandler = {
                        // The user edits the query while this search runs.
                        transient.update {
                            it.copy(mediaSearch = it.mediaSearch.copy(query = "veo"))
                        }
                        ApiModelCatalogResult(listOf(loadedModel))
                    }
                }
            val useCase = ObserveProvidedMediaCatalogUseCase(port, FalCatalogRateLimitBackoff(TestClock()))
            transient =
                MutableStateFlow(
                    EnabledModelsTransientState(mediaSearch = MediaSearchUiState(query = "flux")),
                )
            val coordinator = MediaCatalogSearchCoordinator(useCase, FakeViewModelErrorHandler(), transient)

            coordinator.submit(this)
            advanceUntilIdle()

            assertEquals("veo", transient.value.mediaSearch.query)
            assertEquals(MediaSearchStatusUi.IDLE, transient.value.mediaSearch.status)
            assertTrue(transient.value.mediaSearch.results.isEmpty())
        }

    @Test
    fun `media search without retry-after falls back to the 30 second backoff`() =
        runTest {
            val port =
                FakeApiModelCatalogPort().apply {
                    falPageHandler = {
                        throw ApiModelCatalogException(
                            errorCode = ApiModelCatalogErrorCode.RATE_LIMITED,
                            message = "429",
                            retryAfterMs = null,
                        )
                    }
                }
            val useCase = ObserveProvidedMediaCatalogUseCase(port, FalCatalogRateLimitBackoff(TestClock()))
            val transient = MutableStateFlow(EnabledModelsTransientState(mediaSearch = MediaSearchUiState(query = "flux")))
            val coordinator = MediaCatalogSearchCoordinator(useCase, FakeViewModelErrorHandler(), transient)

            coordinator.submit(this)
            advanceUntilIdle()

            assertEquals(MediaSearchStatusUi.BACKOFF, transient.value.mediaSearch.status)
            assertEquals("Rate limited by Fal. Try again in 30s.", transient.value.mediaSearch.message)
        }

    @Test
    fun `two-task media row keeps beyond-chip tasks in the capability label`() {
        val row =
            toMediaSearchRowUi(
                DiscoveredApiModel(
                    id = "fal-ai/multi",
                    name = "Multi",
                    category = "text-to-image",
                    tasks = setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE),
                ),
            )

        assertEquals("Text to image", row.categoryLabel)
        assertEquals("Edit Image", row.capabilityLabel)

        // The chip comes from the category slug, not the first task: the
        // beyond-chip line excludes the slug's task (EDIT_IMAGE), even
        // though TEXT_TO_IMAGE is first in the set.
        val slugDriven =
            toMediaSearchRowUi(
                DiscoveredApiModel(
                    id = "fal-ai/multi-slug",
                    name = "Multi Slug",
                    category = "image-to-image",
                    tasks = setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE),
                ),
            )
        assertEquals("Image editing", slugDriven.categoryLabel)
        assertEquals("Text to Image", slugDriven.capabilityLabel)

        val single =
            toMediaSearchRowUi(
                DiscoveredApiModel(
                    id = "fal-ai/flux",
                    name = "FLUX",
                    category = "text-to-image",
                    tasks = setOf(MediaTask.TEXT_TO_IMAGE),
                ),
            )
        assertEquals("", single.capabilityLabel)
    }

    @Test
    fun `toggleBlockedMessage hides refresh failures and keeps toggle blocks`() {
        assertEquals(null, EnabledModelsBlockedReason.RefreshFailed.toggleBlockedMessage())
        assertEquals(null, (null as EnabledModelsBlockedReason?).toggleBlockedMessage())
        val toggleBlock = "Reassign this model from Chat first, then disable it."
        assertEquals(toggleBlock, EnabledModelsBlockedReason.ToggleBlocked(toggleBlock).toggleBlockedMessage())
        assertEquals(ENABLED_MODELS_REFRESH_FAILED_MESSAGE, EnabledModelsBlockedReason.RefreshFailed.displayText)
    }

    // ENC-1459: the hoisted banner shows toggle blocks only; the header
    // block keeps refresh failures only. The two filters must stay
    // complementary so a block never renders twice or not at all.
    @Test
    fun `refreshFailedMessage hides toggle blocks and keeps refresh failures`() {
        assertEquals(null, EnabledModelsBlockedReason.ToggleBlocked("blocked").refreshFailedMessage())
        assertEquals(null, (null as EnabledModelsBlockedReason?).refreshFailedMessage())
        assertEquals(
            ENABLED_MODELS_REFRESH_FAILED_MESSAGE,
            EnabledModelsBlockedReason.RefreshFailed.refreshFailedMessage(),
        )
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
