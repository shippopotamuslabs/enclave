package com.browntowndev.enclave.domain.model.cac

/** Compute size presets supported by the Workbench environment setup form (ENC-814). */
enum class CacComputeSize(
    val wireValue: String,
    val label: String,
    val vcpu: Int?,
    val ramGb: Int?,
) {
    SMALL(wireValue = "small", label = "Small (2 vCPU, 4 GB)", vcpu = 2, ramGb = 4),
    MEDIUM(wireValue = "medium", label = "Medium (4 vCPU, 8 GB)", vcpu = 4, ramGb = 8),
    LARGE(wireValue = "large", label = "Large (8 vCPU, 16 GB)", vcpu = 8, ramGb = 16),
    CUSTOM(wireValue = "custom", label = "Custom", vcpu = null, ramGb = null),
}

/** Manual or agent-authored environment draft submitted to the CAC daemon (ENC-814). */
data class CacEnvironmentDraft(
    val name: String,
    val repoSlug: String,
    val setupScript: String,
    val computeSize: CacComputeSize = CacComputeSize.MEDIUM,
    val customCpu: Int? = null,
    val customRamGb: Int? = null,
)

/** Environment revision summary rendered on the Workbench review/approval surface (ENC-814). */
data class CacEnvironmentApprovalSummary(
    val name: String,
    val repoSlug: String?,
    val setupScript: String,
    val scriptHash: String,
    val computeSizeLabel: String,
    val status: CacEnvironmentStatus,
)

private val REPO_SLUG_REGEX = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

/** Validation error enum returned by [validateEnvironmentDraft]. */
enum class CacEnvironmentDraftError {
    BLANK_NAME,
    INVALID_REPO_SLUG,
    BLANK_SCRIPT,
    INVALID_CUSTOM_COMPUTE,
}

/** Validates a [CacEnvironmentDraft] before submitting it to the daemon. */
fun validateEnvironmentDraft(draft: CacEnvironmentDraft): CacEnvironmentDraftError? =
    when {
        draft.name.isBlank() -> CacEnvironmentDraftError.BLANK_NAME
        !REPO_SLUG_REGEX.matches(draft.repoSlug.trim()) -> CacEnvironmentDraftError.INVALID_REPO_SLUG
        draft.setupScript.isBlank() -> CacEnvironmentDraftError.BLANK_SCRIPT
        draft.computeSize == CacComputeSize.CUSTOM &&
            ((draft.customCpu ?: 0) <= 0 || (draft.customRamGb ?: 0) <= 0) ->
            CacEnvironmentDraftError.INVALID_CUSTOM_COMPUTE
        else -> null
    }
