package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tracks per-turn/session exposure to untrusted external content and private local vault reads.
 * Once both conditions hold in the same context, outbound network tools require explicit user
 * confirmation to prevent prompt-injected data exfiltration.
 *
 * Read-side coding tools (run_command, read_file, read_process_log) also mark
 * untrusted content: their results are daemon-sourced external data entering
 * model context (ENC-395). The coding family is deliberately not an outbound
 * (confirmation-requiring) set: the daemon is the user's own configured
 * endpoint and session start is already explicitly confirmed by the gate.
 */
class AgentTurnTaintTracker {
    private val untrustedExternalSeen = AtomicBoolean(false)
    private val privateVaultReadSeen = AtomicBoolean(false)

    val hasUntrustedExternalContent: Boolean
        get() = untrustedExternalSeen.get()

    val hasPrivateVaultRead: Boolean
        get() = privateVaultReadSeen.get()

    fun markUntrustedExternalContent() {
        untrustedExternalSeen.set(true)
    }

    fun markPrivateVaultRead() {
        privateVaultReadSeen.set(true)
    }

    fun recordToolCompleted(toolName: String) {
        if (toolName in UNTRUSTED_EXTERNAL_TOOLS) {
            untrustedExternalSeen.set(true)
        }
        if (toolName in PRIVATE_VAULT_TOOLS) {
            privateVaultReadSeen.set(true)
        }
    }

    fun isOutboundTool(toolName: String): Boolean = toolName in OUTBOUND_NETWORK_TOOLS

    fun requiresOutboundConfirmation(toolName: String): Boolean =
        toolName in OUTBOUND_NETWORK_TOOLS &&
            untrustedExternalSeen.get() &&
            privateVaultReadSeen.get()

    fun reset() {
        untrustedExternalSeen.set(false)
        privateVaultReadSeen.set(false)
    }

    companion object {
        val PRIVATE_VAULT_TOOLS: Set<String> =
            setOf(
                ToolDefinition.SEARCH_CHAT_HISTORY.name,
                ToolDefinition.SEARCH_CHAT.name,
                ToolDefinition.GET_MESSAGE_CONTEXT.name,
                ToolDefinition.MANAGE_MEMORIES.name,
            )

        val UNTRUSTED_EXTERNAL_TOOLS: Set<String> =
            setOf(
                ToolDefinition.WEB_SEARCH.name,
                ToolDefinition.WEB_EXTRACT.name,
                ToolDefinition.X_SEARCH.name,
                ToolDefinition.X_GET_THREAD.name,
                ToolDefinition.X_TRENDING.name,
                ToolDefinition.X_USER_TWEETS.name,
                ToolDefinition.X_MENTION_SEARCH.name,
                ToolDefinition.READ_CONTEXT_REFERENCE.name,
                // Daemon-sourced content entering model context (ENC-395).
                ToolDefinition.RUN_COMMAND.name,
                ToolDefinition.READ_FILE.name,
                ToolDefinition.READ_PROCESS_LOG.name,
            )

        val OUTBOUND_NETWORK_TOOLS: Set<String> =
            setOf(
                ToolDefinition.WEB_SEARCH.name,
                ToolDefinition.WEB_EXTRACT.name,
                ToolDefinition.X_SEARCH.name,
                ToolDefinition.X_GET_THREAD.name,
                ToolDefinition.X_TRENDING.name,
                ToolDefinition.X_USER_TWEETS.name,
                ToolDefinition.X_MENTION_SEARCH.name,
                ToolDefinition.GENERATE_IMAGE.name,
                ToolDefinition.GENERATE_VIDEO.name,
                ToolDefinition.GENERATE_MUSIC.name,
            )
    }
}
