package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

@DisplayName("CacEndpointResolver effective endpoint")
class CacEndpointResolverTest {
    private lateinit var settingsPort: FakeSettingsPort
    private lateinit var credentialPort: FakeCacCredentialPort
    private var gatewayUrl: String? = null
    private var daemonOverride: CacDaemonOverride? = null
    private lateinit var resolver: CacEndpointResolver

    @BeforeEach
    fun setup() {
        settingsPort = FakeSettingsPort()
        credentialPort = FakeCacCredentialPort()
        gatewayUrl = null
        daemonOverride = null
        resolver =
            CacEndpointResolver(
                settingsPort,
                credentialPort,
                FirebaseIdTokenProvider { null },
                CacGatewayUrlProvider { gatewayUrl },
                CacDaemonOverrideProvider { daemonOverride },
            )
    }

    @Test
    fun `stored daemon url is ignored and the gateway is the effective endpoint`() =
        runTest {
            settingsPort.seed(SettingsData(cacConfig = CacConfig(daemonUrl = "https://daemon.example.com")))
            gatewayUrl = TEST_GATEWAY_URL

            assertEquals(TEST_GATEWAY_URL, resolver.effectiveEndpointUrl())
            assertEquals(TEST_GATEWAY_URL, resolver.effectiveEndpointUrlOrNull())
        }

    @Test
    fun `blank daemon url falls back to the gateway url`() =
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
                CacDaemonOverride(
                    mcpUrl = "https://daemon.example.com/mcp",
                    bearerToken = "debug-password",
                )

            assertEquals("https://daemon.example.com/mcp", resolver.effectiveEndpointUrl())
            assertEquals("https://daemon.example.com/mcp", resolver.effectiveEndpointUrlOrNull())
        }

    private companion object {
        const val TEST_GATEWAY_URL = "https://us-central1-test-project.cloudfunctions.net/cacGateway"
    }
}
