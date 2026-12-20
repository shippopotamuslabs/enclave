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
 * Explicitly separates daemon-backed environments (authoritative hash, revision token,
 * version, checkpoint, and error fields; no compute sizing) from local-only drafts
 * (unsubmitted draft with local compute sizing and no approval authority).
 */
sealed interface CacEnvironmentApprovalSummary {
    val name: String
    val repoSlug: String
    val setupScript: String
    val status: CacEnvironmentStatus

    data class Daemon(
        override val name: String,
        override val repoSlug: String,
        override val setupScript: String,
        override val status: CacEnvironmentStatus,
        val scriptHash: String,
        val revisionToken: String,
        val scriptRevision: Int? = null,
        val version: Int = 0,
        val checkpointRef: String? = null,
        val publishError: String? = null,
        val checkpointError: String? = null,
    ) : CacEnvironmentApprovalSummary

    data class LocalDraft(
        override val name: String,
        override val repoSlug: String,
        override val setupScript: String,
        val computeSpec: CacComputeSpec,
    ) : CacEnvironmentApprovalSummary {
        override val status: CacEnvironmentStatus = CacEnvironmentStatus.DRAFT
    }
}

enum class CacEnvironmentValidationError {
    BLANK_NAME,
    INVALID_REPO_SLUG,
    BLANK_SETUP_SCRIPT,
}

/** Rejects blank names and URL dot segments (`.` / `..`). */
fun isValidEnvironmentName(name: String): Boolean {
    val trimmed = name.trim()
    return trimmed.isNotEmpty() && trimmed != "." && trimmed != ".."
}

private const val MAX_ENV_NAME_LENGTH = 64

private fun isAsciiEnvironmentNameChar(char: Char): Boolean =
    char in 'A'..'Z' || char in 'a'..'z' || char in '0'..'9' || char == '.' || char == '_' || char == '-'

/**
 * Derives a daemon-valid environment name from a repo slug (ENC-1130). Encodes
 * the daemon grammar in `validateEnvironmentName`: length 1..64, first char
 * `[A-Za-z0-9]`, rest `[A-Za-z0-9._-]`, no `..`, and never the reserved
 * `default`. Slug segments join with `-`, invalid chars map to `-`, and case
 * is preserved (the daemon accepts upper case).
 */
fun deriveEnvironmentName(repoSlug: String): String {
    var name =
        repoSlug
            .split('/')
            .joinToString("-") { part ->
                part.map { char -> if (isAsciiEnvironmentNameChar(char)) char else '-' }.joinToString("")
            }
    while (name.contains("..")) {
        name = name.replace("..", ".")
    }
    name =
        name
            .take(MAX_ENV_NAME_LENGTH)
            .trimEnd('.', '-')
            .trimStart { char -> !(char in 'A'..'Z' || char in 'a'..'z' || char in '0'..'9') }
    if (name.isBlank()) return "repo"
    return if (name == "default") "default-repo" else name
}

fun validateEnvironmentDraft(draft: CacEnvironmentDraft): List<CacEnvironmentValidationError> {
    val normalized = draft.normalized()
    return buildList {
        if (!isValidEnvironmentName(normalized.name)) {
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
