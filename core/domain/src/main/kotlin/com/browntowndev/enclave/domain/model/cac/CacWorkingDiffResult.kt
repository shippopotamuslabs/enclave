package com.browntowndev.enclave.domain.model.cac

/**
 * Typed outcome for CAC working-diff fetches (ENC-1070). Ports never throw.
 * [WorkspaceUnavailable] and [NoGitBaseline] are the daemon 409s; neither
 * is a clean tree. Transport failures reuse [CacConnectionDiagnostic].
 */
sealed interface CacWorkingDiffResult<out T> {
    data class Success<out T>(
        val value: T,
    ) : CacWorkingDiffResult<T>

    data object InvalidInput : CacWorkingDiffResult<Nothing>

    data object NotFound : CacWorkingDiffResult<Nothing>

    data object WorkspaceUnavailable : CacWorkingDiffResult<Nothing>

    data object NoGitBaseline : CacWorkingDiffResult<Nothing>

    data class Failure(
        val diagnostic: CacConnectionDiagnostic,
    ) : CacWorkingDiffResult<Nothing>
}
