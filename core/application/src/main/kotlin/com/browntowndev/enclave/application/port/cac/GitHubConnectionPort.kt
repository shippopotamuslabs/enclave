package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState

/**
 * Outbound port for the tenant's GitHub connection on CAC (ENC-1024):
 * read the connection state, mint a fresh connect URL for the browser
 * launch (later slices), and unregister. Implementations return
 * [GitHubConnectionResult.Failure] for every transport/configuration
 * failure instead of throwing, mirroring [CacConnectionTesterPort].
 * No installation id or token material crosses this port.
 */
interface GitHubConnectionPort {
    suspend fun getConnectionState(): GitHubConnectionResult<GitHubConnectionState>

    /** Fresh connect URL string, or a typed failure; never token material. */
    suspend fun getConnectUrl(): GitHubConnectionResult<String>

    /** Unregister; already-unregistered (CAC 404) is a success. */
    suspend fun disconnect(): GitHubConnectionResult<Unit>
}
