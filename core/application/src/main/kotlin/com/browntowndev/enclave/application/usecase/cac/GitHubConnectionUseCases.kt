package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.GitHubConnectionPort
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * GitHub connection use cases (ENC-1024): thin port delegations. An
 * escaping [CacRemoteException] maps onto its diagnostic so callers
 * only ever see [GitHubConnectionResult] (mirrors
 * ListCacEnvironmentsUseCase).
 */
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
    try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: CacRemoteException) {
        GitHubConnectionResult.Failure(error.toConnectionDiagnostic())
    }
