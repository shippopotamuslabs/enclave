package com.browntowndev.enclave.application.usecase

import app.cash.turbine.test
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FakeSettingsRepositoryXSearchTest {
    @Test
    fun `initial X Search state is disabled`() =
        runTest {
            val repository = FakeSettingsPort()
            repository.settingsFlow.test {
                val settings = awaitItem()
                // Assuming xSearchEnabled and xApiKeyPresent exist in SettingsData
                assertFalse(settings.xSearchEnabled)
                assertFalse(settings.xApiKeyPresent)
            }
        }

    @Test
    fun `updateXSearchEnabled updates the flow`() =
        runTest {
            val repository = FakeSettingsPort()
            repository.settingsFlow.test {
                awaitItem() // Initial

                repository.updateXSearchEnabled(true)
                assertTrue(awaitItem().xSearchEnabled)

                repository.updateXSearchEnabled(false)
                assertFalse(awaitItem().xSearchEnabled)
            }
        }

    // ENC-568: presence is the single vault-marker derivation.
    @Test
    fun `saveXApiKey updates xApiKeyPresent in the flow`() =
        runTest {
            val repository = FakeSettingsPort()
            repository.settingsFlow.test {
                awaitItem() // Initial

                repository.saveXApiKey(ByokVaultCredentialMarker.aliasFor("cred-x-1"))
                val saved = awaitItem()
                assertTrue(saved.xApiKeyPresent)
                assertEquals("cred-x-1", saved.xVaultCredentialId)

                repository.clearXApiKey()
                val cleared = awaitItem()
                assertFalse(cleared.xApiKeyPresent)
                assertEquals(null, cleared.xVaultCredentialId)
            }
        }

    @Test
    fun `saveXApiKey with a non-marker value does not mark present`() =
        runTest {
            val repository = FakeSettingsPort()

            repository.saveXApiKey("test-key")

            val saved = repository.settingsFlow.first()
            assertFalse(saved.xApiKeyPresent)
            assertEquals(null, saved.xVaultCredentialId)
        }
}
