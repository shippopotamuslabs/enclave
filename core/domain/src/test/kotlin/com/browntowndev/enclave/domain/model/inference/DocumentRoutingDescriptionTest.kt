package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DocumentRoutingDescriptionTest {
    @Test
    fun startArtifact_isScopedAsOfflineFallback() {
        val description = ToolDefinition.START_ARTIFACT.description

        assertTrue(description.contains("offline fallback"))
        assertFalse(
            description.contains("Use when they ask to make or write a document, report, plan, PDF, or Word file"),
        )
    }

    @Test
    fun startArtifact_neverClaimsAllDocumentRequests() {
        val description = ToolDefinition.START_ARTIFACT.description

        assertTrue(
            description.contains("only when no coding tools are available"),
        )
    }

    @Test
    fun startCodingSession_declaresListEnvironmentsPrerequisiteWithoutGuessingSlugs() {
        val description = ToolDefinition.START_CODING_SESSION.description

        assertTrue(ToolDefinition.LIST_CODING_ENVIRONMENTS.name in ToolDefinition.START_CODING_SESSION.prerequisites)
        assertFalse(description.contains("python-documents-data"))
        assertFalse(description.contains("node-typescript"))
        assertFalse(description.contains("outbox/"))
        assertTrue(description.contains("read .enclave/living-contract.md"))
        assertFalse(description.contains("list_coding_environments first"))
    }
}
