package com.browntowndev.enclave.application.services.chat

import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-975 family-registry rendering: each hint appears on every generation
 * path (envelope, envelope-compact, LiteRT, SDK-native, SDK-compact) exactly
 * when its anchor is in the catalog, and never in volatile turn context.
 * The activation terms asserted here are the exact BM25 battery queries in
 * HiddenFamilyToolSearchBatteryTest (infrastructure/data) — keep in sync.
 */
class ToolFamilyPromptHintsTest {
    private val composer = SearchToolPromptComposer()

    private val strategies =
        listOf(
            Triple(ToolCallStrategy.JSON_XML_ENVELOPE, false, "envelope"),
            Triple(ToolCallStrategy.JSON_XML_ENVELOPE, true, "envelope-compact"),
            Triple(ToolCallStrategy.LITE_RT_NATIVE, false, "LiteRT"),
            Triple(ToolCallStrategy.LITE_RT_NATIVE, true, "LiteRT-compact"),
            Triple(ToolCallStrategy.SDK_NATIVE, false, "SDK-native"),
            Triple(ToolCallStrategy.SDK_NATIVE, true, "SDK-compact"),
        )

    @Test
    fun `registry pins exactly the four families with their anchors and headings`() {
        assertEquals(4, ToolFamilyPromptHints.ALL.size)
        assertEquals(listOf("coding", "memory", "x", "media"), ToolFamilyPromptHints.ALL.map { it.id })
        assertEquals(
            listOf(
                ToolDefinition.CODING_TOOL_NAMES,
                listOf(ToolDefinition.SEARCH_CHAT_HISTORY.name),
                listOf(
                    ToolDefinition.X_GET_THREAD.name,
                    ToolDefinition.X_TRENDING.name,
                    ToolDefinition.X_USER_TWEETS.name,
                    ToolDefinition.X_MENTION_SEARCH.name,
                ),
                listOf(
                    ToolDefinition.GENERATE_IMAGE.name,
                    ToolDefinition.GENERATE_VIDEO.name,
                    ToolDefinition.GENERATE_MUSIC.name,
                ),
            ),
            ToolFamilyPromptHints.ALL.map { it.anchorToolNames },
        )
        assertEquals(
            listOf("# CODING TOOLS:", "# CONVERSATION MEMORY TOOLS:", "# X COMPANION TOOLS:", "# MEDIA GENERATION TOOLS:"),
            ToolFamilyPromptHints.ALL.map { it.heading },
        )
    }

    @Test
    fun `registry blocks render nothing without anchors`() {
        assertTrue(ToolFamilyPromptHints.blocksForCatalog(emptyList(), currentChatId = null).isEmpty())
        assertTrue(
            ToolFamilyPromptHints
                .blocksForCatalog(
                    toolCatalog =
                        listOf(
                            catalogEntry(ToolDefinition.SEARCH_TOOLS.name),
                            catalogEntry(ToolDefinition.WEB_SEARCH.name),
                        ),
                    currentChatId = "chat-1",
                ).isEmpty(),
        )
    }

    @Test
    fun `coding hint renders verbatim on every path when gated on`() {
        val catalog = ToolDefinition.CODING_TOOLS.map { it.catalogEntry() }
        strategies.forEach { (strategy, compact, label) ->
            val prompt = compose(catalog, strategy, compact)
            assertTrue(prompt.contains("# CODING TOOLS:"), label)
            assertTrue(
                prompt.contains(SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT),
                "$label must contain the ENC-974 coding hint verbatim",
            )
        }
    }

    @Test
    fun `memory hints render with every battery term on every path when gated on`() {
        strategies.forEach { (strategy, compact, label) ->
            val prompt = compose(memoryCatalog(), strategy, compact)
            assertTrue(prompt.contains("# CONVERSATION MEMORY TOOLS:"), label)
            MEMORY_TERMS.forEach { term ->
                assertTrue(prompt.contains(term), "$label must contain activation term: $term")
            }
            assertEquals(
                1,
                occurrences(prompt, "# CONVERSATION MEMORY TOOLS:"),
                "$label must contain exactly one memory capability hint",
            )
        }
    }

