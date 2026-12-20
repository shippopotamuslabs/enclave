package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.GitHubConnectionPort
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import javax.inject.Inject
import javax.inject.Singleton
/** GitHub connection use cases (ENC-1024): thin delegations; escaping CacRemoteException maps to Failure. */
@Singleton
class GetGitHubConnectionUseCase
    @Inject
    constructor(private val gitHubConnectionPort: GitHubConnectionPort) {
        suspend operator fun invoke(): GitHubConnectionResult<GitHubConnectionState> =
            runGitHub { gitHubConnectionPort.getConnectionState() }
    }
/** Mints a fresh connect URL; blankness is the port impl's contract, enforced there. */
@Singleton
class GetGitHubConnectUrlUseCase
    @Inject
    constructor(private val gitHubConnectionPort: GitHubConnectionPort) {
        suspend operator fun invoke(): GitHubConnectionResult<String> =
            runGitHub { gitHubConnectionPort.getConnectUrl() }
    }
/** Unregisters the tenant's GitHub installation on CAC. */
@Singleton
class DisconnectGitHubUseCase
    @Inject
    constructor(private val gitHubConnectionPort: GitHubConnectionPort) {
        suspend operator fun invoke(): GitHubConnectionResult<Unit> =
            runGitHub { gitHubConnectionPort.disconnect() }
    }

private suspend fun <T> runGitHub(block: suspend () -> GitHubConnectionResult<T>): GitHubConnectionResult<T> =
    runCac(block) { error -> GitHubConnectionResult.Failure(error.toConnectionDiagnostic()) }
