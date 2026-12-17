package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-975 family-registry rendering: each hint appears exactly when one of
 * its anchors is in the catalog. The activation terms asserted here are the
 * exact BM25 battery queries in HiddenFamilyToolSearchBatteryTest
 * (infrastructure/data), which reads them from this registry. Composer
 * per-path rendering (strategies, compaction, chat-id line, volatile
 * exclusion) is pinned in :core:application.
 */
class ToolFamilyPromptHintsTest {
    @Test
    fun `registry pins exactly the four families with their anchors and titles`() {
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
            listOf("Coding tools", "Conversation memory tools", "X companion tools", "Media generation tools"),
            ToolFamilyPromptHints.ALL.map { it.title },
        )
    }

    @Test
    fun `named anchor lists match the registry anchors`() {
        assertEquals(
            listOf(ToolDefinition.SEARCH_CHAT_HISTORY.name),
            ToolFamilyPromptHints.MEMORY_TOOL_NAMES,
        )
        assertEquals(
            listOf(
                ToolDefinition.X_GET_THREAD.name,
                ToolDefinition.X_TRENDING.name,
                ToolDefinition.X_USER_TWEETS.name,
                ToolDefinition.X_MENTION_SEARCH.name,
            ),
            ToolFamilyPromptHints.X_COMPANION_TOOL_NAMES,
        )
        assertEquals(
            ToolFamilyPromptHints.MEDIA_KINDS.map { it.toolName },
            ToolFamilyPromptHints.MEDIA_TOOL_NAMES,
        )
        assertEquals(
            ToolFamilyPromptHints.MEDIA_KINDS.map { it.activationTerm },
            ToolFamilyPromptHints.MEDIA_ACTIVATION_TERMS,
        )
    }

    @Test
    fun `registry blocks render nothing without anchors`() {
        assertTrue(ToolFamilyPromptHints.blocksForCatalog(emptyList()).isEmpty())
        assertTrue(
            ToolFamilyPromptHints.blocksForCatalog(
                toolCatalog =
                    listOf(
                        catalogEntry(ToolDefinition.SEARCH_TOOLS.name),
                        catalogEntry(ToolDefinition.WEB_SEARCH.name),
                    ),
            ).isEmpty(),
        )
    }

    @Test
    fun `coding block renders the coding hint verbatim when gated on`() {
        val blocks = ToolFamilyPromptHints.blocksForCatalog(codingCatalog())
        assertEquals(1, blocks.size)
        assertEquals(ToolFamilyPromptHints.CODING_FAMILY_ID, blocks.single().familyId)
        assertEquals(title(ToolFamilyPromptHints.CODING_FAMILY_ID), blocks.single().title)
        assertEquals(ToolFamilyPromptHints.CODING_HINT_TEXT, blocks.single().text)
    }

    @Test
    fun `memory block is a single static block naming every activation term`() {
        val blocks = ToolFamilyPromptHints.blocksForCatalog(memoryCatalog())
        assertEquals(1, blocks.size)
        assertEquals(ToolFamilyPromptHints.MEMORY_FAMILY_ID, blocks.single().familyId)
        assertEquals(title(ToolFamilyPromptHints.MEMORY_FAMILY_ID), blocks.single().title)
        assertEquals(ToolFamilyPromptHints.MEMORY_HINT_TEXT, blocks.single().text)
        ToolFamilyPromptHints.MEMORY_ACTIVATION_TERMS.forEach { term ->
            assertTrue(blocks.single().text.contains(term), "memory hint must contain activation term: $term")
        }
        assertFalse(
            blocks.single().text.contains("The current chat ID is"),
            "domain rendering is static; the composer appends the volatile chat-id line",
        )
    }

    @Test
    fun `x hint gates on any companion anchor`() {
        ToolFamilyPromptHints.X_COMPANION_TOOL_NAMES.forEach { anchor ->
            val blocks = ToolFamilyPromptHints.blocksForCatalog(listOf(catalogEntry(anchor)))
            assertEquals(1, blocks.size, "anchor $anchor alone must gate the X family on")
            assertEquals(
                ToolFamilyPromptHints.X_FAMILY_ID,
                blocks.single().familyId,
                "anchor $anchor must render the X hint",
            )
            assertEquals(title(ToolFamilyPromptHints.X_FAMILY_ID), blocks.single().title)
            ToolFamilyPromptHints.X_ACTIVATION_TERMS.forEach { term ->
                assertTrue(blocks.single().text.contains(term), "x hint must contain activation term: $term")
            }
        }
    }

    @Test
    fun `media hint names only the kinds present in the catalog`() {
        ToolFamilyPromptHints.MEDIA_KINDS.forEach { presentKind ->
            val block = ToolFamilyPromptHints.blocksForCatalog(listOf(catalogEntry(presentKind.toolName))).single()
            assertEquals(ToolFamilyPromptHints.MEDIA_FAMILY_ID, block.familyId)
            assertEquals(title(ToolFamilyPromptHints.MEDIA_FAMILY_ID), block.title)
            assertTrue(block.text.contains(presentKind.activationTerm), "media hint must name ${presentKind.toolName}")
            assertTrue(block.text.contains(presentKind.kindNoun), "media hint must use noun ${presentKind.kindNoun}")
            ToolFamilyPromptHints.MEDIA_KINDS.filter { it != presentKind }.forEach { absentKind ->
                assertFalse(
                    block.text.contains(absentKind.activationTerm),
                    "media hint must not name absent kind ${absentKind.toolName}",
                )
                assertFalse(
                    block.text.contains(absentKind.kindNoun),
                    "media hint must not use absent noun ${absentKind.kindNoun}",
                )
            }
        }
    }

    @Test
    fun `registry activation terms are verbatim substrings of their rendered blocks`() {
        val fullCatalog =
            codingCatalog() +
                memoryCatalog() +
                xCompanionCatalog() +
                fullMediaCatalog()
        val blocks = ToolFamilyPromptHints.blocksForCatalog(fullCatalog)
        assertEquals(4, blocks.size)
        ToolFamilyPromptHints.ALL.forEachIndexed { index, hint ->
            assertEquals(hint.id, blocks[index].familyId, "block $index must be family ${hint.id}")
            assertEquals(hint.title, blocks[index].title, "block $index must be titled ${hint.title}")
            hint.activationTerms.forEach { term ->
                assertTrue(blocks[index].text.contains(term), "${hint.id} hint must contain activation term: $term")
            }
        }
    }

    private fun title(familyId: String): String =
        ToolFamilyPromptHints.ALL.first { it.id == familyId }.title

    private fun catalogEntry(name: String): ToolCatalogEntry =
        ToolCatalogEntry(name = name, description = "$name description", disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND)

    private fun codingCatalog(): List<ToolCatalogEntry> =
        ToolDefinition.CODING_TOOLS.map { catalogEntry(it.name) }

    private fun memoryCatalog(): List<ToolCatalogEntry> =
        listOf(
            catalogEntry(ToolDefinition.SEARCH_CHAT_HISTORY.name),
            catalogEntry(ToolDefinition.SEARCH_CHAT.name),
            catalogEntry(ToolDefinition.GET_MESSAGE_CONTEXT.name),
            catalogEntry(ToolDefinition.MANAGE_MEMORIES.name),
        )

    private fun xCompanionCatalog(): List<ToolCatalogEntry> =
        ToolFamilyPromptHints.X_COMPANION_TOOL_NAMES.map { catalogEntry(it) }

    private fun fullMediaCatalog(): List<ToolCatalogEntry> =
        ToolFamilyPromptHints.MEDIA_TOOL_NAMES.map { catalogEntry(it) }
}
