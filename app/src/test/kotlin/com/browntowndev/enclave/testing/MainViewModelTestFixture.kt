package com.browntowndev.enclave.testing

import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.application.usecase.auth.GetAuthStateUseCase
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCaseImpl
import com.browntowndev.enclave.application.usecase.download.InitializeModelsUseCase
import com.browntowndev.enclave.application.usecase.security.DecryptBiometricDekUseCase
import com.browntowndev.enclave.application.usecase.security.GetBiometricDecryptCipherUseCase
import com.browntowndev.enclave.application.usecase.security.GetBiometricEncryptCipherUseCase
import com.browntowndev.enclave.application.usecase.security.StoreBiometricDekUseCase
import com.browntowndev.enclave.application.usecase.inference.ResumePendingIndexingUseCase
import com.browntowndev.enclave.application.usecase.security.StartInitialSyncUseCase
import com.browntowndev.enclave.application.usecase.security.UnlockVaultFromStoredMetadataUseCase
import com.browntowndev.enclave.application.usecase.security.VaultReconciler
import com.browntowndev.enclave.application.usecase.security.VaultSessionInteractor
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingRegenerationEnqueuePort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.application.usecase.update.CheckForAppUpdateUseCase
import com.browntowndev.enclave.application.usecase.update.DismissAppUpdateUseCase
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeBiometricPort
import com.browntowndev.enclave.core.testing.FakeCloudSyncPort
import com.browntowndev.enclave.core.testing.FakeCryptoManagerPort
import com.browntowndev.enclave.core.testing.FakeInstalledAppVersionPort
import com.browntowndev.enclave.core.testing.FakeSyncOrchestrator
import com.browntowndev.enclave.core.testing.FakeUpdateCheckPreferencesPort
import com.browntowndev.enclave.core.testing.FakeUpdateMetadataPort
import com.browntowndev.enclave.core.testing.FakeVaultMetadataPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.presentation.MainBiometricDeps
import com.browntowndev.enclave.presentation.MainStartupDeps
import com.browntowndev.enclave.presentation.MainVaultDeps
import com.browntowndev.enclave.presentation.MainViewModel

/**
 * Shared test fixture that constructs [MainViewModel] from overridable fakes
 * so `MainViewModel*Test` suites do not duplicate constructor wiring.
 */
class MainViewModelTestFixture {
    val events = mutableListOf<String>()
    val authManager = FakeAuthManager()
    val fakeDefaultModelPort = FakeDefaultModelPort()
    val fakeInitializeModelsUseCase = FakeInitializeModelsUseCase(events)
    var initializeModelsUseCase: InitializeModelsUseCase = fakeInitializeModelsUseCase
    val cryptoManager = FakeCryptoManagerPort()
    val cloudSyncPort = FakeCloudSyncPort()
    val vaultMetadataPort = FakeVaultMetadataPort()
    val biometricPort = FakeBiometricPort()
    val cipherPort = FakeBiometricCipherPort()
    val createVaultUseCase = FakeCreateVaultUseCase()
    val unlockVaultUseCase = FakeUnlockVaultUseCase()
    val detectVaultReconciliationStateUseCase = FakeDetectVaultReconciliationStateUseCase(events)
    val adoptCloudVaultUseCase = FakeAdoptCloudVaultUseCase(events)
    val bootstrapCloudVaultFromLocalUseCase = FakeBootstrapCloudVaultFromLocalUseCase(events)
    val startCloudSyncListeningUseCase = FakeStartCloudSyncListeningUseCase(events)
    val loggingPort = FakeLoggingPort()
    val errorHandler = FakeViewModelErrorHandler()
    val syncOrchestrator = FakeSyncOrchestrator()
    val settingsPort = FakeSettingsPort()
    val updateMetadataPort = FakeUpdateMetadataPort()
    val installedAppVersionPort = FakeInstalledAppVersionPort()
    val updateCheckPreferencesPort = FakeUpdateCheckPreferencesPort()
    var clock = TestClock()
    val embeddingRegenerationEnqueuePort = FakeEmbeddingRegenerationEnqueuePort()
    val resumePendingIndexingCalls: Int
        get() = embeddingRegenerationEnqueuePort.resumeCount

    fun createViewModel(): MainViewModel {
        val vaultSession =
            VaultSessionInteractor(
                cryptoManager = cryptoManager,
                cloudSyncPort = cloudSyncPort,
                vaultMetadataPort = vaultMetadataPort,
                biometricPort = biometricPort,
                settingsRepository = settingsPort,
                syncOrchestrator = syncOrchestrator,
            )
        val vaultReconciler =
            VaultReconciler(
                cryptoManager = cryptoManager,
                cloudSyncPort = cloudSyncPort,
                vaultMetadataPort = vaultMetadataPort,
                detectVaultReconciliationStateUseCase = detectVaultReconciliationStateUseCase,
                bootstrapCloudVaultFromLocalUseCase = bootstrapCloudVaultFromLocalUseCase,
                unlockVaultFromStoredMetadataUseCase =
                    UnlockVaultFromStoredMetadataUseCase(
                        unlockVaultUseCase = unlockVaultUseCase,
                        cryptoManager = cryptoManager,
                        vaultMetadataPort = vaultMetadataPort,
                        cloudSyncPort = cloudSyncPort,
                    ),
                createVaultUseCase = createVaultUseCase,
                adoptCloudVaultUseCase = adoptCloudVaultUseCase,
                startInitialSyncUseCase =
                    StartInitialSyncUseCase(
                        syncOrchestrator = syncOrchestrator,
                        entitlementPort = FakeEntitlementPort(EntitlementState.Entitled()),
                        embeddingRegenerationEnqueuePort = embeddingRegenerationEnqueuePort,
                    ),
            )
        return MainViewModel(
            startupDeps =
                MainStartupDeps(
                    getAuthStateUseCase = GetAuthStateUseCase(authManager),
                    loginWithGoogleUseCase =
                        LoginWithGoogleUseCase(
                            authManager,
                            com.browntowndev.enclave.application.usecase.auth
                                .RecordAccountPresenceChoiceUseCase(settingsPort),
                        ),
                    initializeModelsUseCase = initializeModelsUseCase,
                    resumePendingIndexingUseCase = ResumePendingIndexingUseCase(embeddingRegenerationEnqueuePort),
                    checkForAppUpdateUseCase =
                        CheckForAppUpdateUseCase(
                            updateMetadataPort,
                            installedAppVersionPort,
                            updateCheckPreferencesPort,
                            clock,
                        ),
                    dismissAppUpdateUseCase = DismissAppUpdateUseCase(updateCheckPreferencesPort),
                    getDefaultModelsUseCase = GetDefaultModelsUseCaseImpl(fakeDefaultModelPort),
                ),
            vaultDeps =
                MainVaultDeps(
                    vaultSession = vaultSession,
                    createVaultUseCase = createVaultUseCase,
                    unlockVaultUseCase = unlockVaultUseCase,
                    vaultReconciler = vaultReconciler,
                ),
            biometricDeps =
                MainBiometricDeps(
                    getBiometricEncryptCipherUseCase = GetBiometricEncryptCipherUseCase(cipherPort),
                    getBiometricDecryptCipherUseCase = GetBiometricDecryptCipherUseCase(cipherPort),
                    storeBiometricDekUseCase = StoreBiometricDekUseCase(cipherPort),
                    decryptBiometricDekUseCase = DecryptBiometricDekUseCase(cipherPort),
                ),
            loggingPort = loggingPort,
            errorHandler = errorHandler,
        )
    }
}
