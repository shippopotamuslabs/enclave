package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft

/**
 * Outbound port for Workbench environment setup and human approval (ENC-814).
 * Kept separate from [CacSessionPort] so session lifecycle consumers stay narrow.
 */
interface CacEnvironmentManagementPort {
    suspend fun saveEnvironment(draft: CacEnvironmentDraft): CacEnvironmentApprovalSummary

    suspend fun getEnvironmentForApproval(name: String): CacEnvironmentApprovalSummary?

    suspend fun approveEnvironment(
        name: String,
        expectedScriptHash: String,
    ): CacEnvironmentApprovalSummary
}
