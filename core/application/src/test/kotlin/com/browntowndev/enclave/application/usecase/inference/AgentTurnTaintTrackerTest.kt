package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AgentTurnTaintTrackerTest {
    @Test
    fun `taint sets keep their exact pre-ENC-985 membership`() {
        // Security-critical sets: ENC-985 only changed how they are composed
        // (from ToolDefinition family groupings), never who is in them.
        assertEquals(
            setOf("search_chat_history", "search_chat", "get_message_context", "manage_memories"),
            AgentTurnTaintTracker.PRIVATE_VAULT_TOOLS,
        )
        assertEquals(
            setOf(
                "web_search",
                "web_extract",
                "search_x_recent",
                "x_get_thread",
                "x_trending",
                "x_user_tweets",
                "x_mention_search",
                "read_context_reference",
                "run_command",
                "read_file",
                "read_process_log",
            ),
            AgentTurnTaintTracker.UNTRUSTED_EXTERNAL_TOOLS,
        )
        assertEquals(
            setOf(
                "web_search",
                "web_extract",
                "search_x_recent",
                "x_get_thread",
                "x_trending",
                "x_user_tweets",
                "x_mention_search",
                "generate_image",
                "generate_video",
                "generate_music",
            ),
            AgentTurnTaintTracker.OUTBOUND_NETWORK_TOOLS,
        )
    }

    @Test
    fun `requiresOutboundConfirmation is false when only untrusted or only vault read occurred`() {
        val untrustedOnly = AgentTurnTaintTracker()
        untrustedOnly.recordToolCompleted(ToolDefinition.WEB_SEARCH.name)
        assertTrue(untrustedOnly.hasUntrustedExternalContent)
        assertFalse(untrustedOnly.hasPrivateVaultRead)
        AgentTurnTaintTracker.OUTBOUND_NETWORK_TOOLS.forEach { toolName ->
            assertFalse(untrustedOnly.requiresOutboundConfirmation(toolName))
        }

        val vaultOnly = AgentTurnTaintTracker()
        vaultOnly.recordToolCompleted(ToolDefinition.SEARCH_CHAT_HISTORY.name)
        assertFalse(vaultOnly.hasUntrustedExternalContent)
        assertTrue(vaultOnly.hasPrivateVaultRead)
        AgentTurnTaintTracker.OUTBOUND_NETWORK_TOOLS.forEach { toolName ->
            assertFalse(vaultOnly.requiresOutboundConfirmation(toolName))
        }
    }

    @Test
    fun `requiresOutboundConfirmation is true for all outbound tools once both untrusted and vault read occur`() {
        val tracker = AgentTurnTaintTracker()
        tracker.recordToolCompleted(ToolDefinition.WEB_EXTRACT.name)
        tracker.recordToolCompleted(ToolDefinition.MANAGE_MEMORIES.name)

        AgentTurnTaintTracker.OUTBOUND_NETWORK_TOOLS.forEach { toolName ->
            assertTrue(tracker.requiresOutboundConfirmation(toolName), "Expected confirmation for $toolName")
        }

        assertFalse(tracker.requiresOutboundConfirmation(ToolDefinition.SEARCH_CHAT.name))
        assertFalse(tracker.requiresOutboundConfirmation(ToolDefinition.START_ARTIFACT.name))
    }

    @Test
    fun `reset clears both untrusted and private vault taint flags`() {
        val tracker = AgentTurnTaintTracker()
        tracker.markUntrustedExternalContent()
        tracker.markPrivateVaultRead()
        assertTrue(tracker.requiresOutboundConfirmation(ToolDefinition.WEB_EXTRACT.name))

        tracker.reset()

        assertFalse(tracker.hasUntrustedExternalContent)
        assertFalse(tracker.hasPrivateVaultRead)
        assertFalse(tracker.requiresOutboundConfirmation(ToolDefinition.WEB_EXTRACT.name))
    }

    @Test
    fun `read-side coding tools mark untrusted content but the family stays out of the outbound set`() {
        val tracker = AgentTurnTaintTracker()

        tracker.recordToolCompleted(ToolDefinition.RUN_COMMAND.name)
        assertTrue(tracker.hasUntrustedExternalContent)
        tracker.recordToolCompleted(ToolDefinition.READ_FILE.name)
        tracker.recordToolCompleted(ToolDefinition.READ_PROCESS_LOG.name)
        assertTrue(tracker.hasUntrustedExternalContent)

        // ENC-395 decision: coding tools are not confirmation-gated as outbound
        // traffic (user's own daemon; session start is gate-confirmed).
        assertFalse(tracker.isOutboundTool(ToolDefinition.RUN_COMMAND.name))
        assertFalse(tracker.isOutboundTool(ToolDefinition.READ_FILE.name))
        assertFalse(tracker.isOutboundTool(ToolDefinition.SET_CODING_TODOS.name))
        assertFalse(tracker.isOutboundTool(ToolDefinition.START_CODING_SESSION.name))
    }
}
