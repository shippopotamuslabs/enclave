package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.GitHubConnectionPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import kotlinx.coroutines.delay

/** In-memory [GitHubConnectionPort] fake (ENC-1024): seeded results, failure toggle, call counts. */
class FakeGitHubConnectionPort : GitHubConnectionPort {
    var seededState: GitHubConnectionResult<GitHubConnectionState> = GitHubConnectionResult.Success(GitHubConnectionState.Disconnected)
    var seededConnectUrl: GitHubConnectionResult<String> = GitHubConnectionResult.Success("")
    var seededDisconnect: GitHubConnectionResult<Unit> = GitHubConnectionResult.Success(Unit)
    var failWith: CacConnectionDiagnostic? = null
    var failHttpStatus: Int? = null
    var stateDelayMillis: Long = 0
    var stateCalls = 0
        private set
    var connectUrlCalls = 0
        private set
    var disconnectCalls = 0
        private set

    private fun <T> respond(seeded: GitHubConnectionResult<T>): GitHubConnectionResult<T> =
        failWith?.let { GitHubConnectionResult.Failure(it, failHttpStatus) } ?: seeded

    override suspend fun getConnectionState(): GitHubConnectionResult<GitHubConnectionState> {
        stateCalls++
        if (stateDelayMillis > 0) delay(stateDelayMillis)
        return respond(seededState)
    }

    override suspend fun getConnectUrl(): GitHubConnectionResult<String> {
        connectUrlCalls++
        return respond(seededConnectUrl)
    }

    override suspend fun disconnect(): GitHubConnectionResult<Unit> {
        disconnectCalls++
        return respond(seededDisconnect)
    }

}
