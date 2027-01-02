package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.domain.model.cac.CacBranchSummary
import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentBranchList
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

private data class ActiveDaemonRevision(
    val script: String,
    val revision: Int?,
    val sha256: String?,
)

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
    /**
     * Selects `(script, revision, sha256)` atomically for the environment's
     * lifecycle state so partial or mismatched daemon fields never mix one
     * revision's script with another revision's hash/token.
     */
    fun toDomain(): CacEnvironmentApprovalSummary.Daemon {
        val domainStatus = CacEnvironmentStatus.fromWire(status)
        val active = selectActiveRevision(domainStatus)
        return CacEnvironmentApprovalSummary.Daemon(
            name = name,
            repoSlug = repo.orEmpty(),
            setupScript = active.script,
            status = domainStatus,
            scriptHash = active.sha256.orEmpty(),
            revisionToken = formatDaemonRevisionToken(active.revision, active.sha256),
            scriptRevision = active.revision,
            version = version,
            checkpointRef = publishedCheckpointRef ?: checkpointRef,
            publishError = lastPublishError?.message?.takeIf { it.isNotBlank() },
            checkpointError = lastCheckpointError?.message?.takeIf { it.isNotBlank() },
        )
    }

    private fun selectActiveRevision(domainStatus: CacEnvironmentStatus): ActiveDaemonRevision =
        when (domainStatus) {
            CacEnvironmentStatus.PENDING_APPROVAL ->
                if (pendingScriptRevision != null && !pendingScriptSha256.isNullOrBlank()) {
                    ActiveDaemonRevision(currentScript.orEmpty(), pendingScriptRevision, pendingScriptSha256)
                } else {
                    ActiveDaemonRevision(currentScript.orEmpty(), null, null)
                }
            CacEnvironmentStatus.APPROVED ->
                if (approvedScriptRevision != null && !approvedScriptSha256.isNullOrBlank()) {
                    ActiveDaemonRevision(currentScript.orEmpty(), approvedScriptRevision, approvedScriptSha256)
                } else {
                    ActiveDaemonRevision(currentScript.orEmpty(), null, null)
                }
            CacEnvironmentStatus.PUBLISHED ->
                ActiveDaemonRevision(
                    script = currentScript ?: publishedScript.orEmpty(),
                    revision = scriptRevision,
                    sha256 = scriptSha256,
                )
            else -> ActiveDaemonRevision(currentScript.orEmpty(), scriptRevision, scriptSha256)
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

@Serializable
internal data class DaemonBranchSummaryDto(
    val name: String,
    val sha: String,
    @SerialName("protected") val isProtected: Boolean = false,
) {
    fun toDomain(): CacBranchSummary =
        CacBranchSummary(
            name = name,
            sha = sha,
            isProtected = isProtected,
        )
}

@Serializable
internal data class DaemonEnvironmentBranchListDto(
    val environment: String,
    val repo: String,
    @SerialName("default_branch") val defaultBranch: String? = null,
    val branches: List<DaemonBranchSummaryDto> = emptyList(),
) {
    fun toDomain(): CacEnvironmentBranchList =
        CacEnvironmentBranchList(
            environment = environment,
            repo = repo,
            defaultBranch = defaultBranch,
            branches = branches.map { it.toDomain() },
        )
}

private enum class ComputeKindDto {
    SMALL,
    MEDIUM,
    LARGE,
    CUSTOM,
    ;

    fun toSpec(
        vcpu: Int,
        ramGb: Int,
    ): CacComputeSpec =
        when (this) {
            SMALL -> CacComputeSpec.Small
            MEDIUM -> CacComputeSpec.Medium
            LARGE -> CacComputeSpec.Large
            CUSTOM -> CacComputeSpec.Custom(vcpu = vcpu.coerceAtLeast(1), ramGb = ramGb.coerceAtLeast(1))
        }

    companion object {
        fun from(spec: CacComputeSpec): ComputeKindDto =
            when (spec) {
                CacComputeSpec.Small -> SMALL
                CacComputeSpec.Medium -> MEDIUM
                CacComputeSpec.Large -> LARGE
                is CacComputeSpec.Custom -> CUSTOM
            }
    }
}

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
    fun toDomain(): CacEnvironmentApprovalSummary.LocalDraft {
        val kind = ComputeKindDto.entries.firstOrNull { it.name == computeKind } ?: ComputeKindDto.CUSTOM
        return CacEnvironmentApprovalSummary.LocalDraft(
            name = name,
            repoSlug = repoSlug,
            computeSpec = kind.toSpec(vcpu, ramGb),
            setupScript = setupScript,
        )
    }

    companion object {
        fun from(draft: CacEnvironmentDraft): LocalEnvironmentDraftDto =
            LocalEnvironmentDraftDto(
                name = draft.name,
                repoSlug = draft.repoSlug,
                computeKind = ComputeKindDto.from(draft.computeSpec).name,
                vcpu = draft.computeSpec.vcpu,
                ramGb = draft.computeSpec.ramGb,
                setupScript = draft.setupScript,
            )
    }
}
