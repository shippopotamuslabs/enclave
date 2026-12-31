package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.port.repository.SyncOrchestratorPort
import com.browntowndev.enclave.application.port.repository.SyncProgress
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Vault/session operations behind `MainViewModel` (ENC-24).
 *
 * Owns every repository/port dependency the app-startup ViewModel used to inject directly:
 * DEK cache state, onboarding flag reads, and initial cloud sync.
 * The ViewModel keeps only UI-state orchestration and depends on this interactor plus
 * single-purpose use cases.
 */
class VaultSessionInteractor
    @Inject
    constructor(
        private val cryptoManager: CryptoManagerPort,
        private val cloudSyncPort: CloudSyncPort,
        private val settingsRepository: SettingsPort,
        private val syncOrchestrator: SyncOrchestratorPort,
    ) {
        fun isVaultLocked(): Boolean = !cryptoManager.isDeviceKeyAvailable()

        fun stopCloudListening() = cloudSyncPort.stopListening()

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

        suspend fun startInitialSync(initialUpload: Boolean): Result<Unit> = syncOrchestrator.awaitInitialSync(initialUpload)
    }
