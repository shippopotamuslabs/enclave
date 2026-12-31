package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.EndpointProbeResult
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException

@DisplayName("CacEndpointResolver effective endpoint")
class CacEndpointResolverTest {
    private var gatewayUrl: String? = null
    private var daemonOverride: CacEndpoint? = null
    private lateinit var resolver: CacEndpointResolver

    @BeforeEach
    fun setup() {
        gatewayUrl = null
        daemonOverride = null
        resolver =
            CacEndpointResolver(
                FirebaseIdTokenProvider { null },
                CacGatewayUrlProvider { gatewayUrl },
                CacDaemonOverrideProvider { daemonOverride },
            )
    }

    @Test
    fun `gateway is the effective endpoint`() =
        runTest {
            gatewayUrl = TEST_GATEWAY_URL

            assertEquals(TEST_GATEWAY_URL, resolver.effectiveEndpointUrl())
            assertEquals(TEST_GATEWAY_URL, resolver.effectiveEndpointUrlOrNull())
        }

    @Test
    fun `no gateway and no debug override throws NotConfigured and resolves null`() =
        runTest {
            assertThrows<CacRemoteException.NotConfigured> { resolver.effectiveEndpointUrl() }
            assertNull(resolver.effectiveEndpointUrlOrNull())
        }

    @Test
    fun `debug override wins over the gateway`() =
        runTest {
            gatewayUrl = TEST_GATEWAY_URL
            daemonOverride =
                CacEndpoint(
                    mcpUrl = "https://daemon.example.com/mcp",
                    bearerToken = "debug-password",
                )

            assertEquals("https://daemon.example.com/mcp", resolver.effectiveEndpointUrl())
            assertEquals("https://daemon.example.com/mcp", resolver.effectiveEndpointUrlOrNull())
        }

    @Test
    fun `dashboard base url is the gateway url in gateway mode`() {
        gatewayUrl = TEST_GATEWAY_URL

        assertEquals(TEST_GATEWAY_URL, resolver.dashboardBaseUrl())
    }

    @Test
    fun `dashboard base url strips path from debug override mcp url`() {
        gatewayUrl = TEST_GATEWAY_URL
        daemonOverride =
            CacEndpoint(
                mcpUrl = "http://10.0.2.2:8080/mcp",
                bearerToken = "debug-password",
            )

        assertEquals("http://10.0.2.2:8080", resolver.dashboardBaseUrl())
    }

    @Test
    fun `dashboard base url is null for unparseable or authority-less override`() {
        daemonOverride = CacEndpoint(mcpUrl = "not a url", bearerToken = "debug-password")
        assertNull(resolver.dashboardBaseUrl())

        daemonOverride = CacEndpoint(mcpUrl = "/mcp", bearerToken = "debug-password")
        assertNull(resolver.dashboardBaseUrl())
    }

    @Test
    fun `dashboard base url is null when gateway is null`() {
        assertNull(resolver.dashboardBaseUrl())
    }

    @Test
    fun `dashboard base url is null for non-http scheme override`() {
        daemonOverride = CacEndpoint(mcpUrl = "ftp://daemon.test:21/mcp", bearerToken = "debug-password")

        assertNull(resolver.dashboardBaseUrl())
    }

    @Test
    fun `dashboard base url is null for out-of-range port override`() {
        daemonOverride = CacEndpoint(mcpUrl = "https://daemon.test:99999/mcp", bearerToken = "debug-password")

        assertNull(resolver.dashboardBaseUrl())
    }

    @Test
    fun `dashboard base url is null for port zero override`() {
        daemonOverride = CacEndpoint(mcpUrl = "https://daemon.test:0/mcp", bearerToken = "debug-password")

        assertNull(resolver.dashboardBaseUrl())
    }

    @Test
    fun `dashboard base url is null for blank gateway url`() {
        gatewayUrl = ""

        assertNull(resolver.dashboardBaseUrl())
    }

    private companion object {
        const val TEST_GATEWAY_URL = "https://us-central1-test-project.cloudfunctions.net/cacGateway"
    }
}

private const val TEST_GATEWAY_URL_REACHABILITY: String =
    "https://us-central1-test-project.cloudfunctions.net/cacGateway"

@DisplayName("CacEndpointResolver reachability probe")
class CacEndpointResolverReachabilityTest {
    private var gatewayUrl: String? = null
    private var interceptor: Interceptor = Interceptor { chain ->
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .build()
    }
    private lateinit var resolver: CacEndpointResolver

