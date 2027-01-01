package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import com.browntowndev.enclave.domain.model.inference.ToolFamily
import com.browntowndev.enclave.domain.model.memory.Memory
import com.browntowndev.enclave.domain.model.memory.MemoryCategory
import java.util.Locale
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-975 family hints through the composer: each hint appears on every
 * generation path (envelope, envelope-compact, LiteRT, SDK-native,
 * SDK-compact) exactly when its anchor is in the catalog, and never in
 * volatile turn context. Family gating is pinned in :core:domain
 * (ToolFamilyTest there); the activation terms asserted here are read
 * from the domain [ToolFamily] entries, the same lists the BM25 battery
 * in infrastructure/data consumes.
 */
class ToolFamilyHintRendererTest {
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
    fun `coding hint renders verbatim on every path when gated on`() {
        val catalog = ToolDefinition.CODING_TOOLS.map { it.catalogEntry() }
        strategies.forEach { (strategy, compact, label) ->
            val prompt = compose(catalog, strategy, compact)
            assertTrue(prompt.contains(heading(ToolFamily.CODING)), label)
            assertTrue(
                prompt.contains(SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT),
                "$label must contain the ENC-974 coding hint verbatim",
            )
            ToolFamily.CODING.activationTerms.forEach { term ->
                assertTrue(prompt.contains(term), "$label must contain activation term: $term")
            }
        }
    }

    @Test
    fun `memory hints render with every battery term on every path when gated on`() {
        strategies.forEach { (strategy, compact, label) ->
            val prompt = compose(memoryCatalog(), strategy, compact)
            assertTrue(prompt.contains(heading(ToolFamily.MEMORY)), label)
            ToolFamily.MEMORY.activationTerms.forEach { term ->
                assertTrue(prompt.contains(term), "$label must contain activation term: $term")
            }
            assertEquals(
                1,
                occurrences(prompt, heading(ToolFamily.MEMORY)),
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
        assertTrue(
            compactEnvelope.contains(heading(ToolFamily.MEMORY)),
            "compact envelope keeps the static hint",
        )

        val sdk = compose(memoryCatalog(), ToolCallStrategy.SDK_NATIVE, compact = false, chatId = "chat-42")
        assertFalse(sdk.contains("The current chat ID is"), "SDK-native never carried the chat-id line")
        assertTrue(sdk.contains(heading(ToolFamily.MEMORY)), "SDK-native gains the static memory hint")
    }

    @Test
    fun `memory hint replaces the deferred note without duplicating capability wording`() {
        val prompt = compose(memoryCatalog(), ToolCallStrategy.JSON_XML_ENVELOPE, compact = false, chatId = "chat-42")
        assertEquals(
            1,
            occurrences(
                prompt,
                "search your tools for ${ToolFamily.MEMORY.activationTerms.first()}",
            ),
        )
        assertFalse(prompt.contains("manage user memories"), "pre-975 deferred-note wording must be gone")
        assertFalse(prompt.contains("search past conversations"), "pre-975 deferred-note wording must be gone")
    }

    @Test
    fun `x companion hints render with every battery term on every path when gated on`() {
        strategies.forEach { (strategy, compact, label) ->
            val prompt = compose(xCompanionCatalog(), strategy, compact)
            assertTrue(prompt.contains(heading(ToolFamily.X_COMPANION)), label)
            ToolFamily.X_COMPANION.activationTerms.forEach { term ->
                assertTrue(prompt.contains(term), "$label must contain activation term: $term")
            }
        }
    }

    @Test
    fun `media hints render with every battery term on every path when gated on`() {
        strategies.forEach { (strategy, compact, label) ->
            val prompt = compose(fullMediaCatalog(), strategy, compact)
            assertTrue(prompt.contains(heading(ToolFamily.MEDIA)), label)
            ToolFamily.MEDIA.activationTerms.forEach { term ->
                assertTrue(prompt.contains(term), "$label must contain activation term: $term")
            }
        }
    }

    @Test
    fun `library hints render with every battery term on every path when gated on`() {
        strategies.forEach { (strategy, compact, label) ->
            val prompt = compose(libraryCatalog(), strategy, compact)
            assertTrue(prompt.contains(heading(ToolFamily.LIBRARY)), label)
            ToolFamily.LIBRARY.activationTerms.forEach { term ->
                assertTrue(prompt.contains(term), "$label must contain activation term: $term")
            }
        }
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
        listOf(
            Triple(ToolCallStrategy.JSON_XML_ENVELOPE, false, "envelope"),
            Triple(ToolCallStrategy.JSON_XML_ENVELOPE, true, "envelope-compact"),
            Triple(ToolCallStrategy.LITE_RT_NATIVE, false, "LiteRT"),
            Triple(ToolCallStrategy.SDK_NATIVE, false, "SDK-native"),
            Triple(ToolCallStrategy.SDK_NATIVE, true, "SDK-compact"),
        ).forEach { (strategy, compact, label) ->
            val prompt = compose(offCatalog, strategy, compact)
            ToolFamily.entries.forEach { family ->
                assertFalse(prompt.contains(heading(family)), "$label must not contain ${heading(family)} when gated off")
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
            *ToolFamily.entries.map { heading(it) }.toTypedArray(),
            "search your tools for ${ToolFamily.MEMORY.activationTerms.first()}",
            ToolFamily.X_COMPANION.activationTerms.first(),
            SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT,
        ).forEach { fragment ->
            assertFalse(volatile!!.contains(fragment), "volatile context must not contain: $fragment")
        }
    }

    private fun heading(family: ToolFamily): String =
        "# " + ToolFamilyHintRenderer.titleFor(family).uppercase(Locale.ROOT) + ":"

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
        ToolFamily.X_COMPANION.anchorToolNames.map { catalogEntry(it) }

    private fun fullMediaCatalog(): List<ToolCatalogEntry> =
        ToolFamily.MEDIA.anchorToolNames.map { catalogEntry(it) }

    private fun libraryCatalog(): List<ToolCatalogEntry> =
        ToolFamily.LIBRARY.anchorToolNames.map { catalogEntry(it) }
    @Test
    fun `coding hint points at the living contract file`() {
        assertTrue(
            SearchToolPromptComposer.CODING_TOOLS_HINT_TEXT.contains("read .enclave/living-contract.md"),
        )
    }

}
