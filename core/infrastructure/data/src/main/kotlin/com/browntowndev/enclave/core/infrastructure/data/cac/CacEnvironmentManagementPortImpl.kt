package com.browntowndev.enclave.core.infrastructure.data.cac

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.application.port.cac.CacEnvironmentManagementPort
import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [CacEnvironmentManagementPort] persisted in the shared settings DataStore
 * (ENC-814). Drafts, script hashes, and revision tokens are computed and
 * stored on device, with the same SHA-256 full-revision token contract as
 * the Slice 1 fake: approval succeeds only when the caller's token still
 * matches the stored revision.
 *
 * Scope note: the daemon-side environment write API is a separate contract
 * (ENC-805), and the phone client's MCP tool allowlist (ENC-386) excludes
 * the daemon setup tools, so no daemon write path is available to this
 * client yet. When that contract lands, this adapter is the seam that
 * moves: drafts publish to the daemon instead of staying local.
 */
@Singleton
class CacEnvironmentManagementPortImpl
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
    ) : CacEnvironmentManagementPort {
        override suspend fun saveEnvironmentDraft(draft: CacEnvironmentDraft): CacEnvironmentApprovalSummary {
            val normalized = draft.normalized()
            val scriptHash = sha256Hex(normalized.setupScript)
            val summary =
                CacEnvironmentApprovalSummary(
                    name = normalized.name,
                    repoSlug = normalized.repoSlug,
                    computeSpec = normalized.computeSpec,
                    setupScript = normalized.setupScript,
                    scriptHash = scriptHash,
                    revisionToken = revisionToken(normalized, scriptHash),
                    status = CacEnvironmentStatus.PENDING_APPROVAL,
                )
            dataStore.edit { preferences ->
                preferences[keyFor(summary.name)] = cacMcpJson.encodeToString(StoredEnvironmentDto.from(summary))
            }
            return summary
        }

        override suspend fun getEnvironmentForApproval(name: String): CacEnvironmentApprovalSummary? {
            val preferences = dataStore.data.first()
            val stored = preferences[keyFor(name.trim())] ?: return null
            return cacMcpJson.decodeFromString<StoredEnvironmentDto>(stored).toDomain()
        }

        override suspend fun approveEnvironment(
            name: String,
            expectedRevisionToken: String,
        ): CacEnvironmentApprovalSummary {
            var approved: CacEnvironmentApprovalSummary? = null
            dataStore.edit { preferences ->
                val key = keyFor(name.trim())
                val stored =
                    preferences[key]?.let { cacMcpJson.decodeFromString<StoredEnvironmentDto>(it).toDomain() }
                        ?: throw IllegalStateException("Environment '${name.trim()}' not found")
                if (stored.revisionToken != expectedRevisionToken.trim()) {
                    throw IllegalStateException("Revision token mismatch for '${name.trim()}'")
                }
                val updated = stored.copy(status = CacEnvironmentStatus.APPROVED)
                preferences[key] = cacMcpJson.encodeToString(StoredEnvironmentDto.from(updated))
                approved = updated
            }
            return approved ?: throw IllegalStateException("Environment '${name.trim()}' not found")
        }

        private fun keyFor(environmentName: String) = stringPreferencesKey(KEY_PREFIX + environmentName)

        private fun revisionToken(
            draft: CacEnvironmentDraft,
            scriptHash: String,
        ): String =
            sha256Hex(
                listOf(
                    draft.name,
                    draft.repoSlug,
                    draft.computeSpec.vcpu.toString(),
                    draft.computeSpec.ramGb.toString(),
                    scriptHash,
                ).joinToString("\u0000"),
            )

        private fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        private companion object {
            const val KEY_PREFIX = "cac_environment_draft_"
        }
    }

/** Stored form of [CacEnvironmentApprovalSummary]; compute kind is stored by name, numbers verbatim. */
@Serializable
private data class StoredEnvironmentDto(
    val name: String,
    val repoSlug: String,
    val computeKind: String,
    val vcpu: Int,
    val ramGb: Int,
    val setupScript: String,
    val scriptHash: String,
    val revisionToken: String,
    val status: String,
) {
    fun toDomain(): CacEnvironmentApprovalSummary =
        CacEnvironmentApprovalSummary(
            name = name,
            repoSlug = repoSlug,
            computeSpec =
                when (computeKind) {
                    KIND_SMALL -> CacComputeSpec.Small
                    KIND_MEDIUM -> CacComputeSpec.Medium
                    KIND_LARGE -> CacComputeSpec.Large
                    else -> CacComputeSpec.Custom(vcpu = vcpu, ramGb = ramGb)
                },
            setupScript = setupScript,
            scriptHash = scriptHash,
            revisionToken = revisionToken,
            status = runCatching { CacEnvironmentStatus.valueOf(status) }.getOrDefault(CacEnvironmentStatus.UNKNOWN),
        )

    companion object {
        private const val KIND_SMALL = "SMALL"
        private const val KIND_MEDIUM = "MEDIUM"
        private const val KIND_LARGE = "LARGE"
        private const val KIND_CUSTOM = "CUSTOM"

        fun from(summary: CacEnvironmentApprovalSummary): StoredEnvironmentDto =
            StoredEnvironmentDto(
                name = summary.name,
                repoSlug = summary.repoSlug,
                computeKind =
                    when (summary.computeSpec) {
                        CacComputeSpec.Small -> KIND_SMALL
                        CacComputeSpec.Medium -> KIND_MEDIUM
                        CacComputeSpec.Large -> KIND_LARGE
                        is CacComputeSpec.Custom -> KIND_CUSTOM
                    },
                vcpu = summary.computeSpec.vcpu,
                ramGb = summary.computeSpec.ramGb,
                setupScript = summary.setupScript,
                scriptHash = summary.scriptHash,
                revisionToken = summary.revisionToken,
                status = summary.status.name,
            )
    }
}
