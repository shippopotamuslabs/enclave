package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.EndpointProbeResult
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import org.junit.jupiter.api.Assertions.assertEquals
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
        assertEquals(
            CacDocumentPathVerdict.CAC,
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.REACHABLE_LIVE,
                isLocalModel = false,
                sessionActivatedNames = emptySet(),
            ),
        )
        assertEquals(
            CacDocumentPathVerdict.DOCGEN,
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.REACHABLE_LIVE,
                isLocalModel = true,
                sessionActivatedNames = emptySet(),
            ),
        )
        assertEquals(
            CacDocumentPathVerdict.DOCGEN,
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.UNREACHABLE_LIVE,
                isLocalModel = false,
                sessionActivatedNames = emptySet(),
            ),
        )
    }

    @Test
    fun `prior coding activation pins cac path even when reachability drops`() {
        val resolved =
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.UNREACHABLE_LIVE,
                isLocalModel = false,
                sessionActivatedNames = setOf(ToolDefinition.START_CODING_SESSION.name),
            )

        assertEquals(CacDocumentPathVerdict.CAC, resolved)
    }

    @Test
    fun `prior artifact activation pins fallback even when cac comes back`() {
        val resolved =
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.REACHABLE_LIVE,
                isLocalModel = false,
                sessionActivatedNames = setOf(ToolDefinition.START_ARTIFACT.name),
            )

        assertEquals(CacDocumentPathVerdict.DOCGEN, resolved)
    }

    // ENC-1356: Live + pinned to CAC fails open on an unconfirmed probe
    // failure — never a silent reroute to docgen.
    @Test
    fun `live pinned coding chat fails open when the probe fails unconfirmed`() {
        val resolved =
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.UNREACHABLE_LIVE,
                isLocalModel = false,
                sessionActivatedNames = setOf(ToolDefinition.START_CODING_SESSION.name),
                cacAccess = CacAccess.Live,
            )

        assertEquals(CacDocumentPathVerdict.CAC, resolved)
    }

    // ENC-1356: Live + fresh chat where the probe is the only failing
    // input fails open; a real tool call surfaces any real error.
    @Test
    fun `live fresh chat fails open when the probe fails unconfirmed`() {
        val resolved =
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.UNREACHABLE_LIVE,
                isLocalModel = false,
                sessionActivatedNames = emptySet(),
                cacAccess = CacAccess.Live,
            )

        assertEquals(CacDocumentPathVerdict.CAC, resolved)
    }

    // ENC-1356: a confirmed-down verdict fails the turn at send time.
    @Test
    fun `confirmed down fails a live fresh chat instead of routing to docgen`() {
        val verdict =
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.UNREACHABLE_CONFIRMED_LIVE,
                isLocalModel = false,
                sessionActivatedNames = emptySet(),
                cacAccess = CacAccess.Live,
            )

        assertEquals(CacDocumentPathVerdict.CONFIRMED_DOWN, verdict)
    }

    @Test
    fun `confirmed down fails a live coding-pinned chat instead of routing to docgen`() {
        val verdict =
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.UNREACHABLE_CONFIRMED_LIVE,
                isLocalModel = false,
                sessionActivatedNames = setOf(ToolDefinition.START_CODING_SESSION.name),
                cacAccess = CacAccess.Live,
            )

        assertEquals(CacDocumentPathVerdict.CONFIRMED_DOWN, verdict)
    }

    // ENC-1356 invariants: local models and docgen pins never take the
    // CAC path, and non-Live access never fails open to CAC.
    @Test
    fun `confirmed down never touches local or docgen-pinned chats`() {
        assertEquals(
            CacDocumentPathVerdict.DOCGEN,
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.UNREACHABLE_CONFIRMED_LIVE,
                isLocalModel = true,
                sessionActivatedNames = emptySet(),
                cacAccess = CacAccess.Live,
            ),
        )
        assertEquals(
            CacDocumentPathVerdict.DOCGEN,
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.UNREACHABLE_CONFIRMED_LIVE,
                isLocalModel = false,
                sessionActivatedNames = setOf(ToolDefinition.START_ARTIFACT.name),
                cacAccess = CacAccess.Live,
            ),
        )
    }

    // ENC-1356: locality wins over a coding pin, so a confirmed-down
    // verdict never fails a local turn even when the chat is pinned.
    @Test
    fun `confirmed down never touches a coding-pinned local chat`() {
        assertEquals(
            CacDocumentPathVerdict.DOCGEN,
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.UNREACHABLE_CONFIRMED_LIVE,
                isLocalModel = true,
                sessionActivatedNames = setOf(ToolDefinition.START_CODING_SESSION.name),
                cacAccess = CacAccess.Live,
            ),
        )
    }

    // ENC-1356: NO_ENDPOINT is not a probe failure — with no resolved
    // endpoint there is nothing to fail open to.
    @Test
    fun `live fresh chat with no resolved endpoint stays on the docgen path`() {
        assertEquals(
            CacDocumentPathVerdict.DOCGEN,
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.NO_ENDPOINT,
                isLocalModel = false,
                sessionActivatedNames = emptySet(),
                cacAccess = CacAccess.Live,
            ),
        )
    }

    // ENC-1356 correction: when both families are pinned, the coding
    // pin wins over the artifact pin, as before the correction pass.
    @Test
    fun `both families pinned routes to cac on a reachable live probe`() {
        val verdict =
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.REACHABLE_LIVE,
                isLocalModel = false,
                sessionActivatedNames =
                    setOf(
                        ToolDefinition.START_ARTIFACT.name,
                        ToolDefinition.START_CODING_SESSION.name,
                    ),
                cacAccess = CacAccess.Live,
            )

        assertEquals(CacDocumentPathVerdict.CAC, verdict)
    }

    @Test
    fun `both families pinned fails a confirmed-down live turn`() {
        val verdict =
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.UNREACHABLE_CONFIRMED_LIVE,
                isLocalModel = false,
                sessionActivatedNames =
                    setOf(
                        ToolDefinition.START_ARTIFACT.name,
                        ToolDefinition.START_CODING_SESSION.name,
                    ),
                cacAccess = CacAccess.Live,
            )

        assertEquals(CacDocumentPathVerdict.CONFIRMED_DOWN, verdict)
    }

    @Test
    fun `non-live access stays on the docgen path`() {
        assertEquals(
            CacDocumentPathVerdict.DOCGEN,
            resolveCacDocumentPathVerdict(
                cacProbeResult = EndpointProbeResult.UNREACHABLE_LIVE,
                isLocalModel = false,
                sessionActivatedNames = emptySet(),
                cacAccess = CacAccess.Paywall,
            ),
        )
    }
}
