package com.browntowndev.enclave.domain.model.cac

import com.browntowndev.enclave.domain.model.inference.ToolDefinition

/**
 * Single definition of which coding tools may run while a binding is still
 * PROVISIONING (ENC-973): only `coding_session_status`, which reads live
 * daemon state and refreshes the stored binding through the lifecycle
 * port. Both the infrastructure gate (CacCodingToolGate) and the executor
 * (CacCodingToolExecutor) enforce this policy by canonical tool name as
 * defense in depth, so neither side restates the exemption.
 */
object CacProvisioningToolPolicy {
    private val allowedWhileProvisioning = setOf(ToolDefinition.CODING_SESSION_STATUS.name)

    fun isAllowedWhileProvisioning(toolName: String): Boolean = toolName in allowedWhileProvisioning
}
