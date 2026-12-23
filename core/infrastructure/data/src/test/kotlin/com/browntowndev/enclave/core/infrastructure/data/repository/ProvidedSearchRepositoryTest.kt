package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import kotlinx.coroutines.test.runTest
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

/**
 * ENC-1156: the Provided proxy client posts to the function endpoints
 * with the ID token and maps raw upstream bodies through the existing
 * BYOK repository mapping; HTTP failures map to distinct
 * [ProvidedSearchProxyException] codes.
 */
class ProvidedSearchRepositoryTest {
    private fun makeRepository(
        interceptor: StubHttpInterceptor,
        tokenPort: FakeProvidedInferenceTokenPort = FakeProvidedInferenceTokenPort(),
        endpointsPort: FakeProvidedEndpointsPort = FakeProvidedEndpointsPort(),
    ): ProvidedSearchRepository =
        ProvidedSearchRepository(
            okHttpClient = stubHttpClient(interceptor),
            tokenPort = tokenPort,
            endpointsPort = endpointsPort,
            loggingPort = FakeLoggingPort(),
            tavilySearchRepository = TavilySearchRepository(),
            exaSearchRepository = ExaSearchRepository(),
            xSearchRepository = XSearchRepository(),
        )

    @Test
    fun `tavilySearch posts to the proxy endpoint with the ID token and maps the response`() =
        runTest {
            val interceptor = StubHttpInterceptor()
            interceptor.respondToAll(
                code = 200,
                body =
                    """{"results":[{"title":"Android 17","url":"https://developer.android.com","content":"Local network permission","score":0.91}]}""",
            )
            val repository = makeRepository(interceptor)

            val result = repository.tavilySearch("android 17 local network")

            assertTrue(result.contains(""""query":"android 17 local network""""))
            assertTrue(result.contains(""""title":"Android 17""""))
            val request = interceptor.requests.single()
            assertEquals("https://example.test/providedWebSearch", request.url.toString())
            assertEquals("Bea" + "rer " + "test" + "-id-token", request.header("Authorization"))
            val bodyBuffer = Buffer()
            request.body!!.writeTo(bodyBuffer)
            assertTrue(bodyBuffer.readUtf8().contains(""""query":"android 17 local network""""))
        }

    @Test
    fun `exaSearch maps highlights through the existing Exa mapping`() =
        runTest {
            val interceptor = StubHttpInterceptor()
            interceptor.respondToAll(
                code = 200,
                body =
                    """{"results":[{"title":"T","url":"https://example.com/a","highlights":["one","two"],"score":0.5}]}""",
            )
            val repository = makeRepository(interceptor)

            val result = repository.exaSearch("cats")

            assertTrue(result.contains("one"))
            assertTrue(result.contains("two"))
            assertEquals(
                "https://example.test/providedExaSearch",
                interceptor.requests
                    .single()
                    .url
                    .toString(),
            )
        }

    @Test
    fun `xSearch maps the raw X body through the existing X mapping`() =
        runTest {
            val interceptor = StubHttpInterceptor()
            interceptor.respondToAll(
                code = 200,
                body =
                    """{"data":[{"id":"2","text":"High impact post","author_id":"u2","public_metrics":{"retweet_count":100,"reply_count":10,"like_count":500,"impression_count":10000}}],"includes":{"users":[{"id":"u2","name":"User Two","username":"user2"}]}}""",
            )
            val repository = makeRepository(interceptor)

            val result = repository.xSearch("launch", "relevancy")

            assertTrue(result.contains("High impact post"))
            assertTrue(result.contains("user2"))
            assertEquals(
                "https://example.test/providedXSearch",
                interceptor.requests
                    .single()
                    .url
                    .toString(),
            )
        }

    @Test
    fun `HTTP failures map to distinct proxy error codes`() =
        runTest {
            val cases =
                listOf(
                    Triple(401, "unauthenticated", ProvidedSearchProxyException.CODE_UNAUTHENTICATED),
                    Triple(403, "entitlement_required", ProvidedSearchProxyException.CODE_ENTITLEMENT_REQUIRED),
                    Triple(402, "allowance_exhausted", ProvidedSearchProxyException.CODE_ALLOWANCE_EXHAUSTED),
                    Triple(429, "rate_limited", ProvidedSearchProxyException.CODE_RATE_LIMITED),
                    Triple(400, "invalid_request", ProvidedSearchProxyException.CODE_INVALID_REQUEST),
                    Triple(503, "search_not_configured", ProvidedSearchProxyException.CODE_NOT_CONFIGURED),
                    Triple(502, "upstream_error", ProvidedSearchProxyException.CODE_UPSTREAM_ERROR),
                    Triple(500, "", ProvidedSearchProxyException.CODE_UPSTREAM_ERROR),
                )
            for ((status, bodyCode, expectedCode) in cases) {
                val interceptor = StubHttpInterceptor()
                interceptor.respondToAll(
                    code = status,
                    body = """{"error":{"code":"$bodyCode","message":"failure"}}""",
                )
                val repository = makeRepository(interceptor)

                val error =
                    assertFailsWith<ProvidedSearchProxyException> {
                        repository.tavilySearch("cats")
                    }
                assertEquals(expectedCode, error.code, "HTTP $status ($bodyCode)")
            }
        }

    @Test
    fun `signed-out makes no request and reports unauthenticated`() =
        runTest {
            val interceptor = StubHttpInterceptor()
            val repository =
                makeRepository(
                    interceptor,
                    tokenPort = FakeProvidedInferenceTokenPort(token = null),
                )

            assertEquals(false, repository.isAvailable())
            val error =
                assertFailsWith<ProvidedSearchProxyException> {
                    repository.tavilySearch("cats")
                }
            assertEquals(ProvidedSearchProxyException.CODE_UNAUTHENTICATED, error.code)
            assertTrue(interceptor.requests.isEmpty())
        }

    @Test
    fun `missing endpoint reports not configured without a request`() =
        runTest {
            val interceptor = StubHttpInterceptor()
            val repository =
                makeRepository(
                    interceptor,
                    endpointsPort = FakeProvidedEndpointsPort(webSearchUrl = null),
                )

            val error =
                assertFailsWith<ProvidedSearchProxyException> {
                    repository.tavilySearch("cats")
                }
            assertEquals(ProvidedSearchProxyException.CODE_NOT_CONFIGURED, error.code)
            assertTrue(interceptor.requests.isEmpty())
        }

    @Test
    fun `malformed success body reports upstream error with cause`() =
        runTest {
            val interceptor = StubHttpInterceptor()
            interceptor.respondToAll(code = 200, body = "not json")
            val repository = makeRepository(interceptor)

            val error =
                assertFailsWith<ProvidedSearchProxyException> {
                    repository.tavilySearch("cats")
                }
            assertEquals(ProvidedSearchProxyException.CODE_UPSTREAM_ERROR, error.code)
            assertNotNull(error.cause)
        }

    @Test
    fun `credentialId rides beside the operation fields in the request body`() =
        runTest {
            val interceptor = StubHttpInterceptor()
            interceptor.respondToAll(
                code = 200,
                body = """{"results":[{"title":"T","url":"https://example.com/a","content":"C","score":0.5}]}""",
            )
            val repository = makeRepository(interceptor)

            repository.tavilySearch("cats", credentialId = "cred-1")

            val bodyBuffer = Buffer()
            interceptor.requests
                .single()
                .body!!
                .writeTo(bodyBuffer)
            val sent = bodyBuffer.readUtf8()
            assertTrue(sent.contains("\"query\":\"cats\""))
            assertTrue(sent.contains("\"credentialId\":\"cred-1\""))
        }

    @Test
    fun `404 credential_not_found maps to its distinct code`() =
        runTest {
            val interceptor = StubHttpInterceptor()
            interceptor.respondToAll(
                code = 404,
                body = """{"error":{"code":"credential_not_found","message":"BYOK credential not found."}}""",
            )
            val repository = makeRepository(interceptor)

            val error =
                assertFailsWith<ProvidedSearchProxyException> {
                    repository.tavilySearch("cats", credentialId = "cred-1")
                }
            assertEquals(ProvidedSearchProxyException.CODE_CREDENTIAL_NOT_FOUND, error.code)
        }
}
