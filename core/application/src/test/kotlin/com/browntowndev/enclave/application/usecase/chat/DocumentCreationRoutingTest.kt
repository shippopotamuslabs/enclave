package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1092 availability switch: exactly one document path per turn.
 * CAC active → coding tools only. CAC inactive or local model → the
 * docgen artifact tools only. A route activated in a prior turn stays
 * pinned for the chat (no silent mid-document swap).
 */
class DocumentCreationRoutingTest {
    private val artifactNames =
        setOf(
            ToolDefinition.START_ARTIFACT.name,
            ToolDefinition.APPEND_BLOCKS.name,
            ToolDefinition.SEARCH_CURRENT_ARTIFACT.name,
        )
    private val codingNames = ToolDefinition.CODING_TOOL_NAME_SET

    private fun names(cacDocumentPathActive: Boolean): Set<String> =
        eligibleTools(
            webSearchConfigured = false,
            xSearchConfigured = false,
            cacDocumentPathActive = cacDocumentPathActive,
            imageHandling = ChatImageHandling.NONE,
            mediaTools = MediaToolSelection(imageTool = null, videoTool = null, musicTool = null),
        ).map { it.name }.toSet()

    @Test
    fun `cac path active gets coding tools and no artifact tools`() {
        val toolNames = names(cacDocumentPathActive = true)

        assertTrue(toolNames.containsAll(codingNames))
        assertFalse(toolNames.any { it in artifactNames })
    }

    @Test
    fun `cac path inactive gets artifact tools and no coding tools`() {
        val toolNames = names(cacDocumentPathActive = false)

        assertTrue(toolNames.containsAll(artifactNames))
        assertFalse(toolNames.any { it in codingNames })
    }

    @Test
    fun `fresh chat evaluates reachability and locality`() {
        assertTrue(
            resolveCacDocumentPathActive(cacReachable = true, isLocalModel = false, sessionActivatedNames = emptySet()),
        )
        assertFalse(
            resolveCacDocumentPathActive(cacReachable = true, isLocalModel = true, sessionActivatedNames = emptySet()),
        )
        assertFalse(
            resolveCacDocumentPathActive(cacReachable = false, isLocalModel = false, sessionActivatedNames = emptySet()),
        )
    }

    @Test
    fun `prior coding activation pins cac path even when reachability drops`() {
        val resolved =
            resolveCacDocumentPathActive(
                cacReachable = false,
                isLocalModel = false,
                sessionActivatedNames = setOf(ToolDefinition.START_CODING_SESSION.name),
            )

        assertTrue(resolved)
    }

    @Test
    fun `prior artifact activation pins fallback even when cac comes back`() {
        val resolved =
            resolveCacDocumentPathActive(
                cacReachable = true,
                isLocalModel = false,
                sessionActivatedNames = setOf(ToolDefinition.START_ARTIFACT.name),
            )

        assertFalse(resolved)
    }
}
