package com.browntowndev.enclave.domain.model.cac

import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/**
 * Typed outcome for GitHub PR operations (ENC-1067 / ENC-1069). Ports never throw.
 * Transport failures reuse [CacConnectionDiagnostic]; [NotConnected] is GitHub
 * disconnected or CAC minting unconfigured, which is distinct from CAC
 * [CacConnectionDiagnostic.NOT_CONFIGURED].
 */
sealed interface GitHubPrResult<out T> {
    data class Success<out T>(
        val value: T,
    ) : GitHubPrResult<T>

    data object InvalidInput : GitHubPrResult<Nothing>

    data object NotFound : GitHubPrResult<Nothing>

    data object NotConnected : GitHubPrResult<Nothing>

    data object NoBoundRepository : GitHubPrResult<Nothing>

    data object NoHeadBranch : GitHubPrResult<Nothing>

    data class MergeBlocked(
        val reason: GitHubMergeBlockReason,
    ) : GitHubPrResult<Nothing>

    /**
     * [errorType] is the bounded telemetry taxonomy mapped from the
     * daemon's HTTP status at the transport boundary (ENC-1090); raw HTTP
     * codes, response bodies and credentials never enter this type.
     */
    data class Failure(
        val diagnostic: CacConnectionDiagnostic,
        val errorType: OperationErrorType = OperationErrorType.UNKNOWN,
    ) : GitHubPrResult<Nothing>
}

/** Transforms a successful payload and preserves every non-success outcome. */
fun <T, R> GitHubPrResult<T>.mapSuccess(transform: (T) -> R): GitHubPrResult<R> =
    when (this) {
        is GitHubPrResult.Success -> GitHubPrResult.Success(transform(value))
        GitHubPrResult.InvalidInput -> GitHubPrResult.InvalidInput
        GitHubPrResult.NotFound -> GitHubPrResult.NotFound
        GitHubPrResult.NotConnected -> GitHubPrResult.NotConnected
        GitHubPrResult.NoBoundRepository -> GitHubPrResult.NoBoundRepository
        GitHubPrResult.NoHeadBranch -> GitHubPrResult.NoHeadBranch
        is GitHubPrResult.MergeBlocked -> this
        is GitHubPrResult.Failure -> this
    }
