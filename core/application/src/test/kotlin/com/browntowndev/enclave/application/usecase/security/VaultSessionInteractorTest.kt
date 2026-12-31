package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.core.testing.FakeBiometricPort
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
    private val biometricPort = FakeBiometricPort()
    private val settingsRepository = FakeSettingsPort()
    private val syncOrchestrator = FakeSyncOrchestrator()

    private lateinit var interactor: VaultSessionInteractor

    @BeforeEach
    fun setUp() {
        interactor =
            VaultSessionInteractor(
                cryptoManager = cryptoManager,
                cloudSyncPort = cloudSyncPort,
                biometricPort = biometricPort,
                settingsRepository = settingsRepository,
                syncOrchestrator = syncOrchestrator,
            )
    }

    @Test
    fun `isVaultLocked reflects cached key`() {
        cryptoManager.hasCachedKeyValue = false
        assertTrue(interactor.isVaultLocked())
        cryptoManager.hasCachedKeyValue = true
        assertFalse(interactor.isVaultLocked())
    }

    @Test
    fun `biometric unlock possible requires locked available and secure value`() {
        biometricPort.isAvailable = true
        biometricPort.hasSecureValueValue = true
        assertTrue(interactor.isBiometricUnlockPossible(isLocked = true))
        assertFalse(interactor.isBiometricUnlockPossible(isLocked = false))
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
                    biometricPort,
                    FakeSettingsPort(SettingsData(onboardingCompleted = false)),
                    syncOrchestrator,
                ).onboardingCompleted(),
            )
        }

    @Test
    fun `startInitialSync delegates to orchestrator`() =
        runTest {
            assertTrue(interactor.startInitialSync(initialUpload = true).isSuccess)
            assertEquals(listOf(true), syncOrchestrator.startCalls)
        }

    @Test
    fun `clearKeyAndBiometricValue clears both stores`() {
        interactor.clearKeyAndBiometricValue()

        assertEquals(1, cryptoManager.clearKeyCallCount)
        assertEquals(1, biometricPort.clearSecureValueCalls.size)
    }

}
