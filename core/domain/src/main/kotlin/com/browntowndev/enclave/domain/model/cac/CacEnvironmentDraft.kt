package com.browntowndev.enclave.domain.model.cac

/**
 * Compute sizing specification for a CAC coding environment (ENC-814).
 * Semantic sizing only: display labels live in presentation and wire values
 * live in infrastructure adapters.
 */
sealed interface CacComputeSpec {
    val vcpu: Int
    val ramGb: Int

    data object Small : CacComputeSpec {
        override val vcpu: Int = 2
        override val ramGb: Int = 4
    }

    data object Medium : CacComputeSpec {
        override val vcpu: Int = 4
        override val ramGb: Int = 8
    }

    data object Large : CacComputeSpec {
        override val vcpu: Int = 8
        override val ramGb: Int = 16
    }

    data class Custom(
        override val vcpu: Int,
        override val ramGb: Int,
    ) : CacComputeSpec {
        init {
            require(vcpu > 0) { "Custom vCPU must be positive" }
            require(ramGb > 0) { "Custom RAM (GB) must be positive" }
        }
    }
}

/**
 * Editable draft used for manual or agent-assisted environment setup (ENC-814).
 */
data class CacEnvironmentDraft(
    val name: String,
    val repoSlug: String,
    val computeSpec: CacComputeSpec = CacComputeSpec.Small,
    val setupScript: String = "",
) {
    /** Canonical normalization shared by validation and application use cases. */
    fun normalized(): CacEnvironmentDraft =
        copy(
            name = name.trim(),
            repoSlug = repoSlug.trim(),
        )
}

/**
 * Summary presented on the human approval screen and Workbench list (ENC-814, ENC-1132).
 * For daemon-backed environments, [revisionToken], [scriptHash], [scriptRevision],
 * [version], [checkpointRef], and error fields come from the daemon; [computeSpec]
 * is null because the daemon does not model compute sizing. For local-only drafts
 * that have not been submitted to the daemon, [isLocalDraftOnly] is true and
 * [revisionToken]/[scriptHash] are empty.
 */
data class CacEnvironmentApprovalSummary(
    val name: String,
    val repoSlug: String,
    val computeSpec: CacComputeSpec? = null,
    val setupScript: String,
    val scriptHash: String,
    val revisionToken: String,
    val status: CacEnvironmentStatus,
    val scriptRevision: Int? = null,
    val version: Int = 0,
    val checkpointRef: String? = null,
    val publishError: String? = null,
    val checkpointError: String? = null,
    val isLocalDraftOnly: Boolean = false,
)

enum class CacEnvironmentValidationError {
    BLANK_NAME,
    INVALID_REPO_SLUG,
    BLANK_SETUP_SCRIPT,
}

fun validateEnvironmentDraft(draft: CacEnvironmentDraft): List<CacEnvironmentValidationError> {
    val normalized = draft.normalized()
    return buildList {
        if (normalized.name.isBlank()) {
            add(CacEnvironmentValidationError.BLANK_NAME)
        }
        if (!isValidGitHubRepoSlug(normalized.repoSlug)) {
            add(CacEnvironmentValidationError.INVALID_REPO_SLUG)
        }
        if (normalized.setupScript.isBlank()) {
            add(CacEnvironmentValidationError.BLANK_SETUP_SCRIPT)
        }
    }
}
