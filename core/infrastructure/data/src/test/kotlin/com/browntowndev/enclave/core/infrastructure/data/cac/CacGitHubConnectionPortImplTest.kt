package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** ENC-1024: dashboard account routes over the scripted interceptor stub. */
class CacGitHubConnectionPortImplTest {
    private val server = StubCacServer()
    private val port =
        CacGitHubConnectionPortImpl(server.okHttpClient, FirebaseIdTokenProvider { "test-id-token" }, BASE)

    private fun enqueueSummary(login: String? = "octocat", repos: String = "[\"a/repo\"]", connected: Boolean = true) {
        val loginJson = login?.let { "\"$it\"" } ?: "null"
        server.enqueue(
            StubResponse(
                200,
                """{"installationId":"123","accountLogin":$loginJson,"accountId":"42","registeredAt":"2026-01-01","repositories":$repos,"connected":$connected}""",
            ),
        )
    }

    @Test
    fun connectedPayload_connectedStateAndBearerHeader() =
        runTest {
            enqueueSummary()
            assertEquals(
                GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("a/repo"))),
                port.getConnectionState(),
            )
            val req = server.requests.single()
            assertEquals("GET", req.method)
            assertEquals("$BASE/api/account/github-installation", req.url)
            assertEquals("Bearer test-id-token", req.authorization)
        }

    @Test
    fun disconnectedWhenRevokedOrLoginMissing() =
        runTest {
            enqueueSummary(connected = false)
            assertEquals(GitHubConnectionResult.Success(GitHubConnectionState.Disconnected), port.getConnectionState())
            enqueueSummary(login = null)
            assertEquals(GitHubConnectionResult.Success(GitHubConnectionState.Disconnected), port.getConnectionState())
        }

    @Test
    fun missingRepositories_isEmptyList() =
        runTest {
            server.enqueue(StubResponse(200, """{"accountLogin":"octocat","connected":true}"""))
            assertEquals(GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", emptyList())), port.getConnectionState())
        }

    @Test
    fun unauthorizedAndServerError_areFailuresNotDisconnected() =
        runTest {
            server.enqueue(StubResponse(401, """{"error":"unauthorized"}"""))
            assertEquals(GitHubConnectionResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED), port.getConnectionState())
            server.enqueue(StubResponse(500, "boom"))
            assertEquals(GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO), port.getConnectionState())
        }

    @Test
    fun malformedJson_isFailure() =
        runTest {
            server.enqueue(StubResponse(200, "not json"))
            assertTrue(port.getConnectionState() is GitHubConnectionResult.Failure)
        }

    @Test
    fun signedOut_isNotConfiguredAndNoRequestSent() =
        runTest {
            val signedOut =
                CacGitHubConnectionPortImpl(server.okHttpClient, FirebaseIdTokenProvider { null }, BASE)
            assertEquals(GitHubConnectionResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED), signedOut.getConnectionState())
            assertTrue(server.requests.isEmpty())
        }

    @Test
    fun connectUrl_returnsUrlStringFrom201() =
        runTest {
            server.enqueue(StubResponse(201, """{"url":"https://github.com/login/oauth/authorize?x=1"}"""))
            assertEquals(GitHubConnectionResult.Success("https://github.com/login/oauth/authorize?x=1"), port.getConnectUrl())
            assertEquals("$BASE/api/account/github/connect", server.requests.single().url)
        }

    @Test
    fun disconnect_okAndNotRegistered404_areSuccess_unauthorizedIsFailure() =
        runTest {
            server.enqueue(StubResponse(200, """{"ok":true}"""))
            assertEquals(GitHubConnectionResult.Success(Unit), port.disconnect())
            server.enqueue(StubResponse(404, """{"error":"no github app installation is registered"}"""))
            assertEquals(GitHubConnectionResult.Success(Unit), port.disconnect())
            server.enqueue(StubResponse(401, """{"error":"unauthorized"}"""))
            assertEquals(GitHubConnectionResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED), port.disconnect())
        }

    @Test
    fun dto_unknownFieldsIgnored_installationIdDropped() {
        val dto =
            parseGitHubInstallationSummary(
                """{"installationId":"999","accountId":"7","extra":[1,2],"accountLogin":"octocat","repositories":["r"],"connected":true}""",
            )
        assertEquals(GitHubConnectionState.Connected("octocat", listOf("r")), dto.toDomain())
    }

    private companion object {
        const val BASE = "https://daemon.example.com"
    }
}
