package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacConnectionTestRequest
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.testing.FakeCacConnectionTesterPort
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class TestCacConnectionUseCaseTest {
    private lateinit var settingsPort: FakeSettingsPort
    private lateinit var credentialPort: FakeCacCredentialPort
    private lateinit var testerPort: FakeCacConnectionTesterPort
    private lateinit var useCase: TestCacConnectionUseCase

    @BeforeEach
    fun setup() {
        settingsPort = FakeSettingsPort()
        credentialPort = FakeCacCredentialPort()
        testerPort = FakeCacConnectionTesterPort()
        useCase = TestCacConnectionUseCase(settingsPort, credentialPort, testerPort)
    }

    private suspend fun seedStored(
        url: String = "https://daemon.example.com",
        password: String? = "stored-secret",
    ) {
        settingsPort.seed(SettingsData(cacConfig = CacConfig(daemonUrl = url)))
        password?.let { credentialPort.saveCacMcpPassword(it) }
    }

    @Test
    fun `nothing configured anywhere fails NOT_CONFIGURED without calling the tester`() =
        runTest {
            val result = useCase(CacConnectionTestRequest())

            assertEquals(CacConnectionTestResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED), result)
            assertTrue(testerPort.requests.isEmpty())
        }

    @Test
    fun `draft url without any password fails NOT_CONFIGURED without calling the tester`() =
        runTest {
            val result = useCase(CacConnectionTestRequest(url = "https://daemon.example.com"))

            assertEquals(CacConnectionTestResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED), result)
            assertTrue(testerPort.requests.isEmpty())
        }

    @Test
    fun `stored config delegates exactly once and returns the tester result`() =
        runTest {
            seedStored()
            testerPort.nextResult =
                CacConnectionTestResult.Success(
                    environments = listOf(CacEnvironmentInfo(name = "stratum", status = CacEnvironmentStatus.PUBLISHED)),
                )

            val result = useCase(CacConnectionTestRequest())

            assertTrue(result is CacConnectionTestResult.Success)
            assertEquals(listOf(CacConnectionTestRequest()), testerPort.requests)
        }

    @Test
    fun `draft url and entered password delegate even when nothing is stored`() =
        runTest {
            testerPort.nextResult = CacConnectionTestResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED)
            val request = CacConnectionTestRequest(url = "https://other.example.com", enteredPassword = "entered-secret")

            val result = useCase(request)

            assertEquals(CacConnectionTestResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED), result)
            assertEquals(listOf(request), testerPort.requests)
        }

    @Test
    fun `entered password alone satisfies the configure check with a stored url`() =
        runTest {
            seedStored(password = null)
            testerPort.nextResult = CacConnectionTestResult.Success(environments = emptyList())

            val result = useCase(CacConnectionTestRequest(enteredPassword = "entered-secret"))

            assertTrue(result is CacConnectionTestResult.Success)
            assertEquals(1, testerPort.requests.size)
        }

    @Test
    fun `blank draft fields fall back to stored config`() =
        runTest {
            seedStored()
            testerPort.nextResult = CacConnectionTestResult.Success(environments = emptyList())

            val result = useCase(CacConnectionTestRequest(url = "  ", enteredPassword = "  "))

            assertTrue(result is CacConnectionTestResult.Success)
            assertEquals(1, testerPort.requests.size)
        }
}
