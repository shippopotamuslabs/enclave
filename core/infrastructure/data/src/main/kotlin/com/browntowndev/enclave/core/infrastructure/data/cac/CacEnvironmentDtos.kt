package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private val SHA256_HEX_REGEX = Regex("^[a-f0-9]{64}$")

/** Encodes the daemon's `(script_revision, script_sha256)` guard into an opaque token. */
internal fun formatDaemonRevisionToken(
    revision: Int?,
    sha256: String?,
): String {
    if (revision == null || revision < 1 || sha256.isNullOrBlank()) return ""
    return "$revision:${sha256.trim().lowercase()}"
}

/** Parses an opaque daemon revision token back into `(script_revision, script_sha256)`. */
internal fun parseDaemonRevisionToken(token: String): Pair<Int, String>? {
    val trimmed = token.trim()
    val separator = trimmed.indexOf(':')
    if (separator <= 0) return null
    val revision = trimmed.substring(0, separator).toIntOrNull()?.takeIf { it >= 1 } ?: return null
    val sha = trimmed.substring(separator + 1).lowercase()
    if (!SHA256_HEX_REGEX.matches(sha)) return null
    return revision to sha
}

@Serializable
internal data class DaemonEnvironmentDto(
    val name: String,
    val status: String,
    val version: Int = 0,
    val repo: String? = null,
    @SerialName("current_script") val currentScript: String? = null,
    @SerialName("published_script") val publishedScript: String? = null,
    @SerialName("script_revision") val scriptRevision: Int? = null,
    @SerialName("script_sha256") val scriptSha256: String? = null,
    @SerialName("pending_script_revision") val pendingScriptRevision: Int? = null,
    @SerialName("pending_script_sha256") val pendingScriptSha256: String? = null,
    @SerialName("approved_script_revision") val approvedScriptRevision: Int? = null,
    @SerialName("approved_script_sha256") val approvedScriptSha256: String? = null,
    @SerialName("checkpoint_ref") val checkpointRef: String? = null,
    @SerialName("published_checkpoint_ref") val publishedCheckpointRef: String? = null,
    @SerialName("last_publish_error") val lastPublishError: DaemonEnvironmentErrorDto? = null,
    @SerialName("last_checkpoint_error") val lastCheckpointError: DaemonEnvironmentErrorDto? = null,
    @SerialName("setup_session_id") val setupSessionId: String? = null,
    @SerialName("setup_session_live") val setupSessionLive: Boolean = false,
    val curated: Boolean = false,
    val archived: Boolean = false,
) {
    fun toDomain(): CacEnvironmentApprovalSummary {
        val domainStatus = CacEnvironmentStatus.fromWire(status)
        val activeRevision =
            when (domainStatus) {
                CacEnvironmentStatus.PENDING_APPROVAL -> pendingScriptRevision ?: scriptRevision
                CacEnvironmentStatus.APPROVED -> approvedScriptRevision ?: scriptRevision
                else -> scriptRevision
            }
        val activeSha =
            when (domainStatus) {
                CacEnvironmentStatus.PENDING_APPROVAL -> pendingScriptSha256 ?: scriptSha256
                CacEnvironmentStatus.APPROVED -> approvedScriptSha256 ?: scriptSha256
                else -> scriptSha256
            }
        return CacEnvironmentApprovalSummary(
            name = name,
            repoSlug = repo.orEmpty(),
            computeSpec = null,
            setupScript = currentScript ?: publishedScript.orEmpty(),
            scriptHash = activeSha.orEmpty(),
            revisionToken = formatDaemonRevisionToken(activeRevision, activeSha),
            status = domainStatus,
            scriptRevision = activeRevision,
            version = version,
            checkpointRef = publishedCheckpointRef ?: checkpointRef,
            publishError = lastPublishError?.message?.takeIf { it.isNotBlank() },
            checkpointError = lastCheckpointError?.message?.takeIf { it.isNotBlank() },
            isLocalDraftOnly = false,
        )
    }
}

@Serializable
internal data class DaemonEnvironmentErrorDto(
    val message: String? = null,
)

@Serializable
internal data class DaemonSetupStartedDto(
    @SerialName("session_id") val sessionId: String,
    val environment: String,
    val repo: String? = null,
)

@Serializable
internal data class DaemonApprovalRequestedDto(
    val environment: String,
    val status: String,
    @SerialName("script_revision") val scriptRevision: Int,
    @SerialName("script_sha256") val scriptSha256: String,
)

/**
 * Local DataStore representation of an unsubmitted draft only (ENC-1132).
 * Older stored records that included fake local hash/token/status fields
 * decode cleanly via `ignoreUnknownKeys = true` and surface as local-only
 * drafts without approval authority.
 */
@Serializable
internal data class LocalEnvironmentDraftDto(
    val name: String,
    val repoSlug: String,
    val computeKind: String,
    val vcpu: Int,
    val ramGb: Int,
    val setupScript: String,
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
                    else -> CacComputeSpec.Custom(vcpu = vcpu.coerceAtLeast(1), ramGb = ramGb.coerceAtLeast(1))
                },
            setupScript = setupScript,
            scriptHash = "",
            revisionToken = "",
            status = CacEnvironmentStatus.DRAFT,
            isLocalDraftOnly = true,
        )

    companion object {
        private const val KIND_SMALL = "SMALL"
        private const val KIND_MEDIUM = "MEDIUM"
        private const val KIND_LARGE = "LARGE"
        private const val KIND_CUSTOM = "CUSTOM"

        fun from(draft: CacEnvironmentDraft): LocalEnvironmentDraftDto =
            LocalEnvironmentDraftDto(
                name = draft.name,
                repoSlug = draft.repoSlug,
                computeKind =
                    when (draft.computeSpec) {
                        CacComputeSpec.Small -> KIND_SMALL
                        CacComputeSpec.Medium -> KIND_MEDIUM
                        CacComputeSpec.Large -> KIND_LARGE
                        is CacComputeSpec.Custom -> KIND_CUSTOM
                    },
                vcpu = draft.computeSpec.vcpu,
                ramGb = draft.computeSpec.ramGb,
                setupScript = draft.setupScript,
            )
    }
}
