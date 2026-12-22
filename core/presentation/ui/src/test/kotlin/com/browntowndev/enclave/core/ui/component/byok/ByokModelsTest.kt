package com.browntowndev.enclave.core.ui.component.byok

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Characterization for [filterDiscoveredModels] and the discovery-state
 * transforms (ENC-1030): pins chat-capability gating, search matching,
 * provider filtering, and the three sort orders exactly as shipped, before
 * the stale ENC-723 `CyclomaticComplexMethod` suppression is removed. The
 * ENC-933 extraction into `modelMatchesDiscovery`/`compareDiscoveredModels`
 * helpers already brought every function under the threshold of 15.
 */
class ByokModelsTest {
    private fun model(
        modelId: String,
        name: String? = null,
        providerName: String? = null,
        isChatCapable: Boolean = true,
        created: Long? = null,
        promptPrice: Double? = null,
        completionPrice: Double? = null,
    ): DiscoveredApiModelUi =
        DiscoveredApiModelUi(
            modelId = modelId,
            name = name,
            providerName = providerName,
            isChatCapable = isChatCapable,
            created = created,
            promptPrice = promptPrice,
            completionPrice = completionPrice,
        )

    private fun ids(models: List<DiscoveredApiModelUi>): List<String> = models.map { it.modelId }

    @Test
    fun requireChatCapability_excludesNonChatCapableModels() {
        val models =
            listOf(
                model("chat-a", name = "chat a"),
                model("image-a", name = "image a", isChatCapable = false),
                model("chat-b", name = "chat b"),
            )

        assertEquals(listOf("chat-a", "chat-b"), ids(filterDiscoveredModels(models, ApiModelDiscoveryUiState())))
        assertEquals(
            listOf("chat-a", "chat-b", "image-a"),
            ids(filterDiscoveredModels(models, ApiModelDiscoveryUiState(), requireChatCapability = false)),
        )
    }

    @Test
    fun blankSearch_matchesEveryChatCapableModel() {
        val models =
            listOf(
                model("b-id", name = "beta"),
                model("a-id", name = "alpha"),
            )

        assertEquals(
            listOf("a-id", "b-id"),
            ids(filterDiscoveredModels(models, ApiModelDiscoveryUiState(searchQuery = "  "))),
        )
    }

    @Test
    fun search_matchesNameCaseInsensitively() {
        val models =
            listOf(
                model("gpt-x", name = "GPT Turbo"),
                model("claude-y", name = "Claude Sonnet"),
            )

        assertEquals(
            listOf("gpt-x"),
            ids(filterDiscoveredModels(models, ApiModelDiscoveryUiState(searchQuery = "turbo"))),
        )
    }

    @Test
    fun search_matchesModelIdWhenNameMisses() {
        val models =
            listOf(
                model("whisper-large-v3", name = "Whisper Large"),
                model("tts-1", name = "Speech One"),
            )

        assertEquals(
            listOf("whisper-large-v3"),
            ids(filterDiscoveredModels(models, ApiModelDiscoveryUiState(searchQuery = "LARGE-V3"))),
        )
    }

    @Test
    fun search_nullName_matchesByModelIdOnly() {
        val models =
            listOf(
                model("embed-english", name = null),
                model("embed-fr", name = null),
            )

        assertEquals(
            listOf("embed-english"),
            ids(filterDiscoveredModels(models, ApiModelDiscoveryUiState(searchQuery = "english"))),
        )
        assertEquals(
            emptyList<String>(),
            ids(filterDiscoveredModels(models, ApiModelDiscoveryUiState(searchQuery = "bert"))),
        )
    }

    @Test
    fun providerFilters_empty_passesEveryProviderIncludingNull() {
        val models =
            listOf(
                model("a-id", name = "alpha", providerName = "OpenAI"),
                model("b-id", name = "beta", providerName = null),
            )

        assertEquals(listOf("a-id", "b-id"), ids(filterDiscoveredModels(models, ApiModelDiscoveryUiState())))
    }

    @Test
    fun providerFilters_nonEmpty_keepsOnlyListedProviders() {
        val models =
            listOf(
                model("a-id", name = "alpha", providerName = "OpenAI"),
                model("b-id", name = "beta", providerName = "Anthropic"),
                model("c-id", name = "gamma", providerName = null),
            )

        assertEquals(
            listOf("a-id"),
            ids(filterDiscoveredModels(models, ApiModelDiscoveryUiState(providerFilters = setOf("OpenAI")))),
        )
    }

    @Test
    fun sortAToZ_ordersByNameIgnoringCaseWithModelIdFallback() {
        val models =
            listOf(
                model("zebra-id", name = null),
                model("banana-id", name = "banana"),
                model("apple-id", name = "Apple"),
            )

        assertEquals(
            listOf("apple-id", "banana-id", "zebra-id"),
            ids(filterDiscoveredModels(models, ApiModelDiscoveryUiState())),
        )
    }

