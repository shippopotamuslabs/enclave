package com.browntowndev.enclave.domain.model.cac

import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/**
 * The tenant's GitHub connection state for CAC (ENC-1024).
 *
 * No installation id/account id/token: DTO layer drops them. [Connected]
 * requires `connected=true` AND a present login; else [Disconnected].
 */
sealed interface GitHubConnectionState {
    data object Disconnected : GitHubConnectionState

    data class Connected(
        val accountLogin: String,
        val repositories: List<String>,
    ) : GitHubConnectionState
}

/**
 * Typed outcome for a GitHub connection read (ENC-1024).
 *
 * [Failure.errorType] is the bounded telemetry taxonomy mapped from the
 * daemon's HTTP status at the transport boundary (ENC-1090); raw HTTP
 * codes, response bodies and credentials never enter this type.
 */
sealed interface GitHubConnectionResult<out T> {
    data class Success<out T>(val value: T) : GitHubConnectionResult<T>
    data class Failure(
        val diagnostic: CacConnectionDiagnostic,
        val errorType: OperationErrorType = OperationErrorType.UNKNOWN,
    ) : GitHubConnectionResult<Nothing>
}
