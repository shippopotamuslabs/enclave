package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import java.security.MessageDigest

/**
 * In-memory fake for [CacEnvironmentManagementPort] enforcing SHA-256 script hashing
 * and exact full-revision token verification on approval (ENC-814).
 */
class FakeCacEnvironmentManagementPort : CacEnvironmentManagementPort {
    private val environments = linkedMapOf<String, CacEnvironmentApprovalSummary>()
    var remoteError: com.browntowndev.enclave.domain.model.cac.CacRemoteException? = null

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
            CacEnvironmentApprovalSummary(
                name = normalized.name,
                repoSlug = normalized.repoSlug,
                computeSpec = normalized.computeSpec,
                setupScript = normalized.setupScript,
                scriptHash = scriptHash,
                revisionToken = revisionToken,
                status = CacEnvironmentStatus.PENDING_APPROVAL,
            )
        environments[normalized.name] = summary
        return summary
    }

    override suspend fun getEnvironmentForApproval(name: String): CacEnvironmentApprovalSummary? {
        remoteError?.let { throw it }
        return environments[name.trim()]
    }

    override suspend fun approveEnvironment(
        name: String,
        expectedRevisionToken: String,
    ): CacEnvironmentApprovalSummary {
        remoteError?.let { throw it }
        val key = name.trim()
        val existing =
            environments[key]
                ?: throw IllegalStateException("Environment '$key' not found")
        if (existing.revisionToken != expectedRevisionToken.trim()) {
            throw IllegalStateException("Revision token mismatch for '$key'")
        }
        val approved = existing.copy(status = CacEnvironmentStatus.APPROVED)
        environments[key] = approved
        return approved
    }

    override suspend fun publishEnvironment(
        name: String,
        expectedRevisionToken: String,
    ): CacEnvironmentApprovalSummary {
        remoteError?.let { throw it }
        val key = name.trim()
        val existing =
            environments[key]
                ?: throw IllegalStateException("Environment '$key' not found")
        if (existing.revisionToken != expectedRevisionToken.trim()) {
            throw IllegalStateException("Revision token mismatch for '$key'")
        }
        val publishing = existing.copy(status = CacEnvironmentStatus.PUBLISHING, publishError = null)
        environments[key] = publishing
        return publishing
    }

    override suspend fun listEnvironments(): List<CacEnvironmentApprovalSummary> {
        remoteError?.let { throw it }
        return environments.values.toList()
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
