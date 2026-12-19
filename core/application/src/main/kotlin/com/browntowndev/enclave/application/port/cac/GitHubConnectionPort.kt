package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState

/** CAC GitHub connection port (ENC-1024); failures return typed Failure, never throw. */
interface GitHubConnectionPort {
    suspend fun getConnectionState(): GitHubConnectionResult<GitHubConnectionState>

    /** Fresh connect URL string, or a typed failure; never token material. */
    suspend fun getConnectUrl(): GitHubConnectionResult<String>

    /** Unregister; already-unregistered (CAC 404) is a success. */
    suspend fun disconnect(): GitHubConnectionResult<Unit>
}
