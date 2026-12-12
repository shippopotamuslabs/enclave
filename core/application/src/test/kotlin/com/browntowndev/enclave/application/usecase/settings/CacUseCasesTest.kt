package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CacUseCasesTest {
    @Test
    fun `saveCacMcpPassword delegates to CacCredentialPort`() =
        runTest {
            val port = FakeCacCredentialPort()
            val useCase = SaveCacMcpPasswordUseCase(port)

            useCase("  cac-secret  ")

            assertEquals(1, port.saveCallCount)
            assertEquals("cac-secret", port.storedPassword)
        }

    @Test
    fun `clearCacMcpPassword delegates to CacCredentialPort`() =
        runTest {
            val port = FakeCacCredentialPort()
            port.saveCacMcpPassword("cac-secret")
            val useCase = ClearCacMcpPasswordUseCase(port)

            useCase()

            assertEquals(1, port.clearCallCount)
            assertNull(port.storedPassword)
        }

    @Test
    fun `saveCacConfig delegates to SettingsPort`() =
        runTest {
            val settingsPort = FakeSettingsPort()
            val useCase = SaveCacConfigUseCase(settingsPort)
            val config = CacConfig(daemonUrl = "https://example.com", defaultEnvironment = "stratum")

            useCase(config)

            assertEquals(config, settingsPort.settingsFlow.first().cacConfig)
        }

    @Test
    fun `clearCacConfig delegates to SettingsPort`() =
        runTest {
            val settingsPort = FakeSettingsPort()
            settingsPort.saveCacConfig(CacConfig(daemonUrl = "https://example.com"))
            val useCase = ClearCacConfigUseCase(settingsPort)

            useCase()

            assertEquals(CacConfig(), settingsPort.settingsFlow.first().cacConfig)
        }
}
