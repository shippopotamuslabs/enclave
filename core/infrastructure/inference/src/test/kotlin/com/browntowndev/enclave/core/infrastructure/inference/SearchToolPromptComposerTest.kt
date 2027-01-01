package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import com.browntowndev.enclave.domain.util.ToolDiscoveryInstruction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SearchToolPromptComposerTest {
    private val composer = SearchToolPromptComposer()

    @Test
    fun `LTD-02 JSON XML prompt keeps deferred examples out of the base prompt`() {
        val prompt =
            composer.compose(
                baseSystemPrompt = "Be concise.",
                toolCatalog =
                    listOf(
                        catalogEntry("web_search", ToolDisclosureMode.PRELOADED),
                        catalogEntry("append_sections", ToolDisclosureMode.DISCLOSE_ON_DEMAND),
                    ),
                activeTools =
                    listOf(
                        ToolDefinition.SEARCH_TOOLS,
                        ToolDefinition.WEB_SEARCH,
                        ToolDefinition.WEB_EXTRACT,
                    ),
                strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
            )

        assertTrue(prompt.contains("# TOOL DISCOVERY:"))
        assertFalse(prompt.contains("# TOOL CATALOG:"))
        assertFalse(prompt.contains("# SCHEMA DISCLOSURE:"))
        assertTrue(prompt.contains("<tool_call>{\"name\":\"web_search\""))
        assertTrue(prompt.contains("<tool_call>{\"name\":\"tool_discovery_tool\""))
        assertFalse(prompt.contains("<tool_call>{\"name\":\"append_sections\""))
        assertFalse(prompt.contains("<tool_call>{\"name\":\"search_library\""))
        assertFalse(prompt.contains("ActionResult"))
        assertFalse(prompt.contains("ipsis"))
    }

    @Test
    fun `JSON XML prompt makes direct answers the default and limits discovery`() {
        val prompt =
            composer.compose(
                baseSystemPrompt = "Be concise.",
                toolCatalog =
                    listOf(
                        catalogEntry("tool_discovery_tool", ToolDisclosureMode.PRELOADED),
                        catalogEntry("mcp_ext_tool", ToolDisclosureMode.DISCLOSE_ON_DEMAND),
                    ),
                activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
            )

        assertTrue(prompt.contains("If no tool is needed, answer the user directly"))
        assertTrue(prompt.contains("answer stable facts and ordinary questions directly"))
        assertTrue(prompt.contains("For current information or an explicit web lookup, call web_search directly"))
        assertTrue(prompt.contains("It searches tool metadata, never facts or the web"))
        assertTrue(prompt.contains("If you choose to call a tool, respond ONLY with the <tool_call> tag"))
        assertFalse(prompt.contains("1. Respond ONLY with the <tool_call> tag."))
    }

    @Test
    fun `LTD-03 LiteRT prompt keeps deferred native examples out of the base prompt`() {
        val prompt =
            composer.compose(
                baseSystemPrompt = "Be concise.",
                toolCatalog =
                    listOf(
                        catalogEntry("web_search", ToolDisclosureMode.PRELOADED),
                        catalogEntry("append_sections", ToolDisclosureMode.DISCLOSE_ON_DEMAND),
                    ),
                activeTools =
                    listOf(
                        ToolDefinition.SEARCH_TOOLS,
                        ToolDefinition.WEB_SEARCH,
                        ToolDefinition.WEB_EXTRACT,
                    ),
                strategy = ToolCallStrategy.LITE_RT_NATIVE,
            )

        assertTrue(prompt.contains("call:web_search{query: <|\"|>...<|\"|>}"))
        assertTrue(
            prompt.contains(
                "call:tool_discovery_tool{capability: <|\"|>describe the executable action, e.g. generate an image<|\"|>}",
            ),
        )
        assertFalse(prompt.contains("call:append_sections{"))
        assertFalse(prompt.contains("call:search_library{"))
    }

    @Test
    fun `LiteRT prompt makes direct answers the default and limits discovery`() {
        val prompt =
            composer.compose(
                baseSystemPrompt = "Be concise.",
                toolCatalog =
                    listOf(
                        catalogEntry("tool_discovery_tool", ToolDisclosureMode.PRELOADED),
                        catalogEntry("mcp_ext_tool", ToolDisclosureMode.DISCLOSE_ON_DEMAND),
                    ),
                activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                strategy = ToolCallStrategy.LITE_RT_NATIVE,
            )

        assertTrue(prompt.contains("If no tool is needed, answer the user directly"))
        assertTrue(prompt.contains("answer stable facts and ordinary questions directly"))
        assertTrue(prompt.contains("For current information or an explicit web lookup, call web_search directly"))
        assertTrue(prompt.contains("It searches tool metadata, never facts or the web"))
        assertTrue(prompt.contains("If you choose to call a tool, use exactly the 'call:tool_name{...}' format"))
        assertFalse(prompt.contains("4. Respond ONLY with the tool call."))
    }

    @Test
    fun `MUT-02 base prompt never prints deferred examples`() {
        val prompt =
            composer.compose(
                baseSystemPrompt = "Be concise.",
                toolCatalog = listOf(catalogEntry("append_sections", ToolDisclosureMode.DISCLOSE_ON_DEMAND)),
                activeTools =
                    listOf(
                        ToolDefinition.SEARCH_TOOLS,
                        ToolDefinition.WEB_SEARCH,
                        ToolDefinition.WEB_EXTRACT,
                    ),
            )

        assertFalse(prompt.contains("<tool_call>{\"name\":\"append_sections\""))
        assertFalse(prompt.contains("call:append_sections{"))
    }

    @Test
    fun `compose formats core memories correctly`() {
        val memories =
            listOf(
                Memory(category = MemoryCategory.CORE_IDENTITY, content = "I am a helpful assistant.", createdAt = 0L, updatedAt = 0L),
                Memory(category = MemoryCategory.PREFERENCES, content = "User prefers short answers.", createdAt = 0L, updatedAt = 0L),
            )
        val composed =
            composer.compose(
                baseSystemPrompt = "Base",
                toolCatalog = emptyList(),
                activeTools = emptyList(),
                coreMemories = memories,
            )

        assertTrue(composed.contains("# ABOUT THE USER:"))
        assertTrue(composed.contains("## Identity & Background:"))
        assertTrue(composed.contains("- I am a helpful assistant."))
        assertTrue(composed.contains("## Preferences & Style:"))
        assertTrue(composed.contains("- User prefers short answers."))
    }

    @Test
    fun `composeVolatileTurnContext formats retrieved memories correctly`() {
        val memories =
            listOf(
                Memory(category = MemoryCategory.FACTS, content = "The sky is blue.", createdAt = 0L, updatedAt = 0L),
            )
        val composed =
            composer.composeVolatileTurnContext(
                retrievedMemories = memories,
            )

        assertTrue(composed!!.contains("# RELEVANT FACTS & CONTEXT:"))
        assertTrue(composed.contains("The following information was retrieved from your long-term memory"))
        assertTrue(composed.contains("- The sky is blue."))
    }

    @Test
    fun `compose omits retrieved memories from stable system prompt`() {
        val memories =
            listOf(
                Memory(category = MemoryCategory.FACTS, content = "The sky is blue.", createdAt = 0L, updatedAt = 0L),
            )
        val composed =
            composer.compose(
                baseSystemPrompt = "Base",
                toolCatalog = emptyList(),
                activeTools = emptyList(),
                retrievedMemories = memories,
            )

        assertFalse(composed.contains("# RELEVANT FACTS & CONTEXT:"))
    }

    @Test
    fun `IGTA-10 JSON XML prompt includes search_x_recent example when intent-activated`() {
        val prompt =
            composer.compose(
                baseSystemPrompt = "Be concise.",
                toolCatalog =
                    listOf(
                        catalogEntry("web_search", ToolDisclosureMode.PRELOADED),
                        catalogEntry("search_x_recent", ToolDisclosureMode.INTENT_ACTIVATED),
                    ),
                activeTools =
                    listOf(
                        ToolDefinition.SEARCH_TOOLS,
                        ToolDefinition.WEB_SEARCH,
                        ToolDefinition.WEB_EXTRACT,
                        ToolDefinition.X_SEARCH,
                    ),
                strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
            )

        assertTrue(prompt.contains("<tool_call>{\"name\":\"search_x_recent\""))
        assertFalse(prompt.contains("# TOOL CATALOG:"))
    }

    @Test
    fun `IGTA-11 JSON XML prompt includes intent-activated example`() {
        val prompt =
            composer.compose(
                baseSystemPrompt = "Be concise.",
                toolCatalog =
                    listOf(
                        catalogEntry("search_chat_history", ToolDisclosureMode.INTENT_ACTIVATED),
                        catalogEntry("search_library", ToolDisclosureMode.DISCLOSE_ON_DEMAND),
                    ),
                activeTools =
                    listOf(
                        ToolDefinition.SEARCH_TOOLS,
                        ToolDefinition.SEARCH_CHAT_HISTORY,
                    ),
                strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
            )

        assertTrue(prompt.contains("<tool_call>{\"name\":\"search_chat_history\""))
        assertFalse(prompt.contains("tool_names\":[\"search_chat_history\"]"))
    }

    @Test
    fun `composeVolatileTurnContext formats retrieved X search results correctly`() {
        val composed =
            composer.composeVolatileTurnContext(
                retrievedXSearchResults = "Mock X Search Result Data",
            )

        assertTrue(composed!!.contains("# RELEVANT X SEARCH RESULTS:"))
        assertTrue(composed.contains("The following X search results were automatically retrieved based on the user's query:"))
        assertTrue(composed.contains("Mock X Search Result Data"))
    }

    // Phase 0 — PSYCH_PROFILE injection

    @Test
    fun `PP-01 compose renders PSYCHOLOGICAL PROFILE section when profile memory present`() {
        val memories =
            listOf(
                Memory(category = MemoryCategory.PSYCH_PROFILE, content = "User avoids confrontation in disagreements.", createdAt = 0L, updatedAt = 0L),
            )
        val composed =
            composer.compose(
                baseSystemPrompt = "Base",
                toolCatalog = emptyList(),
                activeTools = emptyList(),
                coreMemories = memories,
            )

        assertTrue(composed.contains("# PSYCHOLOGICAL PROFILE:"))
        assertTrue(composed.contains("User avoids confrontation in disagreements."))
    }

    @Test
    fun `PP-02 compose omits PSYCHOLOGICAL PROFILE section when no profile memory present`() {
        val memories =
            listOf(
                Memory(category = MemoryCategory.CORE_IDENTITY, content = "Software engineer.", createdAt = 0L, updatedAt = 0L),
            )
        val composed =
            composer.compose(
                baseSystemPrompt = "Base",
                toolCatalog = emptyList(),
                activeTools = emptyList(),
                coreMemories = memories,
            )

        assertFalse(composed.contains("# PSYCHOLOGICAL PROFILE:"))
    }

    @Test
    fun `PP-03 compose renders PSYCH_PROFILE section after ABOUT THE USER block`() {
        val memories =
            listOf(
                Memory(category = MemoryCategory.CORE_IDENTITY, content = "Developer.", createdAt = 0L, updatedAt = 0L),
                Memory(category = MemoryCategory.PSYCH_PROFILE, content = "Tends toward perfectionism.", createdAt = 0L, updatedAt = 0L),
            )
        val composed =
            composer.compose(
                baseSystemPrompt = "Base",
                toolCatalog = emptyList(),
                activeTools = emptyList(),
                coreMemories = memories,
            )

        val aboutIndex = composed.indexOf("# ABOUT THE USER:")
        val profileIndex = composed.indexOf("# PSYCHOLOGICAL PROFILE:")
        assertTrue(aboutIndex >= 0)
        assertTrue(profileIndex > aboutIndex)
    }

    @Test
    fun `compact static prompt omits psych profile and active tool examples`() {
        val profileMemory = Memory(category = MemoryCategory.PSYCH_PROFILE, content = "Avoids vulnerability.", createdAt = 0L, updatedAt = 0L)
        val prompt =
            composer.compose(
                baseSystemPrompt = "Be concise.",
                toolCatalog =
                    listOf(
                        catalogEntry("web_search", ToolDisclosureMode.PRELOADED),
                        catalogEntry("append_sections", ToolDisclosureMode.DISCLOSE_ON_DEMAND),
                    ),
                activeTools =
                    listOf(
                        ToolDefinition.SEARCH_TOOLS,
                        ToolDefinition.WEB_SEARCH,
                    ),
                strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                coreMemories = listOf(profileMemory),
                compactStaticPrompt = true,
            )

        assertFalse(prompt.contains("PSYCHOLOGICAL PROFILE"))
        assertFalse(prompt.contains("Avoids vulnerability."))
        assertFalse(prompt.contains("# ACTIVE TOOL EXAMPLES:"))
        assertFalse(prompt.contains("<tool_call>{\"name\":\"web_search\""))
        assertTrue(prompt.contains("# TOOL DISCOVERY:"))
    }

    @Test
    fun `PP-04 PSYCH_PROFILE content appears in stable compose output not volatile context`() {
        // The retrieval layer already excludes PSYCH_PROFILE (MemoryRetrievalPolicy.CHAT_EXCLUDED_CATEGORIES).
        // This test verifies the stable system prompt is the correct injection path.
        val profileMemory = Memory(category = MemoryCategory.PSYCH_PROFILE, content = "Avoids vulnerability.", createdAt = 0L, updatedAt = 0L)
        val composed =
            composer.compose(
                baseSystemPrompt = "Base",
                toolCatalog = emptyList(),
                activeTools = emptyList(),
                coreMemories = listOf(profileMemory),
            )
        assertTrue(composed.contains("Avoids vulnerability."))

        // composeVolatileTurnContext receives only retrieved memories (FACTS/PROJECT_CONTEXT)
        // — PSYCH_PROFILE never reaches it. Volatile context with no retrieved memories is null.
        val volatile = composer.composeVolatileTurnContext(retrievedMemories = emptyList())
        assertTrue(volatile == null || !volatile.contains("Avoids vulnerability."))
    }

    // ENC-974 — static coding hint on every generation path

    @Test
    fun `ENC-1470 coding hint carries the discovery query verbatim and drops duplicate call-first prose`() {
        val hint = SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT
        assertTrue(hint.contains(ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY))
        assertFalse(hint.contains(ToolDefinition.SEARCH_TOOLS.name))
        assertFalse(hint.contains("list_coding_environments first"))
        assertTrue(hint.contains(ToolDefinition.START_CODING_SESSION.name))
    }

    @Test
    fun `ENC-1466 hint pins listing, published check, explicit values, outbox, ready-return, and no-narration`() {
        val hint = SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT
        assertTrue(hint.contains(ToolDefinition.LIST_CODING_ENVIRONMENTS.name))
        assertTrue(hint.contains("published"))
        assertTrue(hint.contains("explicit values"))
        assertTrue(hint.contains("You have coding tools"))
        assertTrue(hint.contains("outbox"))
        assertTrue(hint.contains("start call returns when the session is ready"))
        assertTrue(hint.contains(ToolDefinition.CODING_SESSION_STATUS.name))
        assertTrue(hint.contains("Never narrate tool names"))
        assertFalse(hint.contains("polling"), "ENC-1466 correction: the host polls provisioning; the model does not")
        val wordCount = hint.split(Regex("\\s+")).filter { it.isNotEmpty() }.size
        // 110: the ENC-1466 body mandates discovery + outbox + ready-return + no-narration in one hint.
        assertTrue(wordCount <= 110, "coding hint must be at most 110 words, was $wordCount: $hint")
    }

    @Test
    fun `ENC-974 hint renders on envelope LiteRT and SDK-native in compact and non-compact modes`() {
        val codingCatalog = ToolDefinition.CODING_TOOLS.map { it.catalogEntry() }
        val cases =
            listOf(
                Triple(ToolCallStrategy.JSON_XML_ENVELOPE, false, "envelope"),
                Triple(ToolCallStrategy.JSON_XML_ENVELOPE, true, "envelope compact"),
                Triple(ToolCallStrategy.LITE_RT_NATIVE, false, "LiteRT"),
                Triple(ToolCallStrategy.LITE_RT_NATIVE, true, "LiteRT compact"),
                Triple(ToolCallStrategy.SDK_NATIVE, false, "SDK-native"),
                Triple(ToolCallStrategy.SDK_NATIVE, true, "SDK-native compact"),
            )

        cases.forEach { (strategy, compact, label) ->
            val prompt =
                composer.compose(
                    baseSystemPrompt = "Be concise.",
                    toolCatalog = codingCatalog,
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                    strategy = strategy,
                    compactStaticPrompt = compact,
                )

            assertTrue(
                prompt.contains(SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT),
                "$label prompt must contain the coding hint",
            )
            assertTrue(prompt.contains("# CODING TOOLS:"), "$label prompt must head the coding hint")
            assertTrue(
                prompt.contains(ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY),
                "$label prompt must contain the coding discovery query (ENC-1470)",
            )
        }
    }

    @Test
    fun `ENC-974 hint is absent when the catalog has no coding tools`() {
        val cases =
            listOf(
                Triple(ToolCallStrategy.JSON_XML_ENVELOPE, false, "envelope"),
                Triple(ToolCallStrategy.JSON_XML_ENVELOPE, true, "envelope compact"),
                Triple(ToolCallStrategy.LITE_RT_NATIVE, false, "LiteRT"),
                Triple(ToolCallStrategy.SDK_NATIVE, false, "SDK-native"),
                Triple(ToolCallStrategy.SDK_NATIVE, true, "SDK-native compact"),
            )

        cases.forEach { (strategy, compact, label) ->
            val prompt =
                composer.compose(
                    baseSystemPrompt = "Be concise.",
                    toolCatalog =
                        listOf(
                            catalogEntry("tool_discovery_tool", ToolDisclosureMode.PRELOADED),
                            catalogEntry("web_search", ToolDisclosureMode.PRELOADED),
                        ),
                    activeTools = listOf(ToolDefinition.SEARCH_TOOLS, ToolDefinition.WEB_SEARCH),
                    strategy = strategy,
                    compactStaticPrompt = compact,
                )

            assertFalse(prompt.contains(SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT), "$label prompt must not contain the coding hint")
            assertFalse(prompt.contains("# CODING TOOLS:"), "$label prompt must not head a coding block")
        }
    }

    @Test
    fun `ENC-974 hint renders when the catalog carries any coding family member`() {
        val prompt =
            composer.compose(
                baseSystemPrompt = "Be concise.",
                toolCatalog = listOf(ToolDefinition.RUN_COMMAND.catalogEntry()),
                activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
            )

        assertTrue(
            prompt.contains("# CODING TOOLS:"),
            "a non-start family member in the catalog must still gate the hint on",
        )
        assertTrue(prompt.contains(SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT))
    }

    @Test
    fun `ENC-974 hint never appears in volatile turn context`() {
        val volatile =
            composer.composeVolatileTurnContext(
                retrievedMemories =
                    listOf(
                        Memory(category = MemoryCategory.FACTS, content = "User likes Kotlin.", createdAt = 0L, updatedAt = 0L),
                    ),
                retrievedSearchResults = "some results",
            )

        assertTrue(volatile != null && !volatile.contains(SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT))
    }

    @Test
    fun `ENC-974 two composes produce identical hint blocks`() {
        val codingCatalog = ToolDefinition.CODING_TOOLS.map { it.catalogEntry() }
        val first =
            composer.compose(
                baseSystemPrompt = "Be concise.",
                toolCatalog = codingCatalog,
                activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
            )
        val second =
            composer.compose(
                baseSystemPrompt = "Be concise.",
                toolCatalog = codingCatalog,
                activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
                strategy = ToolCallStrategy.JSON_XML_ENVELOPE,
                currentChatId = "a-different-chat",
            )

        assertEquals(
            first.substringAfter("# CODING TOOLS:"),
            second.substringAfter("# CODING TOOLS:"),
            "hint block must be static (no chat id or timestamp)",
        )
    }

    private fun catalogEntry(
        name: String,
        disclosureMode: ToolDisclosureMode,
    ): ToolCatalogEntry =
        ToolCatalogEntry(
            name = name,
            description = "$name description",
            disclosureMode = disclosureMode,
        )
}