    @BeforeEach
    fun setup() {
        gatewayUrl = null
        val client = OkHttpClient.Builder().addInterceptor(interceptor).build()
        resolver =
            CacEndpointResolver(
                FirebaseIdTokenProvider { null },
                CacGatewayUrlProvider { gatewayUrl },
                CacDaemonOverrideProvider { null },
                client,
            )
    }

    @Test
    fun `any http response counts as reachable`() =
        runTest {
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY

            assertTrue(resolver.isEndpointReachable())
        }

    @Test
    fun `transport failure counts as unreachable`() =
        runTest {
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY
            interceptor = Interceptor { throw IOException("down") }
            val client = OkHttpClient.Builder().addInterceptor(interceptor).build()
            resolver =
                CacEndpointResolver(
                    FirebaseIdTokenProvider { null },
                    CacGatewayUrlProvider { gatewayUrl },
                    CacDaemonOverrideProvider { null },
                    client,
                )

            assertFalse(resolver.isEndpointReachable())
        }

    @Test
    fun `no endpoint is unreachable without probing`() =
        runTest {
            assertFalse(resolver.isEndpointReachable())
        }

    @Test
    fun `probeEndpoint distinguishes unresolved live and cached`() =
        runTest {
            assertEquals(
                EndpointProbeResult.NO_ENDPOINT,
                resolver.probeEndpoint(),
            )
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY
            assertEquals(
                EndpointProbeResult.REACHABLE_LIVE,
                resolver.probeEndpoint(),
            )
            assertEquals(
                EndpointProbeResult.REACHABLE_CACHED,
                resolver.probeEndpoint(),
            )
        }

    // ENC-1356: one failed attempt inside a probe call retries and recovers.
    @Test
    fun `single failure then success recovers on retry`() =
        runTest {
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY
            var attempts = 0
            resolver = scriptedResolver { chain ->
                attempts++
                if (attempts == 1) throw IOException("cold start")
                okResponse(chain)
            }

            assertEquals(
                EndpointProbeResult.REACHABLE_LIVE,
                resolver.probeEndpoint(),
            )
            assertEquals(2, attempts)
        }

    // ENC-1356: consecutive failures with no recent success confirm CAC down.
    @Test
    fun `consecutive failures return the confirmed-down verdict`() =
        runTest {
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY
            var attempts = 0
            resolver = scriptedResolver {
                attempts++
                throw IOException("down")
            }

            val verdict = resolver.probeEndpoint()

            assertEquals(
                EndpointProbeResult.UNREACHABLE_CONFIRMED_LIVE,
                verdict,
            )
            assertTrue(verdict.isConfirmedDown)
            assertEquals(3, attempts)
        }

    // ENC-1356: failures are never cached; the next probe probes again.
    @Test
    fun `failures are not cached between probe calls`() =
        runTest {
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY
            var attempts = 0
            resolver = scriptedResolver {
                attempts++
                throw IOException("down")
            }

            resolver.probeEndpoint()
            val verdict = resolver.probeEndpoint()

            assertEquals(
                EndpointProbeResult.UNREACHABLE_CONFIRMED_LIVE,
                verdict,
            )
            assertEquals(6, attempts)
        }

    // ENC-1356: a recent live success overrides one fresh failed probe series.
    @Test
    fun `recent reachable success overrides a fresh failure inside the grace window`() =
        runTest {
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY
            var down = false
            resolver =
                scriptedResolver(
                    handler = { chain ->
                        if (down) throw IOException("down")
                        okResponse(chain)
                    },
                    successCacheNanos = 0L,
                )

            assertEquals(
                EndpointProbeResult.REACHABLE_LIVE,
                resolver.probeEndpoint(),
            )
            down = true

            assertEquals(
                EndpointProbeResult.REACHABLE_CACHED,
                resolver.probeEndpoint(),
            )
        }

    private fun okResponse(chain: Interceptor.Chain): Response =
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .build()

    private fun scriptedResolver(
        successCacheNanos: Long = 30_000_000_000L,
        graceWindowNanos: Long = 300_000_000_000L,
        handler: (Interceptor.Chain) -> Response,
    ): CacEndpointResolver {
        val client =
            OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain -> handler(chain) })
                .build()
        return CacEndpointResolver(
            FirebaseIdTokenProvider { null },
            CacGatewayUrlProvider { gatewayUrl },
            CacDaemonOverrideProvider { null },
            client,
            successCacheNanos = successCacheNanos,
            graceWindowNanos = graceWindowNanos,
        )
    }
}
