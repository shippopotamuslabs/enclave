@file:Suppress(
    "MaxLineLength",
    "MagicNumber",
    "UnusedPrivateProperty",
    "UnusedParameter",
    "TooManyFunctions",
    "ComplexCondition",
    "LargeClass",
    "CyclomaticComplexMethod",
    "SwallowedException",
    "InstanceOfCheckForException",
    "ThrowsCount",
    "NestedBlockDepth",
    "ReturnCount",
    "LoopWithTooManyJumpStatements",
    "FunctionNaming",
    "LongMethod",
    "MatchingDeclarationName",
    "UnusedPrivateMember",
    "LongParameterList",
)

package com.browntowndev.enclave.application.usecase.auth

import com.browntowndev.enclave.application.usecase.settings.AutoAssignLocalModelsUseCase
import com.browntowndev.enclave.application.port.auth.AuthManager
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.repository.CleanupRepository
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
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
        private val authManager: AuthManager,
    ) {
        companion object {
            const val VAULT_VERIFICATION_MAGIC_STRING = "VERIFY_ZK_VAULT_v1"
        }

        open suspend operator fun invoke(): Result<UserProfile> {
            val authResult = authManager.signInWithGoogle()
            return authResult
        }
    }

open class LogoutUseCase
    @Inject
    constructor(
        private val authManager: AuthManager,
        private val cleanupRepository: CleanupRepository,
        private val cloudSyncPort: CloudSyncPort,
        private val autoAssignLocalModelsUseCase: AutoAssignLocalModelsUseCase,
        private val cryptoManager: CryptoManagerPort,
        private val biometricPort: BiometricPort,
        private val vaultMetadataPort: VaultMetadataPort,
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
                )
            }
            return result
        }
    }

open class GetAuthStateUseCase
    @Inject
    constructor(
        private val authManager: AuthManager,
    ) {
        open operator fun invoke(): StateFlow<AuthState> = authManager.authState
    }
