package com.browntowndev.enclave.application.usecase.auth

import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCaseImpl
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCaseImpl
import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase
import com.browntowndev.enclave.application.usecase.media.LocalStableDiffusionTargetResolver
import com.browntowndev.enclave.application.usecase.media.SelectLocalImageGenerationBackendUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCaseImpl
import com.browntowndev.enclave.application.usecase.settings.AutoAssignLocalModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.GetTtsProvidersUseCase
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeQnnModelDirectoryPort
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeBiometricPort
import com.browntowndev.enclave.core.testing.FakeCleanupRepository
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeGpuCapability
import com.browntowndev.enclave.core.testing.FakeLocalImageGenerationCapability
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeMediaProviderPort
import com.browntowndev.enclave.core.testing.FakeModelConfigFetcher
import com.browntowndev.enclave.core.testing.FakeModelPackVerifierPort
import com.browntowndev.enclave.core.testing.FakeOptionalPackDecisionPort
import com.browntowndev.enclave.core.testing.FakeTtsProviderPort
import com.browntowndev.enclave.core.testing.FakeUtilityModelFile
import com.browntowndev.enclave.core.testing.FakeVaultMetadataPort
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
        setDefaultModelUseCase =
            SetDefaultModelUseCaseImpl(
                FakeDefaultModelPort(),
                FakeApiModelPort(),
                FakeLocalModelPort(),
                VerifyModelPackCompletenessUseCase(
                    FakeModelPackVerifierPort(),
                    ResolveModelCatalogUseCase(FakeModelConfigFetcher()),
                    FakeLocalImageGenerationCapability(),
                ),
                ResolveModelCatalogUseCase(FakeModelConfigFetcher()),
                FakeGpuCapability(),
                FakeLocalImageGenerationCapability(),
                LocalStableDiffusionTargetResolver(
                    FakeLocalModelPort(),
                    FakeUtilityModelFile(),
                    FakeGpuCapability(),
                    FakeLocalImageGenerationCapability(),
                    SelectLocalImageGenerationBackendUseCase(),
                    FakeQnnModelDirectoryPort(),
                ),
                FakeOptionalPackDecisionPort(),
                FakeQnnModelDirectoryPort(),
            ),
        getApiModelAssetsUseCase = GetApiModelAssetsUseCaseImpl(FakeApiModelPort()),
        getTtsProvidersUseCase = GetTtsProvidersUseCase(FakeTtsProviderPort()),
        getMediaProvidersUseCase = GetMediaProvidersUseCase(FakeMediaProviderPort()),
        capabilityPort = FakeLocalImageGenerationCapability(),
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
    private val logoutUseCase =
        LogoutUseCase(
            authManager,
            cleanupRepository,
            cloudSyncPort,
            autoAssignLocalModelsUseCase,
            cryptoManager,
            biometricPort,
            vaultMetadataPort,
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
            assertEquals(0, autoAssignLocalModelsUseCase.invokeCallCount)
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
        }
}
