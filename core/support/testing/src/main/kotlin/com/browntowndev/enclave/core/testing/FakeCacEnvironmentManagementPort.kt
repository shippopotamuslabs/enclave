package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentBranchList
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.util.sha256Hex

/**
 * In-memory fake for [CacEnvironmentManagementPort] enforcing SHA-256 script hashing
 * and exact full-revision token verification on approval and publish (ENC-814, ENC-1132).
 */
// ENC-1494: implements CacEnvironmentManagementPort plus test seeding/inspection helpers.
@Suppress("TooManyFunctions")
class FakeCacEnvironmentManagementPort : CacEnvironmentManagementPort {
    private val store = FakeCacEnvironmentStore()
    var remoteError: CacRemoteException? = null

    /** When set, [createEnvironment] summaries carry this name instead of the requested one (daemon normalization). */
    var createEnvironmentNameOverride: String? = null

    /** When positive, [createEnvironment] suspends for this long first (in-flight bind tests). */
    var createEnvironmentDelayMillis: Long = 0

    /** Seeded live branches keyed by environment name (ENC-1494). */
    val branchesByEnvironment = mutableMapOf<String, CacEnvironmentBranchList>()

    /** When non-null, [listEnvironmentBranches] throws this instead of returning seeded branches. */
    var listBranchesFailure: CacRemoteException? = null

    /** When positive, [listEnvironmentBranches] suspends for this long first. */
    var listBranchesDelayMillis: Long = 0

    fun computeSpecFor(name: String): CacComputeSpec? = store.computeSpecFor(name)

    /** Seeds a daemon summary or local draft as if already stored (ENC-1132 tests). */
    fun seedEnvironment(summary: CacEnvironmentApprovalSummary) = store.seed(summary)

    /** Flips a PUBLISHING daemon environment to PUBLISHED with a checkpoint (ENC-1132 tests). */
    fun markPublished(name: String) = store.markPublished(name)

    override suspend fun saveEnvironmentDraft(draft: CacEnvironmentDraft): CacEnvironmentApprovalSummary {
        remoteError?.let { throw it }
        val normalized = draft.normalized()
        val scriptHash = normalized.setupScript.sha256Hex()
        val revisionToken =
            listOf(
                normalized.name,
                normalized.repoSlug,
                normalized.computeSpec.vcpu.toString(),
                normalized.computeSpec.ramGb.toString(),
                scriptHash,
            ).joinToString("\u0000").sha256Hex()
        val summary =
            CacEnvironmentApprovalSummary.Daemon(
                name = normalized.name,
                repoSlug = normalized.repoSlug,
                setupScript = normalized.setupScript,
                scriptHash = scriptHash,
                revisionToken = revisionToken,
                status = CacEnvironmentStatus.PENDING_APPROVAL,
                scriptRevision = 1,
            )
        store.putComputeSpec(normalized.name, normalized.computeSpec)
        store.put(summary)
        return summary
    }

    override suspend fun createEnvironment(
        name: String,
        repoSlug: String,
    ): CacEnvironmentApprovalSummary {
        if (createEnvironmentDelayMillis > 0) kotlinx.coroutines.delay(createEnvironmentDelayMillis)
        remoteError?.let { throw it }
        val key = name.trim()
        val repo = repoSlug.trim()
        store.get(key)?.let { existing ->
            if (existing.repoSlug.isNotBlank() && existing.repoSlug != repo) {
                throw CacRemoteException.DaemonError("Environment '$key' is bound to ${existing.repoSlug}, not $repo")
            }
        }
        val summary =
            CacEnvironmentApprovalSummary.Daemon(
                name = createEnvironmentNameOverride ?: key,
                repoSlug = repo,
                setupScript = "",
                scriptHash = "",
                revisionToken = "",
                status = CacEnvironmentStatus.DRAFT,
            )
        store.put(summary)
        return summary
    }

    override suspend fun getEnvironmentForApproval(name: String): CacEnvironmentApprovalSummary? {
        remoteError?.let { throw it }
        return store.get(name)
    }

    override suspend fun approveEnvironment(
        name: String,
        expectedRevisionToken: String,
    ): CacEnvironmentApprovalSummary =
        revisionBoundTransition(name, expectedRevisionToken, CacEnvironmentStatus.APPROVED, clearPublishError = false)

    override suspend fun publishEnvironment(
        name: String,
        expectedRevisionToken: String,
    ): CacEnvironmentApprovalSummary =
        revisionBoundTransition(name, expectedRevisionToken, CacEnvironmentStatus.PUBLISHING, clearPublishError = true)

    override suspend fun listEnvironments(): List<CacEnvironmentApprovalSummary> {
        remoteError?.let { throw it }
        return store.all()
    }

    override suspend fun listEnvironmentBranches(name: String): CacEnvironmentBranchList {
        if (listBranchesDelayMillis > 0) kotlinx.coroutines.delay(listBranchesDelayMillis)
        listBranchesFailure?.let { throw it }
        remoteError?.let { throw it }
        val key = name.trim()
        return branchesByEnvironment[key]
            ?: CacEnvironmentBranchList(
                environment = key,
                repo = store.get(key)?.repoSlug.orEmpty(),
            )
    }

    private fun revisionBoundTransition(
        name: String,
        expectedRevisionToken: String,
        newStatus: CacEnvironmentStatus,
        clearPublishError: Boolean,
    ): CacEnvironmentApprovalSummary {
        remoteError?.let { throw it }
        val key = name.trim()
        val existing = store.daemonOrThrow(key)
        if (existing.revisionToken != expectedRevisionToken.trim()) {
            throw IllegalStateException("Revision token mismatch for '$key'")
        }
        val updated =
            existing.copy(
                status = newStatus,
                publishError = if (clearPublishError) null else existing.publishError,
            )
        store.put(updated)
        return updated
    }
}
