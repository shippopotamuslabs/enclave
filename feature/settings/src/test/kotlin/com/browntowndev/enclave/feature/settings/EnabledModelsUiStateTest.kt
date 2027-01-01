package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.config.ProvidedMediaCatalogLoadState
import com.browntowndev.enclave.domain.model.config.ProvidedMediaEnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EnabledModelsUiStateTest {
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

    private val defaultEnabledIds = catalog.map { it.modelId }.toSet()

    @Test
    fun `unseeded allowlist enables the full catalog`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(3, state.enabledCount)
        assertEquals(3, state.totalCount)
        assertTrue(state.cloud.models.all { it.isEnabled })
    }

    @Test
    fun `seeded empty allowlist enables nothing`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(enabledModelIds = emptySet(), isSeeded = true),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(0, state.enabledCount)
        assertTrue(state.cloud.models.none { it.isEnabled })
    }

    @Test
    fun `search matches display name id and lab`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(searchQuery = "GEMINI"),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(listOf("google/gemini-3-flash-preview"), state.cloud.models.map { it.id })
    }

    @Test
    fun `lab filter keeps only the selected lab prefix`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(selectedLabs = setOf("openai")),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(listOf("openai/gpt-5"), state.cloud.models.map { it.id })
        assertEquals(listOf("deepseek", "google", "openai"), state.labs)
        assertEquals(setOf("openai"), state.selectedLabs)
    }

    @Test
    fun `lab filter keeps rows from multiple selected labs`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(selectedLabs = setOf("openai", "google")),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(
            setOf("openai/gpt-5", "google/gemini-3-flash-preview"),
            state.cloud.models.map { it.id }.toSet(),
        )
        assertEquals(setOf("openai", "google"), state.selectedLabs)
        // Headline counts stay unfiltered.
        assertEquals(3, state.totalCount)
    }

    @Test
    fun `explicit empty lab set hides all provided rows`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(selectedLabs = emptySet()),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertTrue(state.cloud.models.isEmpty())
        assertEquals(emptySet<String>(), state.selectedLabs)
        assertEquals(3, state.totalCount)
    }

    @Test
    fun `null lab selection means all providers`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(selectedLabs = null),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(3, state.cloud.models.size)
        assertEquals(setOf("deepseek", "google", "openai"), state.selectedLabs)
    }

    @Test
    fun `sort by price orders cheapest first`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(sortOption = EnabledModelsSortOptionUi.PRICE_ASCENDING),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals("deepseek/deepseek-chat-v3.1", state.cloud.models.first().id)
        assertEquals("openai/gpt-5", state.cloud.models.last().id)
    }

    @Test
    fun `sort by context orders largest first`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient =
                    EnabledModelsTransientState(sortOption = EnabledModelsSortOptionUi.CONTEXT_DESCENDING),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals("google/gemini-3-flash-preview", state.cloud.models.first().id)
    }

    @Test
    fun `rows carry price context and capability labels`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        val gpt5 = state.cloud.models.single { it.id == "openai/gpt-5" }
        assertEquals("$1.25 in / $10.00 out per 1M tokens", gpt5.priceLabel)
        assertEquals("400,000 context", gpt5.contextLabel)
        assertEquals("Vision · Reasoning", gpt5.capabilityLabel)
        assertEquals("openai", gpt5.lab)

        val deepseek = state.cloud.models.single { it.id == "deepseek/deepseek-chat-v3.1" }
        assertEquals("Reasoning", deepseek.capabilityLabel)
    }

    @Test
    fun `zero price model row has empty price label`() {
        val zeroPriced =
            listOf(
                ProvidedRosterModel(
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
                defaultEnabledIds = zeroPriced.map { it.modelId }.toSet(),
            )

        assertEquals("", state.cloud.models.single().priceLabel)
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
                            modelType = ModelType.DEFAULT,
                            source = ModelSource.PROVIDED,
                            providedModelId = "openai/gpt-5",
                        ),
                    ),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(listOf("Default"), state.cloud.models.single { it.id == "openai/gpt-5" }.assignedSlotLabels)
        assertTrue(state.cloud.models.single { it.id == "deepseek/deepseek-chat-v3.1" }.assignedSlotLabels.isEmpty())
    }

    // ENC-1461: an assigned + enabled row renders its switch disabled so the
    // user cannot tap-and-snapback; assigned + disabled stays toggleable.
    @Test
    fun `cloud assigned enabled row has disabled toggle and unassigned does not`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels =
                    listOf(
                        DefaultModelAssignment(
                            modelType = ModelType.DEFAULT,
                            source = ModelSource.PROVIDED,
                            providedModelId = "openai/gpt-5",
                        ),
                    ),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertTrue(state.cloud.models.single { it.id == "openai/gpt-5" }.isToggleDisabled)
        assertFalse(state.cloud.models.single { it.id == "deepseek/deepseek-chat-v3.1" }.isToggleDisabled)
    }

    @Test
    fun `cloud assigned disabled row keeps enabled toggle`() {
        val state =
            buildEnabledModelsUiState(
                enabledState =
                    EnabledModelsState(
                        enabledModelIds = setOf("deepseek/deepseek-chat-v3.1"),
                        isSeeded = true,
                    ),
                transient = EnabledModelsTransientState(),
                defaultModels =
                    listOf(
                        DefaultModelAssignment(
                            modelType = ModelType.DEFAULT,
                            source = ModelSource.PROVIDED,
                            providedModelId = "openai/gpt-5",
                        ),
                    ),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        val assigned = state.cloud.models.single { it.id == "openai/gpt-5" }
        assertFalse(assigned.isEnabled)
        assertFalse(assigned.isToggleDisabled)
    }

    @Test
    fun `byok assigned enabled row has disabled toggle and assigned disabled does not`() {
        val assignments =
            listOf(
                DefaultModelAssignment.fromTarget(
                    ModelType.DEFAULT,
                    DefaultModelTarget.Api(ApiModelConfigurationId("cfg-or-1")),
                ),
            )
        val enabledState =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = assignments,
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
            )
        assertTrue(enabledState.byok.models.single { it.id == "cfg-or-1" }.isToggleDisabled)
        assertFalse(enabledState.byok.models.single { it.id == "cfg-or-2" }.isToggleDisabled)

        val disabledState =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = assignments,
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokState =
                    com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState(
                        enabledConfigIds = setOf("cfg-or-2"),
                        isSeeded = true,
                    ),
                byokCatalog = byokCatalog,
            )
        val assigned = disabledState.byok.models.single { it.id == "cfg-or-1" }
        assertFalse(assigned.isEnabled)
        assertFalse(assigned.isToggleDisabled)
    }

    @Test
    fun `local assigned enabled row has disabled toggle and assigned disabled does not`() {
        val assignments =
            listOf(
                DefaultModelAssignment(
                    modelType = ModelType.DEFAULT,
                    source = null,
                    localConfigId =
                        com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId("loc-1"),
                ),
            )
        val enabledState =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = assignments,
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                localState =
                    com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState(
                        enabledConfigIds = setOf("loc-1"),
                        isSeeded = true,
                    ),
                localCatalog = localCatalogEntries,
            )
        assertTrue(enabledState.local.models.single { it.id == "loc-1" }.isToggleDisabled)
        assertFalse(enabledState.local.models.single { it.id == "loc-2" }.isToggleDisabled)

        val disabledState =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = assignments,
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                localState =
                    com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState(
                        enabledConfigIds = setOf("loc-2"),
                        isSeeded = true,
                    ),
                localCatalog = localCatalogEntries,
            )
        val assigned = disabledState.local.models.single { it.id == "loc-1" }
        assertFalse(assigned.isEnabled)
        assertFalse(assigned.isToggleDisabled)
    }

    @Test
    fun `media rows never have a disabled toggle`() {
        val mediaState =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(isSeeded = true),
                transient = EnabledModelsTransientState(sourceTab = EnabledModelsSourceTabUi.MEDIA),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                mediaState =
                    ProvidedMediaEnabledModelsState(
                        enabledModelIds = setOf("fal-ai/flux-2-pro"),
                        isSeeded = true,
                    ),
                mediaCatalogState =
                    ProvidedMediaCatalogLoadState.Loaded(
                        listOf(
                            DiscoveredApiModel(
                                id = "fal-ai/flux-2-pro",
                                name = "FLUX.2 Pro",
                                category = "text-to-image",
                                tasks = setOf(MediaTask.TEXT_TO_IMAGE),
                            ),
                        ),
                    ),
            )

        val row = mediaState.media.rows.models.single()
        assertTrue(row.isEnabled)
        assertFalse(row.isToggleDisabled)
        assertFalse(toMediaSearchRowUi(DiscoveredApiModel(id = "fal-ai/x", tasks = setOf(MediaTask.TEXT_TO_IMAGE))).isToggleDisabled)
    }

    @Test
    fun `seeded allowlist keeps unseen live catalog models disabled`() {
        // ENC-1043: the catalog grows by one live-only model; a store
        // seeded with the previous default set must not auto-enable it.
        val grownCatalog =
            catalog +
                ProvidedRosterModel(
                    modelId = "acme/new-model",
                    displayName = "Acme: New Model",
                    isMultimodal = false,
                    contextLength = 128000,
                    promptUsdPerMillion = 0.5,
                    completionUsdPerMillion = 2.0,
                    supportsReasoning = false,
                )
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(enabledModelIds = defaultEnabledIds, isSeeded = true),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = grownCatalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(4, state.totalCount)
        assertEquals(3, state.enabledCount)
        assertTrue(!state.cloud.models.single { it.id == "acme/new-model" }.isEnabled)
    }

    @Test
    fun `unseeded allowlist intersects defaults with the grown live catalog`() {
        // ENC-1043: unseeded stores fall back to the RC default set, so
        // a live-only model outside that set starts disabled while the
        // default models stay enabled.
        val grownCatalog =
            catalog +
                ProvidedRosterModel(
                    modelId = "acme/new-model",
                    displayName = "Acme: New Model",
                    isMultimodal = false,
                    contextLength = 128000,
                    promptUsdPerMillion = 0.5,
                    completionUsdPerMillion = 2.0,
                    supportsReasoning = false,
                )
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = grownCatalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(4, state.totalCount)
        assertEquals(3, state.enabledCount)
        assertTrue(!state.cloud.models.single { it.id == "acme/new-model" }.isEnabled)
        assertTrue(state.cloud.models.filter { it.id != "acme/new-model" }.all { it.isEnabled })
    }

    @Test
    fun `byok unseeded enables every entry and seeded membership wins`() {
        val byokCatalog =
            listOf(
                ByokEnabledModelCatalogEntry("cfg-or-1", "One", "openai/gpt-5", isMultimodal = true),
                ByokEnabledModelCatalogEntry("cfg-or-2", "Two", "anthropic/claude-sonnet-4.5", isMultimodal = false),
            )

        val unseeded =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
            )
        assertEquals(2, unseeded.byok.enabledCount)
        assertEquals("Vision", unseeded.byok.models.single { it.id == "cfg-or-1" }.capabilityLabel)

        val seeded =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokState =
                    com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState(
                        enabledConfigIds = setOf("cfg-or-2"),
                        isSeeded = true,
                    ),
                byokCatalog = byokCatalog,
            )
        assertEquals(1, seeded.byok.enabledCount)
        assertEquals(2, seeded.byok.totalCount)
        assertTrue(!seeded.byok.models.single { it.id == "cfg-or-1" }.isEnabled)
    }

    @Test
    fun `local rows carry assigned slot labels and seeded membership`() {
        val localCatalog =
            listOf(
                LocalEnabledModelCatalogEntry("loc-1", "Default", "Qwen 3 8B"),
                LocalEnabledModelCatalogEntry("loc-2", "Creative", "Qwen 3 8B"),
            )
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels =
                    listOf(
                        DefaultModelAssignment(
                            modelType = ModelType.DEFAULT,
                            source = null,
                            localConfigId =
                                com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId("loc-1"),
                        ),
                    ),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                localState =
                    com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState(
                        enabledConfigIds = setOf("loc-1"),
                        isSeeded = true,
                    ),
                localCatalog = localCatalog,
            )

        assertEquals(listOf("Default"), state.local.models.single { it.id == "loc-1" }.assignedSlotLabels)
        assertEquals(1, state.local.enabledCount)
        assertEquals(2, state.local.totalCount)
        assertTrue(!state.local.models.single { it.id == "loc-2" }.isEnabled)
    }

    private val byokCatalog =
        listOf(
            ByokEnabledModelCatalogEntry(
                configId = "cfg-or-2",
                displayName = "Zebra",
                modelId = "anthropic/claude-sonnet-4.5",
                isMultimodal = false,
                promptUsdPerMillion = 3.0,
                completionUsdPerMillion = 15.0,
                contextLength = 200000,
            ),
            ByokEnabledModelCatalogEntry(
                configId = "cfg-or-1",
                displayName = "Alpha",
                modelId = "openai/gpt-5",
                isMultimodal = true,
                promptUsdPerMillion = 1.0,
                completionUsdPerMillion = 2.0,
                contextLength = 400000,
            ),
        )

    private val localCatalogEntries =
        listOf(
            LocalEnabledModelCatalogEntry("loc-2", "Creative", "Qwen 3 8B", contextLength = 32768),
            LocalEnabledModelCatalogEntry("loc-1", "Default", "Llama 3 8B", contextLength = 131072),
        )

    @Test
    fun `search filters BYOK rows by model id and display name`() {
        val byModelId =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(searchQuery = "anthropic/claude"),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
            )
        assertEquals(listOf("cfg-or-2"), byokCatalogIds(byModelId))

        val byName =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(searchQuery = "ALPHA"),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
            )
        assertEquals(listOf("cfg-or-1"), byokCatalogIds(byName))
    }

    @Test
    fun `search filters local rows by asset name and display name`() {
        val byAsset =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(searchQuery = "qwen"),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                localCatalog = localCatalogEntries,
            )
        assertEquals(listOf("loc-2"), byAsset.local.models.map { it.id })

        val byName =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(searchQuery = "default"),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                localCatalog = localCatalogEntries,
            )
        assertEquals(listOf("loc-1"), byName.local.models.map { it.id })
    }

    @Test
    fun `sort by name applies to BYOK and local rows`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(sortOption = EnabledModelsSortOptionUi.NAME_ASCENDING),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
                localCatalog = localCatalogEntries,
            )

        assertEquals(listOf("cfg-or-1", "cfg-or-2"), state.byok.models.map { it.id })
        assertEquals(listOf("loc-2", "loc-1"), state.local.models.map { it.id })
    }

    @Test
    fun `sort by price and context apply to BYOK rows and context applies to local rows`() {
        val byPrice =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(sortOption = EnabledModelsSortOptionUi.PRICE_ASCENDING),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
            )
        assertEquals(listOf("cfg-or-1", "cfg-or-2"), byPrice.byok.models.map { it.id })

        val byContext =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient =
                    EnabledModelsTransientState(sortOption = EnabledModelsSortOptionUi.CONTEXT_DESCENDING),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
                localCatalog = localCatalogEntries,
            )
        assertEquals(listOf("cfg-or-1", "cfg-or-2"), byContext.byok.models.map { it.id })
        assertEquals(listOf("loc-1", "loc-2"), byContext.local.models.map { it.id })
    }

    @Test
    fun `no-match search leaves all three lists empty and counts stay unfiltered`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(searchQuery = "zzzz-no-match"),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
                localCatalog = localCatalogEntries,
            )

        assertTrue(state.cloud.models.isEmpty())
        assertTrue(state.byok.models.isEmpty())
        assertTrue(state.local.models.isEmpty())
        // Headline totals span all three subsections, unfiltered.
        assertEquals(7, state.totalCount)
        assertEquals(7, state.enabledCount)
        assertEquals(2, state.byok.totalCount)
        assertEquals(2, state.local.totalCount)
    }

    @Test
    fun `search matching only a BYOK row leaves Provided empty but BYOK present`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(searchQuery = "zebra"),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
                localCatalog = localCatalogEntries,
            )

        assertTrue(state.cloud.models.isEmpty())
        assertEquals(listOf("cfg-or-2"), state.byok.models.map { it.id })
        assertTrue(state.local.models.isEmpty())
    }

    @Test
    fun `lab filter stays Provided-scoped and keeps BYOK and local rows`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(selectedLabs = setOf("openai")),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
                localCatalog = localCatalogEntries,
            )

        assertEquals(listOf("openai/gpt-5"), state.cloud.models.map { it.id })
        assertEquals(2, state.byok.models.size)
        assertEquals(2, state.local.models.size)
    }

    @Test
    fun `headline counts equal the sum across Provided BYOK and Local rows`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokState =
                    com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState(
                        enabledConfigIds = setOf("cfg-or-1"),
                        isSeeded = true,
                    ),
                byokCatalog = byokCatalog,
                localState =
                    com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState(
                        enabledConfigIds = setOf("loc-1"),
                        isSeeded = true,
                    ),
                localCatalog = localCatalogEntries,
            )

        assertEquals(3, state.cloud.models.count { it.isEnabled })
        assertEquals(1, state.byok.enabledCount)
        assertEquals(1, state.local.enabledCount)
        assertEquals(5, state.enabledCount)
        assertEquals(
            state.cloud.models.size + state.byok.totalCount + state.local.totalCount,
            state.totalCount,
        )
        assertEquals(7, state.totalCount)
    }

    @Test
    fun `BYOK and local rows carry price and context labels when data present`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
                localCatalog = localCatalogEntries,
            )

        val alpha = state.byok.models.single { it.id == "cfg-or-1" }
        assertEquals("$1.00 in / $2.00 out per 1M tokens", alpha.priceLabel)
        assertEquals("400,000 context", alpha.contextLabel)

        val local = state.local.models.single { it.id == "loc-1" }
        assertEquals("", local.priceLabel)
        assertEquals("131,072 context", local.contextLabel)
    }

    @Test
    fun `BYOK and local rows keep empty labels when price and context absent`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog =
                    listOf(
                        ByokEnabledModelCatalogEntry("cfg-x", "X", "openai/gpt-5", isMultimodal = false),
                    ),
                localCatalog =
                    listOf(
                        LocalEnabledModelCatalogEntry("loc-x", "X", "Qwen 3 8B"),
                    ),
            )

        assertEquals("", state.byok.models.single().priceLabel)
        assertEquals("", state.byok.models.single().contextLabel)
        assertEquals("", state.local.models.single().contextLabel)
    }

    private fun byokCatalogIds(state: EnabledModelsUiState): List<String> = state.byok.models.map { it.id }

    @Test
    fun `partner line is the verbatim catalog line`() {
        assertEquals("Runs on partner infrastructure via OpenRouter", ENABLED_MODELS_PARTNER_LINE)
    }

    @Test
    fun `catalogStatus maps each load state and propagates builtAtMillis`() {
        val loading =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = emptyList(),
                defaultEnabledIds = emptySet(),
                catalogState = com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState.Loading,
            )
        assertEquals(EnabledModelsCatalogStatusUi.LOADING, loading.catalogStatus)
        assertEquals(null, loading.builtAtMillis)

        val signedOut =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = emptyList(),
                defaultEnabledIds = emptySet(),
                catalogState = com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState.SignedOut,
            )
        assertEquals(EnabledModelsCatalogStatusUi.SIGNED_OUT, signedOut.catalogStatus)

        val failed =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = emptyList(),
                defaultEnabledIds = emptySet(),
                catalogState =
                    com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState.Failed(
                        reason = com.browntowndev.enclave.domain.model.config.ProvidedCatalogFailureReason.HTTP_ERROR,
                        httpStatus = 502,
                    ),
            )
        assertEquals(EnabledModelsCatalogStatusUi.FAILED, failed.catalogStatus)
        assertEquals(null, failed.builtAtMillis)

        val loaded =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                catalogState =
                    com.browntowndev.enclave.domain.model.config.ProvidedCatalogLoadState.Loaded(
                        models = catalog,
                        builtAtMillis = 1_700_000_000_000L,
                    ),
            )
        assertEquals(EnabledModelsCatalogStatusUi.LOADED, loaded.catalogStatus)
        assertEquals(1_700_000_000_000L, loaded.builtAtMillis)
    }

    @Test
    fun `allProvidersDown flows from roster model to provided row only`() {
        val downCatalog =
            catalog.mapIndexed { index, model ->
                if (index == 0) model.copy(allProvidersDown = true) else model
            }
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = downCatalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertTrue(state.cloud.models.first { it.id == "openai/gpt-5" }.allProvidersDown)
        assertTrue(state.cloud.models.filter { it.id != "openai/gpt-5" }.none { it.allProvidersDown })
    }

    @Test
    fun `requiresDataCollection flows from roster model to provided row only`() {
        val flaggedCatalog =
            catalog.mapIndexed { index, model ->
                if (index == 0) model.copy(requiresDataCollection = true) else model
            }
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(),
                defaultModels = emptyList(),
                catalog = flaggedCatalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertTrue(state.cloud.models.first { it.id == "openai/gpt-5" }.requiresDataCollection)
        assertTrue(state.cloud.models.filter { it.id != "openai/gpt-5" }.none { it.requiresDataCollection })
    }

    private fun endpoint(providerSlug: String = "openai") =
        com.browntowndev.enclave.domain.model.config.OpenRouterModelEndpoint(
            providerName = providerSlug,
            providerSlug = providerSlug,
            contextLength = 400000,
            promptPriceUsdPerMillion = 1.25,
            completionPriceUsdPerMillion = 10.0,
            quantization = "unknown",
            isOperational = true,
            uptime1d = null,
            latency30m = null,
            throughput30m = null,
        )

    private val availabilityCatalog =
        listOf(
            catalog[0].copy(endpoints = listOf(endpoint())), // usable
            catalog[1].copy(), // zero endpoints
            catalog[2].copy(endpoints = listOf(endpoint("google")), allProvidersDown = true), // all down
        )

    @Test
    fun `available only hides zero-endpoint and all-down models`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(availableOnly = true),
                defaultModels = emptyList(),
                catalog = availabilityCatalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(listOf("openai/gpt-5"), state.cloud.models.map { it.id })
        assertTrue(state.availableOnly)
    }

    @Test
    fun `available only off keeps every model`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(availableOnly = false),
                defaultModels = emptyList(),
                catalog = availabilityCatalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(3, state.cloud.models.size)
    }

    @Test
    fun `available only composes with lab and search and leaves headline counts unfiltered`() {
        val byLab =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(selectedLabs = setOf("deepseek"), availableOnly = true),
                defaultModels = emptyList(),
                catalog = availabilityCatalog,
                defaultEnabledIds = defaultEnabledIds,
            )
        assertTrue(byLab.cloud.models.isEmpty())

        val bySearch =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(searchQuery = "gemini", availableOnly = true),
                defaultModels = emptyList(),
                catalog = availabilityCatalog,
                defaultEnabledIds = defaultEnabledIds,
            )
        assertTrue(bySearch.cloud.models.isEmpty())

        // Headline totals stay unfiltered (ENC-1075).
        assertEquals(3, byLab.totalCount)
        assertEquals(3, byLab.enabledCount)
    }

    @Test
    fun `available only does not hide BYOK or local rows`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(availableOnly = true),
                defaultModels = emptyList(),
                catalog = availabilityCatalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
                localCatalog = localCatalogEntries,
            )

        assertEquals(listOf("openai/gpt-5"), state.cloud.models.map { it.id })
        assertEquals(2, state.byok.models.size)
        assertEquals(2, state.local.models.size)
        assertEquals(7, state.totalCount)
    }

    @Test
    fun `enabled only hides disabled models in every subsection`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                transient = EnabledModelsTransientState(enabledOnly = true),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokState =
                    com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState(
                        enabledConfigIds = setOf("cfg-or-1"),
                        isSeeded = true,
                    ),
                byokCatalog = byokCatalog,
                localState =
                    com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState(
                        enabledConfigIds = setOf("loc-1"),
                        isSeeded = true,
                    ),
                localCatalog = localCatalogEntries,
            )

        assertEquals(listOf("openai/gpt-5"), state.cloud.models.map { it.id })
        assertEquals(listOf("cfg-or-1"), state.byok.models.map { it.id })
        assertEquals(listOf("loc-1"), state.local.models.map { it.id })
        assertTrue(state.enabledOnly)
        // Headline counts stay unfiltered (ENC-1159).
        assertEquals(3, state.enabledCount)
        assertEquals(7, state.totalCount)
    }

    @Test
    fun `enabled only off keeps every model`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                transient = EnabledModelsTransientState(enabledOnly = false),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
                localCatalog = localCatalogEntries,
            )

        assertEquals(3, state.cloud.models.size)
        assertEquals(2, state.byok.models.size)
        assertEquals(2, state.local.models.size)
    }

    @Test
    fun `enabled only composes with search sort and source tab`() {
        val seeded = EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true)
        val bySearch =
            buildEnabledModelsUiState(
                enabledState = seeded,
                transient = EnabledModelsTransientState(searchQuery = "gemini", enabledOnly = true),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )
        assertTrue(bySearch.cloud.models.isEmpty())

        val bySort =
            buildEnabledModelsUiState(
                enabledState =
                    EnabledModelsState(
                        enabledModelIds = setOf("openai/gpt-5", "google/gemini-3-flash-preview"),
                        isSeeded = true,
                    ),
                transient =
                    EnabledModelsTransientState(
                        enabledOnly = true,
                        sortOption = EnabledModelsSortOptionUi.PRICE_DESCENDING,
                    ),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )
        assertEquals(
            listOf("openai/gpt-5", "google/gemini-3-flash-preview"),
            bySort.cloud.models.map { it.id },
        )

        val bySourceTab =
            buildEnabledModelsUiState(
                enabledState = seeded,
                transient =
                    EnabledModelsTransientState(
                        enabledOnly = true,
                        sourceTab = EnabledModelsSourceTabUi.BYOK,
                    ),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokState =
                    com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState(
                        enabledConfigIds = setOf("cfg-or-1"),
                        isSeeded = true,
                    ),
                byokCatalog = byokCatalog,
            )
        assertEquals(EnabledModelsSourceTabUi.BYOK, bySourceTab.sourceTab)
        assertEquals(listOf("openai/gpt-5"), bySourceTab.cloud.models.map { it.id })
        assertEquals(listOf("cfg-or-1"), bySourceTab.byok.models.map { it.id })
    }

    @Test
    fun `sort directions apply per field`() {
        fun sortedIds(option: EnabledModelsSortOptionUi): List<String> =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(sortOption = option),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            ).cloud.models.map { it.id }

        // NAME descending reverses alphabetical order.
        assertEquals("openai/gpt-5", sortedIds(EnabledModelsSortOptionUi.NAME_DESCENDING).first())
        // PRICE descending puts the priciest first.
        assertEquals("openai/gpt-5", sortedIds(EnabledModelsSortOptionUi.PRICE_DESCENDING).first())
        assertEquals("deepseek/deepseek-chat-v3.1", sortedIds(EnabledModelsSortOptionUi.PRICE_ASCENDING).first())
        // CONTEXT ascending puts the smallest first; descending the largest.
        assertEquals("deepseek/deepseek-chat-v3.1", sortedIds(EnabledModelsSortOptionUi.CONTEXT_ASCENDING).first())
        assertEquals("google/gemini-3-flash-preview", sortedIds(EnabledModelsSortOptionUi.CONTEXT_DESCENDING).first())
    }

    @Test
    fun `stale labs are pruned from the effective set`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(selectedLabs = setOf("acme-gone", "openai")),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(setOf("openai"), state.selectedLabs)
        assertEquals(listOf("openai/gpt-5"), state.cloud.models.map { it.id })
    }

    @Test
    fun `only stale labs yield an empty effective set`() {
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(),
                transient = EnabledModelsTransientState(selectedLabs = setOf("acme-gone")),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
            )

        assertEquals(emptySet<String>(), state.selectedLabs)
        assertTrue(state.cloud.models.isEmpty())
    }

    @Test
    fun `empty text counts active filters`() {
        assertEquals(
            "No models available.",
            enabledModelsEmptyText(EnabledModelsUiState()),
        )
        assertEquals(
            "No models match your search.",
            enabledModelsEmptyText(EnabledModelsUiState(searchQuery = "gpt")),
        )
        assertEquals(
            "No available models. Turn off Available only to see every model.",
            enabledModelsEmptyText(EnabledModelsUiState(availableOnly = true)),
        )
        assertEquals(
            "No enabled models. Turn off Enabled only to see every model.",
            enabledModelsEmptyText(EnabledModelsUiState(enabledOnly = true)),
        )
        assertEquals(
            "No models match your filters.",
            enabledModelsEmptyText(EnabledModelsUiState(enabledOnly = true, availableOnly = true)),
        )
        assertEquals(
            "No models from openai.",
            enabledModelsEmptyText(EnabledModelsUiState(selectedLabs = setOf("openai"))),
        )
        assertEquals(
            "No models match your filters.",
            enabledModelsEmptyText(
                EnabledModelsUiState(searchQuery = "gpt", availableOnly = true),
            ),
        )
        assertEquals(
            "No models match your filters.",
            enabledModelsEmptyText(
                EnabledModelsUiState(searchQuery = "gpt", availableOnly = true, selectedLabs = setOf("openai")),
            ),
        )
    }

    @Test
    fun `last fetched formats builtAtMillis in US locale`() {
        assertEquals(
            "Last fetched Nov 14, 2023, 10:13 PM",
            formatEnabledModelsLastFetched(1_700_000_000_000L, java.time.ZoneId.of("UTC")),
        )
    }

    @Test
    fun `source tab defaults to enclave cloud and preserves selected tab with provided counts`() {
        val byokCatalog =
            listOf(
                ByokEnabledModelCatalogEntry(
                    configId = "cfg-1",
                    displayName = "My GPT",
                    modelId = "openai/gpt-5",
                    isMultimodal = true,
                ),
            )
        val state =
            buildEnabledModelsUiState(
                enabledState = EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                transient = EnabledModelsTransientState(sourceTab = EnabledModelsSourceTabUi.BYOK),
                defaultModels = emptyList(),
                catalog = catalog,
                defaultEnabledIds = defaultEnabledIds,
                byokCatalog = byokCatalog,
            )

        assertEquals(EnabledModelsSourceTabUi.BYOK, state.sourceTab)
        assertEquals(1, state.cloud.enabledCount)
        assertEquals(3, state.cloud.totalCount)
        assertEquals(1, state.byok.enabledCount)
        assertEquals(1, state.byok.totalCount)
        assertEquals(2, state.enabledCount)
        assertEquals(4, state.totalCount)
    }
    private val mediaCatalog =
        listOf(
            DiscoveredApiModel(
                id = "fal-ai/flux/schnell",
                name = "Flux Schnell",
                tasks = setOf(MediaTask.TEXT_TO_IMAGE),
            ),
            DiscoveredApiModel(
                id = "fal-ai/flux/dev",
                name = "Flux Dev",
                tasks = setOf(MediaTask.TEXT_TO_IMAGE, MediaTask.EDIT_IMAGE),
            ),
        )

    private fun mediaStateOf(
        transient: EnabledModelsTransientState = EnabledModelsTransientState(sourceTab = EnabledModelsSourceTabUi.MEDIA),
        mediaState: ProvidedMediaEnabledModelsState = ProvidedMediaEnabledModelsState(),
        mediaCatalogState: ProvidedMediaCatalogLoadState =
            ProvidedMediaCatalogLoadState.Loaded(mediaCatalog),
    ): EnabledModelsUiState =
        buildEnabledModelsUiState(
            enabledState = EnabledModelsState(),
            transient = transient,
            defaultModels = emptyList(),
            catalog = catalog,
            defaultEnabledIds = defaultEnabledIds,
            mediaState = mediaState,
            mediaCatalogState = mediaCatalogState,
        )

    @Test
    fun `media rows count seeded state and map task labels`() {
        val state =
            mediaStateOf(
                mediaState =
                    ProvidedMediaEnabledModelsState(
                        enabledModelIds = setOf("fal-ai/flux/dev"),
                        isSeeded = true,
                    ),
            )

        assertEquals(EnabledModelsCatalogStatusUi.LOADED, state.media.catalogStatus)
        assertEquals(1, state.media.rows.enabledCount)
        assertEquals(2, state.media.rows.totalCount)
        assertEquals(listOf("fal-ai/flux/dev", "fal-ai/flux/schnell"), state.media.rows.models.map { it.id })
        // Only the beyond-chip task rides the capability line (ENC-1331 F5).
        assertEquals(
            "Edit Image",
            state.media.rows.models.single { it.id == "fal-ai/flux/dev" }.capabilityLabel,
        )
        // Headline counts include media rows (ENC-1158).
        assertEquals(state.enabledCount, state.cloud.enabledCount + 1)
    }

    @Test
    fun `media search and enabled-only compose with seeded state`() {
        val seeded =
            ProvidedMediaEnabledModelsState(
                enabledModelIds = setOf("fal-ai/flux/dev"),
                isSeeded = true,
            )
        val searched =
            mediaStateOf(
                transient =
                    EnabledModelsTransientState(
                        sourceTab = EnabledModelsSourceTabUi.MEDIA,
                        searchQuery = "schnell",
                    ),
                mediaState = seeded,
            )
        assertEquals(listOf("fal-ai/flux/schnell"), searched.media.rows.models.map { it.id })

        val enabledOnly =
            mediaStateOf(
                transient =
                    EnabledModelsTransientState(
                        sourceTab = EnabledModelsSourceTabUi.MEDIA,
                        enabledOnly = true,
                    ),
                mediaState = seeded,
            )
        assertEquals(listOf("fal-ai/flux/dev"), enabledOnly.media.rows.models.map { it.id })
    }

    @Test
    fun `media loading and failed states map with empty rows`() {
        val loading = mediaStateOf(mediaCatalogState = ProvidedMediaCatalogLoadState.Loading)
        assertEquals(EnabledModelsCatalogStatusUi.LOADING, loading.media.catalogStatus)
        assertEquals(0, loading.media.rows.totalCount)
        assertTrue(loading.media.rows.models.isEmpty())

        val failed = mediaStateOf(mediaCatalogState = ProvidedMediaCatalogLoadState.Failed)
        assertEquals(EnabledModelsCatalogStatusUi.FAILED, failed.media.catalogStatus)
        assertTrue(failed.media.rows.models.isEmpty())
    }

    @Test
    fun `media name descending sort reverses alphabetical order`() {
        val state =
            mediaStateOf(
                transient =
                    EnabledModelsTransientState(
                        sourceTab = EnabledModelsSourceTabUi.MEDIA,
                        sortOption = EnabledModelsSortOptionUi.NAME_DESCENDING,
                    ),
            )

        assertEquals(listOf("fal-ai/flux/schnell", "fal-ai/flux/dev"), state.media.rows.models.map { it.id })
    }
}