    @Test
    fun sortNewest_ordersByCreatedDescendingWithNullAsZero() {
        val models =
            listOf(
                model("old-id", name = "old", created = 100L),
                model("undated-id", name = "undated", created = null),
                model("new-id", name = "new", created = 300L),
                model("mid-id", name = "mid", created = 200L),
            )

        assertEquals(
            listOf("new-id", "mid-id", "old-id", "undated-id"),
            ids(
                filterDiscoveredModels(
                    models,
                    ApiModelDiscoveryUiState(sortOption = ModelSortOption.NEWEST),
                ),
            ),
        )
    }

    @Test
    fun sortNewest_equalCreated_breaksTieByName() {
        val models =
            listOf(
                model("b-id", name = "beta", created = 100L),
                model("a-id", name = "alpha", created = 100L),
            )

        assertEquals(
            listOf("a-id", "b-id"),
            ids(
                filterDiscoveredModels(
                    models,
                    ApiModelDiscoveryUiState(sortOption = ModelSortOption.NEWEST),
                ),
            ),
        )
    }

    @Test
    fun sortPrice_pricedFirstAscendingByPromptPlusCompletionSum() {
        val models =
            listOf(
                model("free-id", name = "free"),
                model("sum3-id", name = "sum three", promptPrice = 1.0, completionPrice = 2.0),
                model("sum05-id", name = "sum half", promptPrice = 0.5),
                model("sum1-id", name = "sum one", completionPrice = 1.0),
            )

        assertEquals(
            listOf("sum05-id", "sum1-id", "sum3-id", "free-id"),
            ids(
                filterDiscoveredModels(
                    models,
                    ApiModelDiscoveryUiState(sortOption = ModelSortOption.PRICE_LOW_TO_HIGH),
                ),
            ),
        )
    }

    @Test
    fun sortPrice_equalSumsAndUnpriced_breakTieByName() {
        val models =
            listOf(
                model("zeta-id", name = "zeta", promptPrice = 1.0),
                model("alpha-id", name = "alpha", completionPrice = 1.0),
                model("omega-id", name = "omega"),
                model("delta-id", name = "delta"),
            )

        assertEquals(
            listOf("alpha-id", "zeta-id", "delta-id", "omega-id"),
            ids(
                filterDiscoveredModels(
                    models,
                    ApiModelDiscoveryUiState(sortOption = ModelSortOption.PRICE_LOW_TO_HIGH),
                ),
            ),
        )
    }

    @Test
    fun combinedChatSearchProviderAndSort_applyInOnePass() {
        val models =
            listOf(
                model("gpt-b", name = "GPT Beta", providerName = "OpenAI", created = 100L),
                model("gpt-a", name = "GPT Alpha", providerName = "OpenAI", created = 200L),
                model("gpt-c", name = "GPT Gamma", providerName = "Anthropic", created = 300L),
                model("img-a", name = "GPT Image", providerName = "OpenAI", isChatCapable = false, created = 400L),
            )
        val discovery =
            ApiModelDiscoveryUiState(
                searchQuery = "gpt",
                providerFilters = setOf("OpenAI"),
                sortOption = ModelSortOption.NEWEST,
            )

        assertEquals(listOf("gpt-a", "gpt-b"), ids(filterDiscoveredModels(models, discovery)))
    }

    @Test
    fun withSearchQuery_recomputesFilteredModels() {
        val state =
            ApiModelDiscoveryUiState(
                models =
                    listOf(
                        model("a-id", name = "alpha"),
                        model("b-id", name = "beta"),
                    ),
            ).withSearchQuery("alp")

        assertEquals("alp", state.searchQuery)
        assertEquals(listOf("a-id"), ids(state.filteredModels))
    }

    @Test
    fun withProviderFilterToggled_addsThenRemovesAndRefilters() {
        val base =
            ApiModelDiscoveryUiState(
                models =
                    listOf(
                        model("a-id", name = "alpha", providerName = "OpenAI"),
                        model("b-id", name = "beta", providerName = "Anthropic"),
                    ),
            )

        val added = base.withProviderFilterToggled("OpenAI")
        assertEquals(setOf("OpenAI"), added.providerFilters)
        assertEquals(listOf("a-id"), ids(added.filteredModels))

        val removed = added.withProviderFilterToggled("OpenAI")
        assertEquals(emptySet<String>(), removed.providerFilters)
        assertEquals(listOf("a-id", "b-id"), ids(removed.filteredModels))
    }

    @Test
    fun withClearedProviderFilters_restoresEveryProvider() {
        val state =
            ApiModelDiscoveryUiState(
                models =
                    listOf(
                        model("a-id", name = "alpha", providerName = "OpenAI"),
                        model("b-id", name = "beta", providerName = "Anthropic"),
                    ),
                providerFilters = setOf("OpenAI"),
            ).withClearedProviderFilters()

        assertEquals(emptySet<String>(), state.providerFilters)
        assertEquals(listOf("a-id", "b-id"), ids(state.filteredModels))
    }

    @Test
    fun withSortOption_reordersFilteredModels() {
        val state =
            ApiModelDiscoveryUiState(
                models =
                    listOf(
                        model("old-id", name = "old", created = 100L),
                        model("new-id", name = "new", created = 300L),
                    ),
            ).withSortOption(ModelSortOption.NEWEST)

        assertEquals(ModelSortOption.NEWEST, state.sortOption)
        assertEquals(listOf("new-id", "old-id"), ids(state.filteredModels))
    }
}
