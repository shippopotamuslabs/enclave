package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacRemoteException

/**
 * Port for creating, inspecting, and approving CAC coding environments (ENC-814).
 *
 * Failure contract:
 * - Implementations may throw [CacRemoteException] on transport, auth, or daemon errors.
 * - [approveEnvironment] throws [IllegalStateException] when [expectedRevisionToken]
 *   does not match the currently stored revision (preventing unreviewed changes from
 *   being approved) or when the environment does not exist.
 */
interface CacEnvironmentManagementPort {
    /**
     * Persists a normalized environment draft and returns its approval summary
     * with a freshly computed script hash and full-revision token.
     */
    suspend fun saveEnvironmentDraft(draft: CacEnvironmentDraft): CacEnvironmentApprovalSummary

    /**
     * Returns the current approval summary for [name], or null if not found.
     */
    suspend fun getEnvironmentForApproval(name: String): CacEnvironmentApprovalSummary?

    /**
     * Approves [name] only if the stored revision still matches [expectedRevisionToken].
     */
    suspend fun approveEnvironment(
        name: String,
        expectedRevisionToken: String,
    ): CacEnvironmentApprovalSummary
}
