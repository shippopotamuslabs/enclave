package com.browntowndev.enclave.domain.model.cac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LivingDocumentContractTest {
    @Test
    fun contractPath_isPinned() {
        assertEquals(".enclave/living-contract.md", LivingDocumentContract.CONTRACT_PATH)
    }

    @Test
    fun contractText_namesBridgeAndForbiddenStorage() {
        val text = LivingDocumentContract.CONTRACT_TEXT.replace("\n", " ")

        assertTrue(text.contains("window.CACBridge.getState()"))
        assertTrue(text.contains("window.CACBridge.setState(state)"))
        assertTrue(text.contains("JSON object"))
        assertTrue(text.contains("512KB"))
        for (forbidden in listOf("localStorage", "sessionStorage", "indexedDB", "openDatabase", "document.cookie", "caches")) {
            assertTrue(text.contains(forbidden), forbidden)
        }
        assertTrue(text.contains("Never invent"))
    }

    @Test
    fun contractText_statesSingleFileSchemaOutboxAndKeyStability() {
        val text = LivingDocumentContract.CONTRACT_TEXT

        assertTrue(text.contains("One self-contained file"))
        assertTrue(text.contains("data-cac-state-schema"))
        assertTrue(text.contains("outbox/outbox-manifest.json"))
        assertTrue(text.contains("{\"version\":1,\"items\":[{\"filename\""))
        assertTrue(text.contains("\"replaces_item_id\""))
        assertTrue(text.contains("Renaming a key"))
        assertTrue(text.contains("orphans saved state"))
    }

    @Test
    fun contractText_generalDeliverablesPrecedeHtmlAnnex() {
        val text = LivingDocumentContract.CONTRACT_TEXT
        val generalStart = text.indexOf("## Deliverables and updates")
        val annexStart = text.indexOf("## Annex: living HTML documents")

        assertTrue(generalStart >= 0, text)
        assertTrue(annexStart > generalStart, text)
        val general = text.substring(0, annexStart)
        assertTrue(general.contains("host machinery"))
        assertTrue(general.contains("talk only about the work and the deliverable"))
        assertTrue(general.contains("Move finished deliverables into outbox/"))
        assertTrue(general.contains("outbox/outbox-manifest.json"))
        assertFalse(general.contains("window.CACBridge"), "bridge rules belong to the HTML annex")
        assertTrue(text.substring(annexStart).contains("window.CACBridge.getState()"))
    }

    @Test
    fun sessionContextText_isNullWithoutReplacement() {
        assertNull(LivingDocumentContract.sessionContextText(null))
        assertNull(LivingDocumentContract.sessionContextText(LivingDocumentEditContext("  ", "{}", "{}")))
        assertNull(LivingDocumentContract.sessionContextText(LivingDocumentEditContext("\n", "{}", "{}")))
    }

    @Test
    fun sessionContextText_carriesReplacementStateAndSchema() {
        val context =
            LivingDocumentContract.sessionContextText(
                LivingDocumentEditContext(
                    "item-9",
                    "{\"done\":true}",
                    "{\"version\":1,\"keys\":{}}",
                ),
            )

        assertEquals(
            "\n## This session replaces a document\n" +
                "- replaces_item_id: item-9\n" +
                "- Current saved state:\n" +
                "```json\n" +
                "{\"done\":true}\n" +
                "```\n" +
                "- Existing schema:\n" +
                "```json\n" +
                "{\"version\":1,\"keys\":{}}\n" +
                "```\n" +
                "Keep the keys above unless you declare the change in the manifest " +
                "migrations (drops, renames, defaults). Load-code migration alone " +
                "does not pass the publish gate.\n",
            context,
        )
    }

    @Test
    fun sessionContextText_carriesDocumentTitle() {
        val text =
            LivingDocumentContract.sessionContextText(
                LivingDocumentEditContext("item-9", null, null, title = "My Budget"),
            )

        assertTrue(text.orEmpty().contains("- Document title: My Budget"))
    }

    @Test
    fun fileContentFor_appendsContextAfterBaseContract() {
        val content =
            LivingDocumentContract.fileContentFor(
                LivingDocumentEditContext("item-9", "{\"done\":true}", null),
            )

        assertTrue(content.startsWith(LivingDocumentContract.CONTRACT_TEXT))
        assertTrue(content.contains("- replaces_item_id: item-9"))
        assertEquals(LivingDocumentContract.CONTRACT_TEXT, LivingDocumentContract.fileContentFor(null))
    }

    @Test
    fun `blank state and schema lines are omitted`() {
        val text =
            LivingDocumentContract.sessionContextText(
                LivingDocumentEditContext("item-1", "  ", null),
            )

        assertTrue(text.orEmpty().contains("replaces_item_id: item-1"))
        assertFalse(text.orEmpty().contains("Current saved state"))
        assertFalse(text.orEmpty().contains("Existing schema"))
    }

    @Test
    fun `oversized saved state is omitted with a note and json is fenced`() {
        val oversized = "x".repeat(LivingDocumentContract.MAX_CONTEXT_JSON_CHARS + 1)
        val text =
            LivingDocumentContract.sessionContextText(
                LivingDocumentEditContext("item-1", oversized, "{\"version\":1}"),
            )

        assertTrue(text.orEmpty().contains("(omitted: exceeds the 512KB guidance limit)"))
        assertTrue(text.orEmpty().contains("```json"))
        assertFalse(text.orEmpty().contains(oversized))
    }

    @Test
    fun `file content for no context is the base text`() {
        assertEquals(LivingDocumentContract.CONTRACT_TEXT, LivingDocumentContract.fileContentFor(null))
        assertEquals(
            LivingDocumentContract.CONTRACT_TEXT,
            LivingDocumentContract.fileContentFor(LivingDocumentEditContext("")),
        )
    }
}
