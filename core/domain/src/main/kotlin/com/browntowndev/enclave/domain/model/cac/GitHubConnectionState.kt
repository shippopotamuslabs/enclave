package com.browntowndev.enclave.domain.model.cac

/**
 * The tenant's GitHub connection state for CAC (ENC-1024).
 *
 * No installation id, account id, or token material: the DTO layer
 * parses and drops them. [Connected] requires the summary's
 * `connected=true` AND a present login; anything else (incl. a
 * revoked/suspended login) reads as [Disconnected].
 */
sealed interface GitHubConnectionState {
    data object Disconnected : GitHubConnectionState

    data class Connected(
        val accountLogin: String,
        val repositories: List<String>,
    ) : GitHubConnectionState
}

/** Typed outcome (ENC-1024), mirroring [CacConnectionTestResult]. */
sealed interface GitHubConnectionResult<out T> {
    data class Success<out T>(
        val value: T,
    ) : GitHubConnectionResult<T>

    data class Failure(
        val diagnostic: CacConnectionDiagnostic,
    ) : GitHubConnectionResult<Nothing>
}
