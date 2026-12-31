package com.browntowndev.enclave.application.usecase.auth

import com.browntowndev.enclave.application.usecase.byok.ByokEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.LocalEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.settings.AutoAssignLocalModelsUseCase
import com.browntowndev.enclave.application.port.auth.AuthManagerPort
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.repository.CleanupPort
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.repository.LiveProvidedCatalogPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.domain.model.auth.AccountPresenceChoice
import com.browntowndev.enclave.domain.util.suspendRunCatching
import com.browntowndev.enclave.application.port.security.BiometricPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/**
 * Performs Google sign-in only. Vault reconciliation, cloud sync, and Firestore listener
 * start-up are deliberately NOT triggered here — those side effects must be deferred to the
 * caller (`MainViewModel` or `SettingsViewModel`) which can first prompt the user to confirm
 * a destructive clobber when local and cloud DEKs differ. Auto-syncing here would race the
 * user-facing reconciliation prompt and risk uploading data encrypted with the wrong DEK.
 */
open class LoginWithGoogleUseCase
    @Inject
    constructor(
        private val authManager: AuthManagerPort,
        private val recordAccountPresenceChoiceUseCase: RecordAccountPresenceChoiceUseCase,
    ) {
        companion object {
            const val VAULT_VERIFICATION_MAGIC_STRING = "VERIFY_ZK_VAULT_v1"
        }

        open suspend operator fun invoke(): Result<UserProfile> {
            val authResult = authManager.signInWithGoogle()
            if (authResult.isSuccess) {
                // Best-effort: settled authenticated auth derives SignedIn without the choice.
                suspendRunCatching { recordAccountPresenceChoiceUseCase(AccountPresenceChoice.SignedIn) }
            }
            return authResult
        }
    }

open class LogoutUseCase
    // ENC-943 (LongParameterList, 11 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val authManager: AuthManagerPort,
        private val cleanupRepository: CleanupPort,
        private val cloudSyncPort: CloudSyncPort,
        private val autoAssignLocalModelsUseCase: AutoAssignLocalModelsUseCase,
        private val cryptoManager: CryptoManagerPort,
        private val biometricPort: BiometricPort,
        private val vaultMetadataPort: VaultMetadataPort,
        private val enabledModelsGuard: EnabledModelsGuard,
        private val liveCatalogPort: LiveProvidedCatalogPort,
        private val byokEnabledModelsGuard: ByokEnabledModelsGuard,
        private val localEnabledModelsGuard: LocalEnabledModelsGuard,
        private val settingsPort: SettingsPort,
    ) {
        open suspend operator fun invoke(): Result<Unit> {
            val result = authManager.signOut()
            if (result.isSuccess) {
                clearLocalAccountState(
                    cleanupRepository = cleanupRepository,
                    cloudSyncPort = cloudSyncPort,
                    autoAssignLocalModelsUseCase = autoAssignLocalModelsUseCase,
                    cryptoManager = cryptoManager,
                    biometricPort = biometricPort,
                    vaultMetadataPort = vaultMetadataPort,
                    enabledModelsGuard = enabledModelsGuard,
                    liveCatalogPort = liveCatalogPort,
                    byokEnabledModelsGuard = byokEnabledModelsGuard,
                    localEnabledModelsGuard = localEnabledModelsGuard,
                )
                // Best-effort after teardown: settled unauthenticated auth derives NoAccount without the choice.
                suspendRunCatching { settingsPort.updateAccountPresenceChoice(AccountPresenceChoice.NoAccount) }
            }
            return result
        }
    }

/**
 * Signs out without local teardown (ENC-1372). Local data stays on this device.
 * Unlike [LogoutUseCase], this never clears Room, the device key, or vault metadata.
 * The account-switch cancel path uses this so the previous account keeps its data.
 */
open class SignOutWithoutLocalTeardownUseCase
    @Inject
    constructor(
        private val authManager: AuthManagerPort,
    ) {
        open suspend operator fun invoke(): Result<Unit> = authManager.signOut()
    }

open class GetAuthStateUseCase
    @Inject
    constructor(
        private val authManager: AuthManagerPort,
    ) {
        open operator fun invoke(): StateFlow<AuthState> = authManager.authState
    }
