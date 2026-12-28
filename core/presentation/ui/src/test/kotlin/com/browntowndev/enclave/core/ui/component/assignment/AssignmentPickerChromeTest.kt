package com.browntowndev.enclave.core.ui.component.assignment

import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AssignmentPickerChromeTest {
    @Test
    fun `chat tab order is Enclave Cloud then BYOK then Local`() {
        val ordered =
            chatOrderedTabs(
                listOf(
                    AssignmentSelectionTab.Local,
                    AssignmentSelectionTab.Api,
                    AssignmentSelectionTab.Provided,
                    AssignmentSelectionTab.Tts,
                ),
            )

        assertEquals(
            listOf(
                AssignmentSelectionTab.Provided,
                AssignmentSelectionTab.Api,
                AssignmentSelectionTab.Local,
                AssignmentSelectionTab.Tts,
            ),
            ordered,
        )
    }

    @Test
    fun `tab titles carry enabled counts in chat mode and stay plain in legacy mode`() {
        val counts =
            AssignmentTabCounts(
                localCount = 3,
                apiCount = 5,
                providedCount = 6,
                ttsCount = 0,
                liveVoiceCount = 0,
                mediaCount = 0,
            )

        assertEquals(
            "Enclave Cloud (6)",
            assignmentTabTitle(AssignmentSelectionTab.Provided, AssignmentPickerChrome.Chat, counts),
        )
        assertEquals(
            "BYOK (5)",
            assignmentTabTitle(AssignmentSelectionTab.Api, AssignmentPickerChrome.Chat, counts),
        )
        assertEquals(
            "Local (3)",
            assignmentTabTitle(AssignmentSelectionTab.Local, AssignmentPickerChrome.Chat, counts),
        )
        assertEquals(
            "Local Models",
            assignmentTabTitle(AssignmentSelectionTab.Local, null, counts),
        )
        assertEquals(
            "BYOK",
            assignmentTabTitle(AssignmentSelectionTab.Api, null, counts),
        )
    }

    @Test
    fun `search matches display name, model id, and provider on every surface`() {
        val provided =
            ProvidedModelAssetUi(
                modelId = "openai/gpt-5",
                displayName = "OpenAI: GPT-5",
            )
        assertTrue(provided.matchesProvidedPickerQuery("gpt-5"))
        assertTrue(provided.matchesProvidedPickerQuery("openai:"))
        assertTrue(provided.matchesProvidedPickerQuery("openrouter"))
        assertFalse(provided.matchesProvidedPickerQuery("claude"))

        val api =
            ApiModelAssetUi(
                credentialsId = "cred-1",
                displayName = "My OpenRouter key",
                provider = ApiProviderUi.OPENROUTER,
                baseUrl = null,
                credentialAlias = "openrouter",
                configurations =
                    listOf(
                        ApiModelConfigUi(
                            id = "cfg-1",
                            credentialsId = "cred-1",
                            modelId = "anthropic/claude-3.5-sonnet",
                            displayName = "Claude preset",
                        ),
                    ),
            )
        assertTrue(api.matchesApiPickerQuery("claude-3.5"))
        assertTrue(api.matchesApiPickerQuery("Claude preset"))
        assertTrue(api.matchesApiPickerQuery("openrouter"))
        assertFalse(api.matchesApiPickerQuery("gpt"))

        val local =
            LocalModelAssetUi(
                metadataId = "local-1",
                huggingFaceModelName = "huggingface/Qwen-3-8B",
                friendlyName = "Qwen 3 8B",
                providerName = "HuggingFace",
                format = "GGUF",
                remoteFileName = "qwen.gguf",
                sizeInBytes = 1L,
                configurations = listOf(LocalModelConfigUi(id = "cfg-1", displayName = "Fast Preset")),
            )
        assertTrue(local.matchesLocalPickerQuery("qwen-3"))
        assertTrue(local.matchesLocalPickerQuery("fast preset"))
        assertTrue(local.matchesLocalPickerQuery("huggingface"))
        assertFalse(local.matchesLocalPickerQuery("gemma"))
    }

    @Test
    fun `provided sort puts unknown price and context last`() {
        val cheap =
            ProvidedModelAssetUi(modelId = "a/cheap", displayName = "Cheap", promptUsdPerMillion = 0.25, contextLength = 1000)
        val pricey =
            ProvidedModelAssetUi(modelId = "b/pricey", displayName = "Pricey", promptUsdPerMillion = 3.0, contextLength = 9000)
        val unknown = ProvidedModelAssetUi(modelId = "c/unknown", displayName = "Unknown")

        assertEquals(
            listOf("Cheap", "Pricey", "Unknown"),
            listOf(unknown, pricey, cheap).sortedProvidedForPicker(AssignmentPickerSort.Price).map { it.displayName },
        )
        assertEquals(
            listOf("Pricey", "Cheap", "Unknown"),
            listOf(unknown, cheap, pricey).sortedProvidedForPicker(AssignmentPickerSort.Context).map { it.displayName },
        )
        assertEquals(
            listOf("Cheap", "Pricey", "Unknown"),
            listOf(pricey, unknown, cheap).sortedProvidedForPicker(AssignmentPickerSort.Name).map { it.displayName },
        )
    }

    @Test
    fun `api price sort uses cheapest preset and unparseable prices sort last`() {
        val withPrices = apiAsset(displayName = "Priced", promptPrices = listOf("5.0", "1.0"), contexts = listOf("4096"))
        val pricey = apiAsset(displayName = "Pricey", promptPrices = listOf("9.0"), contexts = listOf("9999"))
        val unpriced = apiAsset(displayName = "Unpriced", promptPrices = listOf(""), contexts = listOf("8192"))

        assertEquals(
            listOf("Priced", "Pricey", "Unpriced"),
            listOf(unpriced, pricey, withPrices).sortedApiForPicker(AssignmentPickerSort.Price).map { it.displayName },
        )
        assertEquals(
            listOf("Pricey", "Unpriced", "Priced"),
            listOf(withPrices, unpriced, pricey).sortedApiForPicker(AssignmentPickerSort.Context).map { it.displayName },
        )
    }

    @Test
    fun `local price sort keeps incoming order and context sort uses largest preset context`() {
        val small = localAsset(friendlyName = "Small", contexts = listOf("4096"))
        val large = localAsset(friendlyName = "Large", contexts = listOf("2048", "32768"))

        assertEquals(
            listOf("Large", "Small"),
            listOf(large, small).sortedLocalForPicker(AssignmentPickerSort.Price).map { it.friendlyName },
        )
        assertEquals(
            listOf("Large", "Small"),
            listOf(small, large).sortedLocalForPicker(AssignmentPickerSort.Context).map { it.friendlyName },
        )
    }

    @Test
    fun `capability badges derive from vision and reasoning signals`() {
        val provided =
            ProvidedModelAssetUi(modelId = "m", displayName = "M", isMultimodal = true, supportsReasoning = true)
        assertEquals(listOf("Vision", "Reasoning"), provided.providedPickerBadges())

        val apiConfig =
            ApiModelConfigUi(
                id = "cfg",
                isMultimodal = true,
                reasoningEffort = ApiReasoningEffortUi.MEDIUM,
            )
        assertEquals(listOf("Vision", "Reasoning"), apiConfig.apiConfigPickerBadges())
        assertEquals(emptyList<String>(), ApiModelConfigUi(id = "cfg").apiConfigPickerBadges())

        val localConfig = LocalModelConfigUi(id = "cfg", thinkingEnabled = true)
        assertEquals(listOf("Reasoning"), localConfig.localConfigPickerBadges())
    }

    @Test
    fun `visible lists pass through untouched without chrome and filter with chat chrome`() {
        val first = ProvidedModelAssetUi(modelId = "openai/gpt-5", displayName = "OpenAI: GPT-5")
        val second = ProvidedModelAssetUi(modelId = "x-ai/grok", displayName = "Grok")
        val input =
            AssignmentAssetLists(
                localAssets = emptyList(),
                apiAssets = emptyList(),
                providedAssets = listOf(first, second),
                ttsAssets = emptyList(),
                liveVoiceAssets = emptyList(),
                mediaAssets = emptyList(),
            )
        val legacy =
            visibleAssignmentLists(
                input = input,
                chrome = null,
                query = "grok",
                sort = AssignmentPickerSort.Price,
            )
        assertEquals(listOf(first, second), legacy.providedAssets)

        val chat =
            visibleAssignmentLists(
                input = input,
                chrome = AssignmentPickerChrome.Chat,
                query = "grok",
                sort = AssignmentPickerSort.Name,
            )
        assertEquals(listOf(second), chat.providedAssets)
    }

    @Test
    fun `provided catalog mapping carries context, pricing, and reasoning`() {
        val ui =
            ProvidedRosterModel(
                modelId = "openai/gpt-5",
                displayName = "OpenAI: GPT-5",
                isMultimodal = true,
                contextLength = 400000,
                promptUsdPerMillion = 1.25,
                completionUsdPerMillion = 10.0,
                supportsReasoning = true,
            ).toUi()

        assertEquals(400000, ui.contextLength)
        assertEquals(1.25, ui.promptUsdPerMillion)
        assertEquals(10.0, ui.completionUsdPerMillion)
        assertTrue(ui.supportsReasoning)
        assertEquals("400K context • 1.25/10.0 per M", ui.pickerFooterDetail())
    }

    @Test
    fun `picker footer formats context length compactly with locale fallback`() {
        fun footer(
            contextLength: Int,
            promptUsdPerMillion: Double = 0.0,
            completionUsdPerMillion: Double = 0.0,
        ): String? =
            ProvidedModelAssetUi(
                modelId = "m",
                displayName = "M",
                contextLength = contextLength,
                promptUsdPerMillion = promptUsdPerMillion,
                completionUsdPerMillion = completionUsdPerMillion,
            ).pickerFooterDetail()

        assertEquals("128K context", footer(128_000))
        assertEquals("400K context", footer(400_000))
        assertEquals("1M context", footer(1_000_000))
        assertEquals("2M context", footer(2_000_000))
        assertEquals("1,048,576 context", footer(1_048_576))
        assertEquals("32,768 context", footer(32_768))
        assertEquals("999 context", footer(999))
        assertEquals(null, footer(0))
        assertEquals(null, footer(-1))
        assertEquals("1.25/10.0 per M", footer(0, promptUsdPerMillion = 1.25, completionUsdPerMillion = 10.0))
    }

    private fun apiAsset(
        displayName: String,
        promptPrices: List<String>,
        contexts: List<String>,
    ): ApiModelAssetUi =
        ApiModelAssetUi(
            credentialsId = "cred-$displayName",
            displayName = displayName,
            provider = ApiProviderUi.OPENROUTER,
            baseUrl = null,
            credentialAlias = displayName.lowercase(),
            configurations =
                promptPrices.mapIndexed { index, price ->
                    ApiModelConfigUi(
                        id = "cfg-$displayName-$index",
                        credentialsId = "cred-$displayName",
                        modelId = "vendor/$displayName-$index",
                        promptPriceUsdPerMillion = price,
                        contextWindow = contexts.getOrElse(index) { contexts.last() },
                    )
                },
        )

    private fun localAsset(
        friendlyName: String,
        contexts: List<String>,
    ): LocalModelAssetUi =
        LocalModelAssetUi(
            metadataId = "local-$friendlyName",
            huggingFaceModelName = "vendor/$friendlyName",
            friendlyName = friendlyName,
            providerName = "HuggingFace",
            format = "GGUF",
            remoteFileName = "$friendlyName.gguf",
            sizeInBytes = 1L,
            configurations =
                contexts.mapIndexed { index, context ->
                    LocalModelConfigUi(
                        id = "cfg-$friendlyName-$index",
                        displayName = "$friendlyName preset $index",
                        contextWindow = context,
                    )
                },
        )
}
