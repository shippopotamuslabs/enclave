package com.browntowndev.enclave.domain.model.cac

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
 * [Failure.httpStatus] carries the daemon's HTTP status when the failure
 * came from an answered HTTP call (ENC-1090); it is reporting-only and
 * never carries response bodies or credentials.
 */
sealed interface GitHubConnectionResult<out T> {
    data class Success<out T>(val value: T) : GitHubConnectionResult<T>
    data class Failure(
        val diagnostic: CacConnectionDiagnostic,
        val httpStatus: Int? = null,
    ) : GitHubConnectionResult<Nothing>
}
