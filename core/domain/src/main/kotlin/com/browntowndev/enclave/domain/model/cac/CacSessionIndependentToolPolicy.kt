package com.browntowndev.enclave.domain.model.cac

import com.browntowndev.enclave.domain.model.inference.ToolDefinition

/**
 * Single definition of which coding tools run independently of any bound
 * coding session (ENC-972, ENC-1493): `list_coding_environments`, which
 * lists daemon environments before any session exists, and
 * `list_session_checkpoints`, which lists saved session checkpoints
 * before any session exists. Both the infrastructure gate
 * (CacCodingToolGate) and the executor (CacCodingToolExecutor) consult
 * this policy by canonical tool name, so neither side restates the
 * exemption.
 */
object CacSessionIndependentToolPolicy {
    private val sessionIndependent =
        setOf(
            ToolDefinition.LIST_CODING_ENVIRONMENTS.name,
            ToolDefinition.LIST_SESSION_CHECKPOINTS.name,
        )

    fun isSessionIndependent(toolName: String): Boolean = toolName in sessionIndependent
}
