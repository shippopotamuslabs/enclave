package com.browntowndev.enclave.domain.model.cac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LivingDocumentContractTest {
    @Test
    fun contractText_namesBridgeAndForbiddenStorage() {
        val text = LivingDocumentContract.CONTRACT_TEXT

        assertTrue(text.contains("window.CACBridge.getState()"))
        assertTrue(text.contains("window.CACBridge.setState(state)"))
        assertTrue(text.contains("one\n  JSON object"))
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
        assertTrue(text.contains("replaces_item_id"))
        assertTrue(text.contains("Renaming a key"))
        assertTrue(text.contains("orphans saved state"))
    }

    @Test
    fun sessionContextText_isNullWithoutReplacement() {
        assertNull(LivingDocumentContract.sessionContextText(null, "{}", "{}"))
        assertNull(LivingDocumentContract.sessionContextText("  ", "{}", "{}"))
    }

    @Test
    fun sessionContextText_carriesReplacementStateAndSchema() {
        val context =
            LivingDocumentContract.sessionContextText(
                replacesItemId = "item-9",
                currentStateJson = "{\"done\":true}",
                schemaJson = "{\"version\":1,\"keys\":{}}",
            )

        assertEquals(
            "\n## This session replaces a document\n" +
                "- replaces_item_id: item-9\n" +
                "- Current saved state: {\"done\":true}\n" +
                "- Existing schema: {\"version\":1,\"keys\":{}}\n" +
                "Keep the keys above unless you migrate them in load code and declare " +
                "the migrations in the manifest entry.\n",
            context,
        )
    }

    @Test
    fun fileContentFor_appendsContextAfterBaseContract() {
        val content = LivingDocumentContract.fileContentFor("CTX")

        assertTrue(content.startsWith(LivingDocumentContract.CONTRACT_TEXT))
        assertTrue(content.endsWith("CTX"))
        assertEquals(LivingDocumentContract.CONTRACT_TEXT, LivingDocumentContract.fileContentFor(null))
    }
}
