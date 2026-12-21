package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeGitHubConnectionPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** ENC-1024: use cases pass the fake port's seeded results through. */
class GitHubConnectionUseCasesTest {
    private val fake = FakeGitHubConnectionPort()
    private val getConnection = GetGitHubConnectionUseCase(fake)
    private val getConnectUrl = GetGitHubConnectUrlUseCase(fake)
    private val disconnect = DisconnectGitHubUseCase(fake)

    @Test
    fun getConnection_successAndFailurePassthrough() =
        runTest {
            val connected = GitHubConnectionState.Connected("octocat", listOf("a/repo"))
            fake.seededState = GitHubConnectionResult.Success(connected)
            assertEquals(GitHubConnectionResult.Success(connected), getConnection())
            assertEquals(1, fake.stateCalls)
            fake.failure = GitHubConnectionResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED)
            assertEquals(
                GitHubConnectionResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                getConnection(),
            )
        }

    @Test
    fun getConnectUrl_urlPassthrough_failurePassthrough() =
        runTest {
            fake.seededConnectUrl = GitHubConnectionResult.Success("https://example.com/connect")
            assertEquals(GitHubConnectionResult.Success("https://example.com/connect"), getConnectUrl())
            fake.failure = GitHubConnectionResult.Failure(CacConnectionDiagnostic.UNREACHABLE)
            assertEquals(GitHubConnectionResult.Failure(CacConnectionDiagnostic.UNREACHABLE), getConnectUrl())
        }

    @Test
    fun disconnect_successPassthrough() =
        runTest {
            assertEquals(GitHubConnectionResult.Success(Unit), disconnect())
            assertEquals(1, fake.disconnectCalls)
        }
}
