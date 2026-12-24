package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.application.usecase.byok.ByokEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.LocalEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCaseImpl
import com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCaseImpl
import com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeProvidedCatalogPort
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeBiometricPort
import com.browntowndev.enclave.core.testing.FakeCleanupRepository
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeSetDefaultModelUseCase
import com.browntowndev.enclave.core.testing.FakeTtsProviderPort
import com.browntowndev.enclave.core.testing.FakeVaultMetadataPort
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Recording [AutoAssignLocalModelsUseCase] fake (ENC-28): counts invocations, does no assignment work. */
private class FakeAutoAssignLocalModelsUseCase :
    AutoAssignLocalModelsUseCase(
        getLocalModelAssetsUseCase = GetLocalModelAssetsUseCaseImpl(FakeLocalModelPort()),
        getDefaultModelsUseCase = GetDefaultModelsUseCaseImpl(FakeDefaultModelPort()),
        setDefaultModelUseCase = FakeSetDefaultModelUseCase(),
        getApiModelAssetsUseCase = GetApiModelAssetsUseCaseImpl(FakeApiModelPort()),
        getTtsProvidersUseCase = GetTtsProvidersUseCase(FakeTtsProviderPort()),
        getMediaProvidersUseCase = GetMediaProvidersUseCase(FakeMediaProviderPort()),
        capabilityPort = FakeLocalImageGenerationCapability(),
        observeProvidedRoster = ObserveProvidedRosterUseCase(FakeProvidedCatalogPort(), com.browntowndev.enclave.core.testing.FakeLiveProvidedCatalogPort()),
    ) {
    var invokeCallCount = 0

    override suspend fun invoke() {
        invokeCallCount++
    }
}

class DeleteAccountUseCaseTest {
    private val cloudSyncPort = FakeCloudSyncPort()
    private val authManager = FakeAuthManager()
    private val cleanupRepository = FakeCleanupRepository()
    private val cryptoManager = FakeCryptoManagerPort()
    private val biometricPort = FakeBiometricPort()
    private val vaultMetadataPort = FakeVaultMetadataPort()
    private val autoAssignLocalModelsUseCase = FakeAutoAssignLocalModelsUseCase()
    private val enabledModelsPort =
        FakeEnabledModelsPort(
            EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
        )
    private val byokEnabledModelsPort =
        FakeByokEnabledModelsPort(
            ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-1"), isSeeded = true),
        )
    private val localEnabledModelsPort =
        FakeLocalEnabledModelsPort(
            LocalEnabledModelsState(enabledConfigIds = setOf("cfg-loc-1"), isSeeded = true),
        )
    private val liveCatalogPort = FakeLiveProvidedCatalogPort()
    private val useCase =
        DeleteAccountUseCase(
            cloudSyncPort = cloudSyncPort,
            authManager = authManager,
            cleanupRepository = cleanupRepository,
            cryptoManager = cryptoManager,
            biometricPort = biometricPort,
            vaultMetadataPort = vaultMetadataPort,
            autoAssignLocalModelsUseCase = autoAssignLocalModelsUseCase,
            enabledModelsGuard = EnabledModelsGuard(enabledModelsPort),
            liveCatalogPort = liveCatalogPort,
            byokEnabledModelsGuard = ByokEnabledModelsGuard(byokEnabledModelsPort),
            localEnabledModelsGuard = LocalEnabledModelsGuard(localEnabledModelsPort),
        )

    @Test
    fun `S8 cloud purge succeeds then signOut and full local teardown run`() =
        runTest {
            val result = useCase()

            assertTrue(result.isSuccess)
            assertEquals(1, authManager.signOutCallCount)
            assertEquals(1, cryptoManager.clearKeyCallCount)
            assertEquals(listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY), biometricPort.clearSecureValueCalls)
            assertEquals(1, vaultMetadataPort.clearCallCount)
            assertEquals(1, cloudSyncPort.count("stopListeningAndAwait"))
            assertEquals(1, cleanupRepository.clearAllDataCallCount)
            assertEquals(0, cleanupRepository.clearUserContentCallCount)
            assertEquals(1, cloudSyncPort.count("clearLocalPersistence"))
            assertEquals(1, autoAssignLocalModelsUseCase.invokeCallCount)
            assertEquals(EnabledModelsState(), enabledModelsPort.getState())
            assertEquals(ByokEnabledModelsState(), byokEnabledModelsPort.getState())
            assertEquals(LocalEnabledModelsState(), localEnabledModelsPort.getState())
            assertEquals(1, liveCatalogPort.clearCalls)
        }

    @Test
    fun `live catalog clear failure does not stop local teardown`() =
        runTest {
            liveCatalogPort.clearFailure = IllegalStateException("live catalog clear failed")

            val result = useCase()

            assertTrue(result.isSuccess)
            assertEquals(1, liveCatalogPort.clearCalls)
            assertEquals(1, cryptoManager.clearKeyCallCount)
            assertEquals(1, cleanupRepository.clearAllDataCallCount)
            assertEquals(1, cloudSyncPort.count("clearLocalPersistence"))
            assertEquals(EnabledModelsState(), enabledModelsPort.getState())
        }

    @Test
    fun `S9 signOut failure is returned after successful purge while still wiping local data`() =
        runTest {
            authManager.signOutResult = Result.failure(Exception("session expired"))

            val result = useCase()

            assertTrue(result.isFailure)
            assertEquals("session expired", result.exceptionOrNull()?.message)
            assertEquals(1, authManager.signOutCallCount)
            assertEquals(1, cryptoManager.clearKeyCallCount)
            assertEquals(listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY), biometricPort.clearSecureValueCalls)
            assertEquals(1, vaultMetadataPort.clearCallCount)
            assertEquals(1, cleanupRepository.clearAllDataCallCount)
            assertEquals(1, cloudSyncPort.count("clearLocalPersistence"))
            assertEquals(1, autoAssignLocalModelsUseCase.invokeCallCount)
            assertEquals(EnabledModelsState(), enabledModelsPort.getState())
            assertEquals(1, liveCatalogPort.clearCalls)
        }

    @Test
    fun `E5 cloud purge failure skips signOut and local wipe`() =
        runTest {
            cloudSyncPort.deleteUserAccountResult = Result.failure(Exception("network error"))

            val result = useCase()

            assertTrue(result.isFailure)
            assertEquals("network error", result.exceptionOrNull()?.message)
            assertEquals(0, authManager.signOutCallCount)
            assertEquals(0, cryptoManager.clearKeyCallCount)
            assertTrue(biometricPort.clearSecureValueCalls.isEmpty())
            assertEquals(0, vaultMetadataPort.clearCallCount)
            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            assertEquals(0, cloudSyncPort.count("clearLocalPersistence"))
            assertEquals(0, liveCatalogPort.clearCalls)
            assertEquals(0, autoAssignLocalModelsUseCase.invokeCallCount)
            assertEquals(
                EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                enabledModelsPort.getState(),
            )
        }
}
