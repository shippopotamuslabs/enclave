package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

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
    private var interceptor: okhttp3.Interceptor = okhttp3.Interceptor { chain ->
        okhttp3.Response.Builder()
            .request(chain.request())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .build()
    }
    private lateinit var resolver: CacEndpointResolver

    @org.junit.jupiter.api.BeforeEach
    fun setup() {
        gatewayUrl = null
        val client = okhttp3.OkHttpClient.Builder().addInterceptor(interceptor).build()
        resolver =
            CacEndpointResolver(
                FirebaseIdTokenProvider { null },
                CacGatewayUrlProvider { gatewayUrl },
                CacDaemonOverrideProvider { null },
                client,
            )
    }

    @org.junit.jupiter.api.Test
    fun `any http response counts as reachable`() =
        kotlinx.coroutines.test.runTest {
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY

            org.junit.jupiter.api.Assertions.assertTrue(resolver.isEndpointReachable())
        }

    @org.junit.jupiter.api.Test
    fun `transport failure counts as unreachable`() =
        kotlinx.coroutines.test.runTest {
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY
            interceptor = okhttp3.Interceptor { throw java.io.IOException("down") }
            val client = okhttp3.OkHttpClient.Builder().addInterceptor(interceptor).build()
            resolver =
                CacEndpointResolver(
                    FirebaseIdTokenProvider { null },
                    CacGatewayUrlProvider { gatewayUrl },
                    CacDaemonOverrideProvider { null },
                    client,
                )

            org.junit.jupiter.api.Assertions.assertFalse(resolver.isEndpointReachable())
        }

    @org.junit.jupiter.api.Test
    fun `no endpoint is unreachable without probing`() =
        kotlinx.coroutines.test.runTest {
            org.junit.jupiter.api.Assertions.assertFalse(resolver.isEndpointReachable())
        }

    @org.junit.jupiter.api.Test
    fun `probeEndpoint distinguishes unresolved live and cached`() =
        kotlinx.coroutines.test.runTest {
            org.junit.jupiter.api.Assertions.assertEquals(
                com.browntowndev.enclave.domain.model.cac.EndpointProbeResult.NO_ENDPOINT,
                resolver.probeEndpoint(),
            )
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY
            org.junit.jupiter.api.Assertions.assertEquals(
                com.browntowndev.enclave.domain.model.cac.EndpointProbeResult.REACHABLE_LIVE,
                resolver.probeEndpoint(),
            )
            org.junit.jupiter.api.Assertions.assertEquals(
                com.browntowndev.enclave.domain.model.cac.EndpointProbeResult.REACHABLE_CACHED,
                resolver.probeEndpoint(),
            )
        }

    // ENC-1356: one failed attempt inside a probe call retries and recovers.
    @org.junit.jupiter.api.Test
    fun `single failure then success recovers on retry`() =
        kotlinx.coroutines.test.runTest {
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY
            var attempts = 0
            resolver = scriptedResolver { chain ->
                attempts++
                if (attempts == 1) throw java.io.IOException("cold start")
                okResponse(chain)
            }

            org.junit.jupiter.api.Assertions.assertEquals(
                com.browntowndev.enclave.domain.model.cac.EndpointProbeResult.REACHABLE_LIVE,
                resolver.probeEndpoint(),
            )
            org.junit.jupiter.api.Assertions.assertEquals(2, attempts)
        }

    // ENC-1356: consecutive failures with no recent success confirm CAC down.
    @org.junit.jupiter.api.Test
    fun `consecutive failures return the confirmed-down verdict`() =
        kotlinx.coroutines.test.runTest {
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY
            var attempts = 0
            resolver = scriptedResolver {
                attempts++
                throw java.io.IOException("down")
            }

            val verdict = resolver.probeEndpoint()

            org.junit.jupiter.api.Assertions.assertEquals(
                com.browntowndev.enclave.domain.model.cac.EndpointProbeResult.UNREACHABLE_CONFIRMED_LIVE,
                verdict,
            )
            org.junit.jupiter.api.Assertions.assertTrue(verdict.isConfirmedDown)
            org.junit.jupiter.api.Assertions.assertEquals(3, attempts)
        }

    // ENC-1356: failures are never cached; the next probe probes again.
    @org.junit.jupiter.api.Test
    fun `failures are not cached between probe calls`() =
        kotlinx.coroutines.test.runTest {
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY
            var attempts = 0
            resolver = scriptedResolver {
                attempts++
                throw java.io.IOException("down")
            }

            resolver.probeEndpoint()
            val verdict = resolver.probeEndpoint()

            org.junit.jupiter.api.Assertions.assertEquals(
                com.browntowndev.enclave.domain.model.cac.EndpointProbeResult.UNREACHABLE_CONFIRMED_LIVE,
                verdict,
            )
            org.junit.jupiter.api.Assertions.assertEquals(6, attempts)
        }

    // ENC-1356: a recent live success overrides one fresh failed probe series.
    @org.junit.jupiter.api.Test
    fun `recent reachable success overrides a fresh failure inside the grace window`() =
        kotlinx.coroutines.test.runTest {
            gatewayUrl = TEST_GATEWAY_URL_REACHABILITY
            var down = false
            resolver = scriptedResolver { chain ->
                if (down) throw java.io.IOException("down")
                okResponse(chain)
            }
            resolver.successCacheNanos = 0L

            org.junit.jupiter.api.Assertions.assertEquals(
                com.browntowndev.enclave.domain.model.cac.EndpointProbeResult.REACHABLE_LIVE,
                resolver.probeEndpoint(),
            )
            down = true

            org.junit.jupiter.api.Assertions.assertEquals(
                com.browntowndev.enclave.domain.model.cac.EndpointProbeResult.REACHABLE_CACHED,
                resolver.probeEndpoint(),
            )
        }

    private fun okResponse(chain: okhttp3.Interceptor.Chain): okhttp3.Response =
        okhttp3.Response.Builder()
            .request(chain.request())
            .protocol(okhttp3.Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .build()

    private fun scriptedResolver(handler: (okhttp3.Interceptor.Chain) -> okhttp3.Response): CacEndpointResolver {
        val client =
            okhttp3.OkHttpClient.Builder()
                .addInterceptor(okhttp3.Interceptor { chain -> handler(chain) })
                .build()
        return CacEndpointResolver(
            FirebaseIdTokenProvider { null },
            CacGatewayUrlProvider { gatewayUrl },
            CacDaemonOverrideProvider { null },
            client,
        )
    }
}