    @Test
    fun `memory chat-id line rides the block only on the non-compact catalog path`() {
        val envelope =
            compose(memoryCatalog(), ToolCallStrategy.JSON_XML_ENVELOPE, compact = false, chatId = "chat-42")
        assertTrue(
            envelope.contains(
                "get surrounding message context instead of guessing or saying you do not remember.\n" +
                    "The current chat ID is \"chat-42\". Use this chat_id with search_chat after activation.",
            ),
            "envelope non-compact keeps the chat-id line under the memory block",
        )
        val liteRt = compose(memoryCatalog(), ToolCallStrategy.LITE_RT_NATIVE, compact = false, chatId = "chat-42")
        assertTrue(liteRt.contains("The current chat ID is \"chat-42\""), "LiteRT non-compact keeps the chat-id line")

        val compactEnvelope =
            compose(memoryCatalog(), ToolCallStrategy.JSON_XML_ENVELOPE, compact = true, chatId = "chat-42")
        assertFalse(compactEnvelope.contains("The current chat ID is"), "compact envelope drops the volatile chat id")
        assertTrue(compactEnvelope.contains("# CONVERSATION MEMORY TOOLS:"), "compact envelope keeps the static hint")

        val sdk = compose(memoryCatalog(), ToolCallStrategy.SDK_NATIVE, compact = false, chatId = "chat-42")
        assertFalse(sdk.contains("The current chat ID is"), "SDK-native never carried the chat-id line")
        assertTrue(sdk.contains("# CONVERSATION MEMORY TOOLS:"), "SDK-native gains the static memory hint")
    }

    @Test
    fun `memory hint replaces the deferred note without duplicating capability wording`() {
        val prompt = compose(memoryCatalog(), ToolCallStrategy.JSON_XML_ENVELOPE, compact = false, chatId = "chat-42")
        assertEquals(1, occurrences(prompt, "search your tools for manage memories"))
        assertFalse(prompt.contains("manage user memories"), "pre-975 deferred-note wording must be gone")
        assertFalse(prompt.contains("search past conversations"), "pre-975 deferred-note wording must be gone")
    }

    @Test
    fun `x companion hints render with every battery term on every path when gated on`() {
        strategies.forEach { (strategy, compact, label) ->
            val prompt = compose(xCompanionCatalog(), strategy, compact)
            assertTrue(prompt.contains("# X COMPANION TOOLS:"), label)
            X_TERMS.forEach { term ->
                assertTrue(prompt.contains(term), "$label must contain activation term: $term")
            }
        }
    }

    @Test
    fun `x hint gates on any companion anchor`() {
        ToolFamilyPromptHints.ALL.first { it.id == "x" }.anchorToolNames.forEach { anchor ->
            val prompt =
                compose(
                    listOf(catalogEntry(anchor)),
                    ToolCallStrategy.JSON_XML_ENVELOPE,
                    compact = false,
                )
            assertTrue(prompt.contains("# X COMPANION TOOLS:"), "anchor $anchor alone must gate the X hint on")
        }
    }

    @Test
    fun `media hints render with every battery term on every path when gated on`() {
        strategies.forEach { (strategy, compact, label) ->
            val prompt = compose(fullMediaCatalog(), strategy, compact)
            assertTrue(prompt.contains("# MEDIA GENERATION TOOLS:"), label)
            MEDIA_TERMS.forEach { term ->
                assertTrue(prompt.contains(term), "$label must contain activation term: $term")
            }
        }
    }

    @Test
    fun `media hint names only the kinds present in the catalog`() {
        val imageOnly = mediaBlock(compose(listOf(catalogEntry(ToolDefinition.GENERATE_IMAGE.name)), ToolCallStrategy.JSON_XML_ENVELOPE, false))
        assertTrue(imageOnly.contains("generate an image"))
        assertTrue(imageOnly.contains("generate images"))
        assertFalse(imageOnly.lowercase().contains("video"))
        assertFalse(imageOnly.lowercase().contains("music"))

        val videoOnly = mediaBlock(compose(listOf(catalogEntry(ToolDefinition.GENERATE_VIDEO.name)), ToolCallStrategy.SDK_NATIVE, false))
        assertTrue(videoOnly.contains("generate a video"))
        assertFalse(videoOnly.lowercase().contains("image"))
        assertFalse(videoOnly.lowercase().contains("music"))

        val musicOnly = mediaBlock(compose(listOf(catalogEntry(ToolDefinition.GENERATE_MUSIC.name)), ToolCallStrategy.JSON_XML_ENVELOPE, true))
        assertTrue(musicOnly.contains("generate music"))
        assertFalse(musicOnly.lowercase().contains("image"))
        assertFalse(musicOnly.lowercase().contains("video"))
    }

