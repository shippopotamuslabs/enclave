package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.repository.SyncOrchestratorPort
import com.browntowndev.enclave.application.port.repository.SyncProgress
import com.browntowndev.enclave.application.port.security.BiometricPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Vault/session operations behind `MainViewModel` (ENC-24).
 *
 * Owns every repository/port dependency the app-startup ViewModel used to inject directly:
 * DEK cache state, biometric availability, onboarding flag reads, and initial cloud sync.
 * The ViewModel keeps only UI-state orchestration and depends on this interactor plus
 * single-purpose use cases.
 */
// ENC-943 (TooManyFunctions, 10 functions plus 2 flow properties): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
class VaultSessionInteractor
    @Inject
    constructor(
        private val cryptoManager: CryptoManagerPort,
        private val cloudSyncPort: CloudSyncPort,
        private val biometricPort: BiometricPort,
        private val settingsRepository: SettingsPort,
        private val syncOrchestrator: SyncOrchestratorPort,
    ) {
        fun isVaultLocked(): Boolean = !cryptoManager.hasCachedKey()

        fun isBiometricUnlockPossible(isLocked: Boolean): Boolean =
            isLocked &&
                biometricPort.isBiometricAvailable() &&
                biometricPort.hasSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)

        fun hasBiometricSecureValue(): Boolean = biometricPort.hasSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)

        /** Drops the cached DEK and any biometric-wrapped copy (stale biometric invalidation). */
        fun clearKeyAndBiometricValue() {
            cryptoManager.clearKey()
            biometricPort.clearSecureValue(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)
        }

        fun stopCloudListening() = cloudSyncPort.stopListening()

        fun cacheDek(dek: ByteArray): Result<Unit> = cryptoManager.cacheDek(dek)

        suspend fun onboardingCompleted(): Boolean =
            settingsRepository
                .settingsFlow
                .first()
                .onboardingCompleted

        val onboardingCompletedFlow: Flow<Boolean>
            get() =
                settingsRepository.settingsFlow
                    .map { it.onboardingCompleted }
                    .distinctUntilChanged()

        val syncProgress: Flow<SyncProgress?>
            get() = syncOrchestrator.syncProgress

        suspend fun startInitialSync(initialUpload: Boolean): Result<Unit> = syncOrchestrator.startInitialSync(initialUpload)
    }
