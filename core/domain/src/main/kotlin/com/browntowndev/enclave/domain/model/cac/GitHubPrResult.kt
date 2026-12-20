package com.browntowndev.enclave.domain.model.cac

/**
 * Typed outcome for GitHub PR operations (ENC-1067). Ports never throw.
 * Transport failures reuse [CacConnectionDiagnostic]; [NotConnected] is GitHub
 * disconnected, which is distinct from CAC [CacConnectionDiagnostic.NOT_CONFIGURED].
 */
sealed interface GitHubPrResult<out T> {
    data class Success<out T>(
        val value: T,
    ) : GitHubPrResult<T>

    data object InvalidInput : GitHubPrResult<Nothing>

    data object NotFound : GitHubPrResult<Nothing>

    data object NotConnected : GitHubPrResult<Nothing>

    data class MergeBlocked(
        val reason: GitHubMergeBlockReason,
    ) : GitHubPrResult<Nothing>

    data class Failure(
        val diagnostic: CacConnectionDiagnostic,
    ) : GitHubPrResult<Nothing>
}
