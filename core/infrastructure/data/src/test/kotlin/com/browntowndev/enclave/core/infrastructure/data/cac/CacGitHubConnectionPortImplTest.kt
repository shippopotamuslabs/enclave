package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionResult
import com.browntowndev.enclave.domain.model.cac.GitHubConnectionState
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** ENC-1024: dashboard account routes over the scripted interceptor stub. */
class CacGitHubConnectionPortImplTest {
    private val server = StubCacServer()

    private fun portWith(provider: FirebaseIdTokenProvider) =
        CacGitHubConnectionPortImpl(
            server.okHttpClient,
            CacEndpointResolver(
                provider,
                CacGatewayUrlProvider { BASE },
                CacDaemonOverrideProvider { null },
            ),
        )

    private val port = portWith(FirebaseIdTokenProvider { "test-id-token" })

    private fun enqueueSummary(
        login: String? = "octocat",
        repos: String = "[\"a/repo\"]",
        connected: Boolean = true,
    ) {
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
    fun objectFormRepositories_mixedShapes_listAllNames() =
        runTest {
            enqueueSummary(
                repos = """[{"fullName":"a/one"},{"full_name":"b/two"},{"name":"c/three"},"d/four"]""",
            )
            assertEquals(
                GitHubConnectionResult.Success(
                    GitHubConnectionState.Connected("octocat", listOf("a/one", "b/two", "c/three", "d/four")),
                ),
                port.getConnectionState(),
            )
        }

    @Test
    fun objectFormRepositories_fieldPriority_fullNameWinsThenFullName() =
        runTest {
            enqueueSummary(
                repos =
                    """[{"name":"x/name","full_name":"x/full_name","fullName":"x/fullName"},""" +
                        """{"name":"y/name","full_name":"y/full_name"}]""",
            )
            assertEquals(
                GitHubConnectionResult.Success(
                    GitHubConnectionState.Connected("octocat", listOf("x/fullName", "y/full_name")),
                ),
                port.getConnectionState(),
            )
        }

    @Test
    fun nonStringEntries_areDropped() =
        runTest {
            enqueueSummary(repos = """[42,true,null,{"id":1},["nested"],"a/one"]""")
            assertEquals(
                GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("a/one"))),
                port.getConnectionState(),
            )
        }

    @Test
    fun blankStringEntries_areDropped() =
        runTest {
            enqueueSummary(repos = """["", "   ", "a/one"]""")
            assertEquals(
                GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("a/one"))),
                port.getConnectionState(),
            )
        }

    @Test
    fun blankOnlyRepositories_isEmptyList() =
        runTest {
            enqueueSummary(repos = """["", "   "]""")
            assertEquals(
                GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", emptyList())),
                port.getConnectionState(),
            )
        }

    @Test
    fun objectBlankFullName_fallsThroughToFullName() =
        runTest {
            enqueueSummary(repos = """[{"fullName":"","full_name":"b/two","name":"b/name"}]""")
            assertEquals(
                GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("b/two"))),
                port.getConnectionState(),
            )
        }

    @Test
    fun numericAccountLogin_isDisconnected() =
        runTest {
            server.enqueue(StubResponse(200, """{"accountLogin":42,"repositories":["a/one"],"connected":true}"""))
            assertEquals(GitHubConnectionResult.Success(GitHubConnectionState.Disconnected), port.getConnectionState())
        }

    @Test
    fun booleanAccountLogin_isDisconnected() =
        runTest {
            server.enqueue(StubResponse(200, """{"accountLogin":true,"repositories":["a/one"],"connected":true}"""))
            assertEquals(GitHubConnectionResult.Success(GitHubConnectionState.Disconnected), port.getConnectionState())
        }

    @Test
    fun duplicateRepositories_deduplicatedPreservingFirstOrder() =
        runTest {
            enqueueSummary(repos = """["a/one","a/one","b/two"]""")
            assertEquals(
                GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("a/one", "b/two"))),
                port.getConnectionState(),
            )
        }

    @Test
    fun unauthorizedAndServerError_areFailuresNotDisconnected() =
        runTest {
            server.enqueue(StubResponse(401, """{"error":"unauthorized"}"""))
            server.enqueue(StubResponse(401, """{"error":"unauthorized"}"""))
            assertEquals(
                GitHubConnectionResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED, OperationErrorType.AUTH_UNAUTHENTICATED),
                port.getConnectionState(),
            )
            server.enqueue(StubResponse(500, "boom"))
            assertEquals(
                GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, OperationErrorType.HTTP_5XX),
                port.getConnectionState(),
            )
            server.enqueue(StubResponse(429, """{"error":"rate_limited"}"""))
            assertEquals(
                GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, OperationErrorType.RATE_LIMITED),
                port.getConnectionState(),
            )
            server.enqueue(StubResponse(404, """{"error":"not_found"}"""))
            assertEquals(
                GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, OperationErrorType.HTTP_4XX),
                port.getConnectionState(),
            )
        }

    @Test
    fun unauthorized401_forceRefreshesTokenAndRetriesOnceToSuccess() =
        runTest {
            var freshCalls = 0
            val provider =
                object : FirebaseIdTokenProvider {
                    override suspend fun idToken(): String? = "stale-token"

                    override suspend fun freshIdToken(): String? {
                        freshCalls++
                        return "fresh-token"
                    }
                }
            val refreshingPort = portWith(provider)
            server.enqueue(StubResponse(401, """{"error":"unauthorized"}"""))
            enqueueSummary()
            assertEquals(
                GitHubConnectionResult.Success(GitHubConnectionState.Connected("octocat", listOf("a/repo"))),
                refreshingPort.getConnectionState(),
            )
            assertEquals(1, freshCalls)
            assertEquals(2, server.requests.size)
            assertEquals("Bearer " + "stale-token", server.requests[0].authorization)
            assertEquals("Bearer " + "fresh-token", server.requests[1].authorization)
        }

    @Test
    fun unauthorized401Twice_retriesExactlyOnceThenFails() =
        runTest {
            var freshCalls = 0
            val provider =
                object : FirebaseIdTokenProvider {
                    override suspend fun idToken(): String? = "stale-token"

                    override suspend fun freshIdToken(): String? {
                        freshCalls++
                        return "fresh-token"
                    }
                }
            val refreshingPort = portWith(provider)
            server.enqueue(StubResponse(401, """{"error":"unauthorized"}"""))
            server.enqueue(StubResponse(401, """{"error":"unauthorized"}"""))
            assertEquals(
                GitHubConnectionResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED, OperationErrorType.AUTH_UNAUTHENTICATED),
                refreshingPort.getConnectionState(),
            )
            assertEquals(1, freshCalls)
            assertEquals(2, server.requests.size)
        }

    @Test
    fun malformedJson_isFailure() =
        runTest {
            server.enqueue(StubResponse(200, "not json"))
            assertTrue(port.getConnectionState() is GitHubConnectionResult.Failure)
            server.enqueue(StubResponse(200, """{"accountLogin":{},"repositories":[{}],"connected":true}"""))
            assertEquals(GitHubConnectionResult.Success(GitHubConnectionState.Disconnected), port.getConnectionState())
        }

    @Test
    fun signedOut_isNotConfiguredAndNoRequestSent() =
        runTest {
            val signedOut = portWith(FirebaseIdTokenProvider { null })
            assertEquals(GitHubConnectionResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED), signedOut.getConnectionState())
            assertTrue(server.requests.isEmpty())
            val failing = portWith(FirebaseIdTokenProvider { throw java.io.IOException("net") })
            assertEquals(GitHubConnectionResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO), failing.getConnectionState())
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
            server.enqueue(StubResponse(401, """{"error":"unauthorized"}"""))
            assertEquals(
                GitHubConnectionResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED, OperationErrorType.AUTH_UNAUTHENTICATED),
                port.disconnect(),
            )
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
