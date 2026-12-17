package com.browntowndev.enclave.domain.search

import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolDisclosureMode
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolSearchDocumentFactoryTest {
    @Test
    fun `catalog aliases land in searchable text`() {
        val webDoc = ToolDefinition.WEB_SEARCH.catalogEntry().toSearchDocument()
        assertTrue(webDoc.searchableText.contains("websearch"), "web_search alias searchable: ${webDoc.searchableText}")

        val codingDoc = ToolDefinition.START_CODING_SESSION.toSearchDocument()
        assertTrue(codingDoc.searchableText.contains("cloud"), "coding alias tokens searchable: ${codingDoc.searchableText}")
        assertTrue(codingDoc.searchableText.contains("enclave"), "coding alias tokens searchable: ${codingDoc.searchableText}")

        val entry =
            ToolCatalogEntry(
                name = "widget",
                description = "A widget",
                disclosureMode = ToolDisclosureMode.DISCLOSE_ON_DEMAND,
                catalogAliases = listOf("zebra_alias"),
            )
        val doc = entry.toSearchDocument()
        assertTrue(doc.searchableText.contains("zebra"), "alias token in: ${doc.searchableText}")
        assertTrue(doc.searchableText.contains("alias"), "alias token in: ${doc.searchableText}")
    }
}
