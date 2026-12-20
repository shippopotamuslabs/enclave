package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import java.security.MessageDigest

/**
 * In-memory fake for [CacEnvironmentManagementPort] enforcing SHA-256 script hashing
 * and exact full-revision token verification on approval and publish (ENC-814, ENC-1132).
 */
class FakeCacEnvironmentManagementPort : CacEnvironmentManagementPort {
    private val environments = linkedMapOf<String, CacEnvironmentApprovalSummary>()
    private val computeSpecs = linkedMapOf<String, CacComputeSpec>()
    var remoteError: CacRemoteException? = null

    /** When set, [createEnvironment] summaries carry this name instead of the requested one (daemon normalization). */
    var createEnvironmentNameOverride: String? = null

    /** When positive, [createEnvironment] suspends for this long first (in-flight bind tests). */
    var createEnvironmentDelayMillis: Long = 0

    fun computeSpecFor(name: String): CacComputeSpec? = computeSpecs[name.trim()]

    /** Seeds a daemon summary or local draft as if already stored (ENC-1132 tests). */
    fun seedEnvironment(summary: CacEnvironmentApprovalSummary) {
        environments[summary.name.trim()] = summary
        if (summary is CacEnvironmentApprovalSummary.LocalDraft) {
            computeSpecs[summary.name.trim()] = summary.computeSpec
        }
    }

    /** Flips a PUBLISHING daemon environment to PUBLISHED with a checkpoint (ENC-1132 tests). */
    fun markPublished(name: String) {
        val key = name.trim()
        val daemon = environments[key] as? CacEnvironmentApprovalSummary.Daemon ?: return
        environments[key] =
            daemon.copy(
                status = CacEnvironmentStatus.PUBLISHED,
                publishError = null,
                checkpointRef = daemon.checkpointRef ?: "checkpoint-1",
            )
    }

    override suspend fun saveEnvironmentDraft(draft: CacEnvironmentDraft): CacEnvironmentApprovalSummary {
        remoteError?.let { throw it }
        val normalized = draft.normalized()
        val scriptHash = sha256Hex(normalized.setupScript)
        val revisionToken =
            sha256Hex(
                listOf(
                    normalized.name,
                    normalized.repoSlug,
                    normalized.computeSpec.vcpu.toString(),
                    normalized.computeSpec.ramGb.toString(),
                    scriptHash,
                ).joinToString("\u0000"),
            )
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
        computeSpecs[normalized.name] = normalized.computeSpec
        environments[normalized.name] = summary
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
        environments[key]?.let { existing ->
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
        environments[key] = summary
        return summary
    }

    override suspend fun getEnvironmentForApproval(name: String): CacEnvironmentApprovalSummary? {
        remoteError?.let { throw it }
        return environments[name.trim()]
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
        return environments.values.toList()
    }

    private fun revisionBoundTransition(
        name: String,
        expectedRevisionToken: String,
        newStatus: CacEnvironmentStatus,
        clearPublishError: Boolean,
    ): CacEnvironmentApprovalSummary {
        remoteError?.let { throw it }
        val key = name.trim()
        val existing = daemonEnvironmentOrThrow(key)
        if (existing.revisionToken != expectedRevisionToken.trim()) {
            throw IllegalStateException("Revision token mismatch for '$key'")
        }
        val updated =
            existing.copy(
                status = newStatus,
                publishError = if (clearPublishError) null else existing.publishError,
            )
        environments[key] = updated
        return updated
    }

    private fun daemonEnvironmentOrThrow(key: String): CacEnvironmentApprovalSummary.Daemon =
        environments[key] as? CacEnvironmentApprovalSummary.Daemon
            ?: throw IllegalStateException("Environment '$key' not found")

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