    @Test
    fun `every family hint is absent on envelope and SDK paths when gated off`() {
        val offCatalog =
            listOf(
                catalogEntry(ToolDefinition.SEARCH_TOOLS.name),
                catalogEntry(ToolDefinition.WEB_SEARCH.name),
                catalogEntry(ToolDefinition.WEB_EXTRACT.name),
                catalogEntry(ToolDefinition.X_SEARCH.name),
            )
        val headings =
            listOf("# CODING TOOLS:", "# CONVERSATION MEMORY TOOLS:", "# X COMPANION TOOLS:", "# MEDIA GENERATION TOOLS:")
        listOf(
            Triple(ToolCallStrategy.JSON_XML_ENVELOPE, false, "envelope"),
            Triple(ToolCallStrategy.JSON_XML_ENVELOPE, true, "envelope-compact"),
            Triple(ToolCallStrategy.LITE_RT_NATIVE, false, "LiteRT"),
            Triple(ToolCallStrategy.SDK_NATIVE, false, "SDK-native"),
            Triple(ToolCallStrategy.SDK_NATIVE, true, "SDK-compact"),
        ).forEach { (strategy, compact, label) ->
            val prompt = compose(offCatalog, strategy, compact)
            headings.forEach { heading ->
                assertFalse(prompt.contains(heading), "$label must not contain $heading when gated off")
            }
        }
    }

    @Test
    fun `no family hint ever appears in volatile turn context`() {
        val volatile =
            composer.composeVolatileTurnContext(
                retrievedMemories =
                    listOf(
                        Memory(category = MemoryCategory.FACTS, content = "User likes Kotlin.", createdAt = 0L, updatedAt = 0L),
                    ),
                retrievedSearchResults = "some results",
                retrievedXSearchResults = "some x results",
            )
        assertTrue(volatile != null)
        listOf(
            "# CODING TOOLS:",
            "# CONVERSATION MEMORY TOOLS:",
            "# X COMPANION TOOLS:",
            "# MEDIA GENERATION TOOLS:",
            "remote coding environment",
            "search your tools for manage memories",
            "fetch a full X thread",
            SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT,
        ).forEach { fragment ->
            assertFalse(volatile!!.contains(fragment), "volatile context must not contain: $fragment")
        }
    }

    @Test
    fun `registry activation terms are verbatim substrings of their rendered blocks`() {
        val fullCatalog =
            ToolDefinition.CODING_TOOLS.map { it.catalogEntry() } +
                memoryCatalog() +
                xCompanionCatalog() +
                fullMediaCatalog()
        val blocks = ToolFamilyPromptHints.blocksForCatalog(fullCatalog, currentChatId = null)
        assertEquals(4, blocks.size)
        ToolFamilyPromptHints.ALL.forEachIndexed { index, hint ->
            assertTrue(blocks[index].startsWith(hint.heading), "block ${index} must head with ${hint.heading}")
            hint.activationTerms.forEach { term ->
                assertTrue(blocks[index].contains(term), "${hint.id} hint must contain activation term: $term")
            }
        }
    }

    private fun compose(
        catalog: List<ToolCatalogEntry>,
        strategy: ToolCallStrategy,
        compact: Boolean,
        chatId: String? = null,
    ): String =
        composer.compose(
            baseSystemPrompt = "Be concise.",
            toolCatalog = catalog,
            activeTools = listOf(ToolDefinition.SEARCH_TOOLS),
            currentChatId = chatId,
            strategy = strategy,
            compactStaticPrompt = compact,
        )

    private fun mediaBlock(prompt: String): String = prompt.substringAfter("# MEDIA GENERATION TOOLS:")

    private fun occurrences(text: String, fragment: String): Int = text.split(fragment).size - 1

    private fun catalogEntry(name: String): ToolCatalogEntry =
        ToolCatalogEntry(name = name, description = "$name description", disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND)

    private fun memoryCatalog(): List<ToolCatalogEntry> =
        listOf(
            catalogEntry(ToolDefinition.SEARCH_CHAT_HISTORY.name),
            catalogEntry(ToolDefinition.SEARCH_CHAT.name),
            catalogEntry(ToolDefinition.GET_MESSAGE_CONTEXT.name),
            catalogEntry(ToolDefinition.MANAGE_MEMORIES.name),
        )

    private fun xCompanionCatalog(): List<ToolCatalogEntry> =
        listOf(
            catalogEntry(ToolDefinition.X_GET_THREAD.name),
            catalogEntry(ToolDefinition.X_TRENDING.name),
            catalogEntry(ToolDefinition.X_USER_TWEETS.name),
            catalogEntry(ToolDefinition.X_MENTION_SEARCH.name),
        )

    private fun fullMediaCatalog(): List<ToolCatalogEntry> =
        listOf(
            catalogEntry(ToolDefinition.GENERATE_IMAGE.name),
            catalogEntry(ToolDefinition.GENERATE_VIDEO.name),
            catalogEntry(ToolDefinition.GENERATE_MUSIC.name),
        )

    private companion object {
        val MEMORY_TERMS =
            listOf(
                "manage memories",
                "search chat history",
                "search messages in a specific chat",
                "get surrounding message context",
            )
        val X_TERMS =
            listOf(
                "fetch a full X thread",
                "see what is trending",
                "list a user's recent tweets",
                "search mentions of a user",
            )
        val MEDIA_TERMS = listOf("generate an image", "generate a video", "generate music")
    }
}
