package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentBranchList
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacRemoteException

/**
 * Port for creating, inspecting, approving, and publishing CAC coding environments
 * (ENC-814, ENC-1132).
 *
 * Failure contract:
 * - Implementations may throw [CacRemoteException] on transport, auth, or daemon errors.
 * - [approveEnvironment] and [publishEnvironment] throw [IllegalStateException] when
 *   [expectedRevisionToken] does not match the currently stored revision or state
 *   (preventing unreviewed changes from being approved/published) or when the
 *   environment does not exist.
 */
interface CacEnvironmentManagementPort {
    /**
     * Submits a normalized environment draft to the daemon (setup session, script
     * update, and approval request) and returns the daemon's approval summary.
     */
    suspend fun saveEnvironmentDraft(draft: CacEnvironmentDraft): CacEnvironmentApprovalSummary

    /**
     * Creates environment [name] on the daemon bound to [repoSlug] via
     * `POST /api/environments {environment, repo}` (ENC-1130) and returns its
     * summary. No setup script is submitted; the environment stays a draft
     * until Workbench setup completes. The daemon rejects a repo mismatch
     * for an existing environment.
     */
    suspend fun createEnvironment(
        name: String,
        repoSlug: String,
    ): CacEnvironmentApprovalSummary

    /**
     * Returns the current summary for [name] (daemon state first, falling back to
     * an unsubmitted local draft when absent on the daemon), or null if not found.
     */
    suspend fun getEnvironmentForApproval(name: String): CacEnvironmentApprovalSummary?

    /**
     * Approves [name] on the daemon only if the pending revision still matches
     * [expectedRevisionToken].
     */
    suspend fun approveEnvironment(
        name: String,
        expectedRevisionToken: String,
    ): CacEnvironmentApprovalSummary

    /**
     * Starts asynchronous publish verification on the daemon for an approved
     * revision matching [expectedRevisionToken].
     */
    suspend fun publishEnvironment(
        name: String,
        expectedRevisionToken: String,
    ): CacEnvironmentApprovalSummary

    /**
     * Lists the caller's daemon environments merged with any local-only unsubmitted
     * drafts (daemon state wins when names match).
     */
    suspend fun listEnvironments(): List<CacEnvironmentApprovalSummary>

    /**
     * Lists live Git branches for a repo-bound environment via
     * `GET /api/environments/:name/branches` (CAC-120 / ENC-1494).
     */
    suspend fun listEnvironmentBranches(name: String): CacEnvironmentBranchList
}
