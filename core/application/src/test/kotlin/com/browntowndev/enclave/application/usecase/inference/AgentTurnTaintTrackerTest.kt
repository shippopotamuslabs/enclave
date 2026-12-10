package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AgentTurnTaintTrackerTest {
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
}
