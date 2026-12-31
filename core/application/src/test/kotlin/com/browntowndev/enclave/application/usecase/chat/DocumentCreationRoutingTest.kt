package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentUnconfirmedException
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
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
            skillFlags =
                ToolSkillFlags(
                    webSearchConfigured = false,
                    xSearchConfigured = false,
                ),
            cacDocumentPathActive = cacDocumentPathActive,
            imageHandling = ChatImageHandling.NONE,
            mediaTools = MediaToolSelection(imageTool = null, videoTool = null, musicTool = null),
        ).map { it.name }.toSet()

    @Test
    fun `library tools are eligible on both document paths`() {
        assertTrue(names(cacDocumentPathActive = true).containsAll(ToolDefinition.LIBRARY_TOOL_NAME_SET))
        assertTrue(names(cacDocumentPathActive = false).containsAll(ToolDefinition.LIBRARY_TOOL_NAME_SET))
    }

    @Test
    fun `every real tool is eligible under some configuration`() {
        val union = mutableSetOf<String>()
        listOf(true, false).forEach { cacActive ->
            union += eligibleTools(
                skillFlags =
                    ToolSkillFlags(
                        webSearchConfigured = true,
                        xSearchConfigured = true,
                        hasDeferredExtensions = true,
                    ),
                cacDocumentPathActive = cacActive,
                imageHandling = ChatImageHandling.TOOL,
                mediaTools =
                    MediaToolSelection(
                        imageTool = ToolDefinition.GENERATE_IMAGE,
                        videoTool = ToolDefinition.GENERATE_VIDEO,
                        musicTool = ToolDefinition.GENERATE_MUSIC,
                    ),
            ).map { it.name }
        }

        val excluded = ToolDefinition.ALL_TOOLS.map { it.name }.toSet() - union
        assertTrue(excluded.isEmpty(), "tools unreachable in every configuration: $excluded")
    }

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

    // ENC-1356: Live + pinned to CAC fails open on an unconfirmed probe
    // failure — never a silent reroute to docgen.
    @Test
    fun `live pinned coding chat fails open when the probe fails unconfirmed`() {
        val resolved =
            resolveCacDocumentPathActive(
                cacReachable = false,
                isLocalModel = false,
                sessionActivatedNames = setOf(ToolDefinition.START_CODING_SESSION.name),
                cacAccess = CacAccess.Live,
                cacConfirmedDown = false,
            )

        assertTrue(resolved)
    }

    // ENC-1356: Live + fresh chat where the probe is the only failing
    // input fails open; a real tool call surfaces any real error.
    @Test
    fun `live fresh chat fails open when the probe fails unconfirmed`() {
        val resolved =
            resolveCacDocumentPathActive(
                cacReachable = false,
                isLocalModel = false,
                sessionActivatedNames = emptySet(),
                cacAccess = CacAccess.Live,
                cacConfirmedDown = false,
            )

        assertTrue(resolved)
    }

    // ENC-1356: a confirmed-down verdict fails the turn at send time.
    @Test
    fun `confirmed down fails a live fresh chat instead of routing to docgen`() {
        val error =
            assertThrows(CacEnvironmentUnconfirmedException::class.java) {
                resolveCacDocumentPathActive(
                    cacReachable = false,
                    isLocalModel = false,
                    sessionActivatedNames = emptySet(),
                    cacAccess = CacAccess.Live,
                    cacConfirmedDown = true,
                )
            }

        assertTrue(error.message.orEmpty().contains("could not be confirmed"))
        assertFalse(error.message.orEmpty().contains("unreachable"))
    }

    @Test
    fun `confirmed down fails a live coding-pinned chat instead of routing to docgen`() {
        assertThrows(CacEnvironmentUnconfirmedException::class.java) {
            resolveCacDocumentPathActive(
                cacReachable = false,
                isLocalModel = false,
                sessionActivatedNames = setOf(ToolDefinition.START_CODING_SESSION.name),
                cacAccess = CacAccess.Live,
                cacConfirmedDown = true,
            )
        }
    }

    // ENC-1356 invariants: local models and docgen pins never take the
    // CAC path, and non-Live access never fails open to CAC.
    @Test
    fun `confirmed down never touches local or docgen-pinned chats`() {
        assertFalse(
            resolveCacDocumentPathActive(
                cacReachable = false,
                isLocalModel = true,
                sessionActivatedNames = emptySet(),
                cacAccess = CacAccess.Live,
                cacConfirmedDown = true,
            ),
        )
        assertFalse(
            resolveCacDocumentPathActive(
                cacReachable = false,
                isLocalModel = false,
                sessionActivatedNames = setOf(ToolDefinition.START_ARTIFACT.name),
                cacAccess = CacAccess.Live,
                cacConfirmedDown = true,
            ),
        )
    }

    // ENC-1356: NO_ENDPOINT is not a probe failure — with no resolved
    // endpoint there is nothing to fail open to.
    @Test
    fun `live fresh chat with no resolved endpoint stays on the docgen path`() {
        assertFalse(
            resolveCacDocumentPathActive(
                cacReachable = false,
                isLocalModel = false,
                sessionActivatedNames = emptySet(),
                cacAccess = CacAccess.Live,
                cacConfirmedDown = false,
                cacEndpointResolved = false,
            ),
        )
    }

    @Test
    fun `non-live access stays on the docgen path`() {
        assertFalse(
            resolveCacDocumentPathActive(
                cacReachable = false,
                isLocalModel = false,
                sessionActivatedNames = emptySet(),
                cacAccess = CacAccess.Paywall,
                cacConfirmedDown = false,
            ),
        )
    }
}
