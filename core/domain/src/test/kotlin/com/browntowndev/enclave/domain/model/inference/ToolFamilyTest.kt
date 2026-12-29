package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.util.ToolDiscoveryInstruction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-975/978 tool-family gating: each family is present exactly when one
 * of its anchors is in the catalog. The activation terms asserted here are
 * the exact BM25 battery queries in HiddenFamilyToolSearchBatteryTest
 * (infrastructure/data), which reads them from [ToolFamily]. Hint titles,
 * prose, and per-path rendering are pinned in infrastructure:inference.
 */
class ToolFamilyTest {
    @Test
    fun `pins exactly the five families in order with their anchors`() {
        assertEquals(
            listOf(ToolFamily.CODING, ToolFamily.MEMORY, ToolFamily.X_COMPANION, ToolFamily.MEDIA, ToolFamily.LIBRARY),
            ToolFamily.entries.toList(),
        )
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
                listOf(
                    ToolDefinition.SEARCH_LIBRARY.name,
                    ToolDefinition.LIST_LIBRARY_DOCUMENTS.name,
                    ToolDefinition.ATTACH_LIBRARY_DOCUMENT.name,
                ),
            ),
            ToolFamily.entries.map { it.anchorToolNames },
        )
    }

    @Test
    fun `pins activation term literals in order`() {
        assertEquals(
            listOf(ToolDiscoveryInstruction.CODING_DISCOVERY_QUERY),
            ToolFamily.CODING.activationTerms,
        )
        assertEquals(
            listOf(
                "manage memories",
                "search chat history",
                "search messages in a specific chat",
                "get surrounding message context",
            ),
            ToolFamily.MEMORY.activationTerms,
        )
        assertEquals(
            listOf(
                "fetch a full X thread",
                "see what is trending",
                "list a user's recent tweets",
                "search mentions of a user",
            ),
            ToolFamily.X_COMPANION.activationTerms,
        )
        assertEquals(
            listOf(
                "generate an image",
                "generate a video",
                "generate music",
            ),
            ToolFamily.MEDIA.activationTerms,
        )
        assertEquals(
            listOf(
                "search for a saved document",
                "list my recent documents",
                "attach a library document to this chat",
            ),
            ToolFamily.LIBRARY.activationTerms,
        )
    }

    @Test
    fun `gates nothing without anchors`() {
        assertTrue(ToolFamily.familiesIn(emptyList()).isEmpty())
        assertTrue(
            ToolFamily
                .familiesIn(
                    toolCatalog =
                        listOf(
                            catalogEntry(ToolDefinition.SEARCH_TOOLS.name),
                            catalogEntry(ToolDefinition.WEB_SEARCH.name),
                        ),
                ).isEmpty(),
        )
    }

    @Test
    fun `a single anchor gates its family on`() {
        ToolFamily.entries.forEach { family ->
            family.anchorToolNames.forEach { anchor ->
                val gated = ToolFamily.familiesIn(listOf(catalogEntry(anchor)))
                assertEquals(
                    listOf(family),
                    gated.map { it.first },
                    "anchor $anchor alone must gate ${family.name} on",
                )
                assertEquals(setOf(anchor), gated.single().second)
            }
        }
    }

    @Test
    fun `x_search alone does not gate the x companion family`() {
        assertTrue(
            ToolFamily.familiesIn(listOf(catalogEntry(ToolDefinition.X_SEARCH.name))).isEmpty(),
            "X_SEARCH is deliberately not an X_COMPANION anchor",
        )
        assertEquals(
            emptySet<String>(),
            ToolFamily.X_COMPANION.presentAnchorsIn(setOf(ToolDefinition.X_SEARCH.name)),
        )
    }

    @Test
    fun `full catalog gates all five families in enum order`() {
        val fullCatalog =
            ToolFamily.entries.flatMap { family ->
                family.anchorToolNames.map { catalogEntry(it) }
            }
        val gated = ToolFamily.familiesIn(fullCatalog)
        assertEquals(ToolFamily.entries.toList(), gated.map { it.first })
        gated.forEach { (family, presentAnchors) ->
            assertEquals(family.anchorToolNames.toSet(), presentAnchors)
        }
    }

    @Test
    fun `media present anchors subset to the catalog`() {
        val onlyMusic =
            ToolFamily.MEDIA.presentAnchorsIn(
                setOf(ToolDefinition.GENERATE_MUSIC.name, ToolDefinition.WEB_SEARCH.name),
            )
        assertEquals(setOf(ToolDefinition.GENERATE_MUSIC.name), onlyMusic)
        val imageAndVideo =
            ToolFamily.familiesIn(
                listOf(
                    catalogEntry(ToolDefinition.GENERATE_VIDEO.name),
                    catalogEntry(ToolDefinition.GENERATE_IMAGE.name),
                ),
            )
        assertEquals(listOf(ToolFamily.MEDIA), imageAndVideo.map { it.first })
        assertEquals(
            setOf(ToolDefinition.GENERATE_IMAGE.name, ToolDefinition.GENERATE_VIDEO.name),
            imageAndVideo.single().second,
        )
    }

    private fun catalogEntry(name: String): ToolCatalogEntry =
        ToolCatalogEntry(name = name, description = "$name description", disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND)
}
