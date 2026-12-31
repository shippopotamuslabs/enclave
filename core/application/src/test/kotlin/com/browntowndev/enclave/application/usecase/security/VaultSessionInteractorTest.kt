package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeSyncOrchestrator
import com.browntowndev.enclave.application.port.repository.SettingsData
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class VaultSessionInteractorTest {
    private val cryptoManager = FakeCryptoManagerPort()
    private val cloudSyncPort = FakeCloudSyncPort()
    private val settingsRepository = FakeSettingsPort()
    private val syncOrchestrator = FakeSyncOrchestrator()

    private lateinit var interactor: VaultSessionInteractor

    @BeforeEach
    fun setUp() {
        interactor =
            VaultSessionInteractor(
                cryptoManager = cryptoManager,
                cloudSyncPort = cloudSyncPort,
                settingsRepository = settingsRepository,
                syncOrchestrator = syncOrchestrator,
            )
    }

    @Test
    fun `isVaultLocked reflects cached key`() {
        cryptoManager.isDeviceKeyAvailableValue = false
        assertTrue(interactor.isVaultLocked())
        cryptoManager.isDeviceKeyAvailableValue = true
        assertFalse(interactor.isVaultLocked())
    }

    @Test
    fun `onboardingCompleted reads first settings emission`() =
        runTest {
            settingsRepository.seed(SettingsData(onboardingCompleted = true))

            assertTrue(interactor.onboardingCompleted())
            assertFalse(
                VaultSessionInteractor(
                    cryptoManager,
                    cloudSyncPort,
                    FakeSettingsPort(SettingsData(onboardingCompleted = false)),
                    syncOrchestrator,
                ).onboardingCompleted(),
            )
        }

    @Test
    fun `startInitialSync delegates to orchestrator`() =
        runTest {
            assertTrue(interactor.startInitialSync(initialUpload = true).isSuccess)
            assertEquals(listOf(true), syncOrchestrator.awaitCalls)
        }

}
