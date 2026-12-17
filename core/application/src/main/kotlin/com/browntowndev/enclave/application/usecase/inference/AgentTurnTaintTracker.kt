package com.browntowndev.enclave.application.usecase.inference

import com.browntowndev.enclave.domain.model.inference.MEDIA_TOOL_NAME_SET
import com.browntowndev.enclave.domain.model.inference.MEMORY_TOOL_NAME_SET
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.WEB_TOOL_NAME_SET
import com.browntowndev.enclave.domain.model.inference.X_TOOL_NAME_SET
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
        // Composed from the named family groupings on ToolDefinition (ENC-985);
        // membership is exactly the sets these replaced.
        val PRIVATE_VAULT_TOOLS: Set<String> = ToolDefinition.MEMORY_TOOL_NAME_SET

        val UNTRUSTED_EXTERNAL_TOOLS: Set<String> =
            ToolDefinition.WEB_TOOL_NAME_SET +
                ToolDefinition.X_TOOL_NAME_SET +
                setOf(
                    ToolDefinition.READ_CONTEXT_REFERENCE.name,
                    // Daemon-sourced content entering model context (ENC-395).
                    ToolDefinition.RUN_COMMAND.name,
                    ToolDefinition.READ_FILE.name,
                    ToolDefinition.READ_PROCESS_LOG.name,
                )

        val OUTBOUND_NETWORK_TOOLS: Set<String> =
            ToolDefinition.WEB_TOOL_NAME_SET +
                ToolDefinition.X_TOOL_NAME_SET +
                ToolDefinition.MEDIA_TOOL_NAME_SET
    }
}
