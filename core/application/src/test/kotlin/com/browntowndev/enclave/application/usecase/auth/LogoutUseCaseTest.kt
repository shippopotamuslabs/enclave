package com.browntowndev.enclave.application.usecase.auth

import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.application.usecase.byok.ByokEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.LocalEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCaseImpl
import com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.settings.AutoAssignLocalModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.GetTtsProvidersUseCase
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
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeVaultMetadataPort
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import com.browntowndev.enclave.domain.model.config.ByokEnabledModelsState
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.LocalEnabledModelsState
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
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

class LogoutUseCaseTest {
    private val authManager = FakeAuthManager()
    private val cleanupRepository = FakeCleanupRepository()
    private val cloudSyncPort = FakeCloudSyncPort()
    private val autoAssignLocalModelsUseCase = FakeAutoAssignLocalModelsUseCase()
    private val cryptoManager = FakeCryptoManagerPort()
    private val biometricPort = FakeBiometricPort()
    private val vaultMetadataPort = FakeVaultMetadataPort()
    private val enabledModelsPort =
        FakeEnabledModelsPort(
            EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
        )
    private val enabledModelsGuard = EnabledModelsGuard(enabledModelsPort)
    private val byokEnabledModelsPort =
        FakeByokEnabledModelsPort(
            ByokEnabledModelsState(enabledConfigIds = setOf("cfg-or-1"), isSeeded = true),
        )
    private val localEnabledModelsPort =
        FakeLocalEnabledModelsPort(
            LocalEnabledModelsState(enabledConfigIds = setOf("cfg-loc-1"), isSeeded = true),
        )
    private val liveCatalogPort = FakeLiveProvidedCatalogPort()
    private val settingsPort = FakeSettingsPort()
    private val logoutUseCase =
        LogoutUseCase(
            authManager,
            cleanupRepository,
            cloudSyncPort,
            autoAssignLocalModelsUseCase,
            cryptoManager,
            biometricPort,
            vaultMetadataPort,
            enabledModelsGuard,
            liveCatalogPort,
            ByokEnabledModelsGuard(byokEnabledModelsPort),
            LocalEnabledModelsGuard(localEnabledModelsPort),
            settingsPort,
        )

    @Test
    fun `invoke signs out and executes full vault and account data teardown`() =
        runTest {
            authManager.signOutResult = Result.success(Unit)
            cryptoManager.hasCachedKeyValue = true
            vaultMetadataPort.salt = "salt"
            vaultMetadataPort.wrappedDek = "wrapped"
            vaultMetadataPort.verificationData = "verif"

            logoutUseCase()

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
            assertEquals(
                AccountPresenceChoice.NoAccount,
                settingsPort.settingsFlow.first().accountPresenceChoice,
            )
        }

    @Test
    fun `invoke still completes teardown when presence recording throws`() =
        runTest {
            authManager.signOutResult = Result.success(Unit)
            settingsPort.shouldThrowOnUpdateAccountPresenceChoice = true

            val result = logoutUseCase()

            assertTrue(result.isSuccess)
            assertEquals(1, cryptoManager.clearKeyCallCount)
            assertEquals(1, cleanupRepository.clearAllDataCallCount)
            assertNull(settingsPort.settingsFlow.first().accountPresenceChoice)
        }

    @Test
    fun `invoke still completes teardown when the live catalog clear throws`() =
        runTest {
            authManager.signOutResult = Result.success(Unit)
            liveCatalogPort.clearFailure = IllegalStateException("live catalog clear failed")

            val result = logoutUseCase()

            assertTrue(result.isSuccess)
            assertEquals(1, liveCatalogPort.clearCalls)
            assertEquals(1, cryptoManager.clearKeyCallCount)
            assertEquals(1, cleanupRepository.clearAllDataCallCount)
            assertEquals(1, cloudSyncPort.count("clearLocalPersistence"))
            assertEquals(EnabledModelsState(), enabledModelsPort.getState())
        }

    @Test
    fun `invoke does not clear data on sign out failure`() =
        runTest {
            authManager.signOutResult = Result.failure(Exception("Sign out failed"))

            logoutUseCase()

            assertEquals(1, authManager.signOutCallCount)
            assertEquals(0, cryptoManager.clearKeyCallCount)
            assertTrue(biometricPort.clearSecureValueCalls.isEmpty())
            assertEquals(0, vaultMetadataPort.clearCallCount)
            assertEquals(0, cloudSyncPort.count("stopListeningAndAwait"))
            assertEquals(0, cleanupRepository.clearAllDataCallCount)
            assertEquals(0, cloudSyncPort.count("clearLocalPersistence"))
            assertEquals(0, liveCatalogPort.clearCalls)
            assertEquals(0, autoAssignLocalModelsUseCase.invokeCallCount)
            assertEquals(
                EnabledModelsState(enabledModelIds = setOf("openai/gpt-5"), isSeeded = true),
                enabledModelsPort.getState(),
            )
            assertNull(settingsPort.settingsFlow.first().accountPresenceChoice)
        }

    @Test
    fun `invoke isolates failures so DEK biometric metadata and persistence still wipe when clearAllData fails`() =
        runTest {
            authManager.signOutResult = Result.success(Unit)
            val failingCleanup =
                object : com.browntowndev.enclave.application.port.repository.CleanupPort {
                    var calls = 0

                    override suspend fun clearAllData() {
                        calls++
                        throw IllegalStateException("Database error")
                    }

                    override suspend fun clearUserContent() = Unit

                    override suspend fun deleteAllArtifacts() = Unit
                }
            val useCase =
                LogoutUseCase(
                    authManager,
                    failingCleanup,
                    cloudSyncPort,
                    autoAssignLocalModelsUseCase,
                    cryptoManager,
                    biometricPort,
                    vaultMetadataPort,
                    enabledModelsGuard,
                    liveCatalogPort,
                    ByokEnabledModelsGuard(byokEnabledModelsPort),
                    LocalEnabledModelsGuard(localEnabledModelsPort),
                    settingsPort,
                )

            val result = useCase()

            assertTrue(result.isSuccess)
            assertEquals(1, authManager.signOutCallCount)
            assertEquals(1, failingCleanup.calls)
            assertEquals(1, cryptoManager.clearKeyCallCount)
            assertEquals(listOf(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY), biometricPort.clearSecureValueCalls)
            assertEquals(1, vaultMetadataPort.clearCallCount)
            assertEquals(1, cloudSyncPort.count("stopListeningAndAwait"))
            assertEquals(1, cloudSyncPort.count("clearLocalPersistence"))
            assertEquals(1, autoAssignLocalModelsUseCase.invokeCallCount)
            assertEquals(EnabledModelsState(), enabledModelsPort.getState())
            assertEquals(1, liveCatalogPort.clearCalls)
        }
}
