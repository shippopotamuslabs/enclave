package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.application.usecase.auth.GetAuthStateUseCase
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
import com.browntowndev.enclave.application.usecase.download.InitializeModelsUseCase
import com.browntowndev.enclave.application.usecase.inference.ResumePendingIndexingUseCase
import com.browntowndev.enclave.application.usecase.security.CreateVaultUseCase
import com.browntowndev.enclave.application.usecase.security.DecryptBiometricDekUseCase
import com.browntowndev.enclave.application.usecase.security.GetBiometricDecryptCipherUseCase
import com.browntowndev.enclave.application.usecase.security.GetBiometricEncryptCipherUseCase
import com.browntowndev.enclave.application.usecase.security.StoreBiometricDekUseCase
import com.browntowndev.enclave.application.usecase.security.UnlockVaultUseCase
import com.browntowndev.enclave.application.usecase.security.VaultReconciler
import com.browntowndev.enclave.application.usecase.security.VaultSessionInteractor
import com.browntowndev.enclave.application.usecase.update.CheckForAppUpdateUseCase
import com.browntowndev.enclave.application.usecase.update.DismissAppUpdateUseCase
import javax.inject.Inject

/**
 * Startup, auth, and update dependencies for [MainViewModel]. Grouped so
 * the ViewModel stays under the constructor-parameter threshold (ENC-1031).
 */
class MainStartupDeps
    @Inject
    constructor(
        val getAuthStateUseCase: GetAuthStateUseCase,
        val loginWithGoogleUseCase: LoginWithGoogleUseCase,
        val initializeModelsUseCase: InitializeModelsUseCase,
        val resumePendingIndexingUseCase: ResumePendingIndexingUseCase,
        val checkForAppUpdateUseCase: CheckForAppUpdateUseCase,
        val dismissAppUpdateUseCase: DismissAppUpdateUseCase,
    )

/** Vault-session dependencies for [MainViewModel] (ENC-1031 grouping). */
class MainVaultDeps
    @Inject
    constructor(
        val vaultSession: VaultSessionInteractor,
        val createVaultUseCase: CreateVaultUseCase,
        val unlockVaultUseCase: UnlockVaultUseCase,
        val vaultReconciler: VaultReconciler,
    )

/** Biometric dependencies for [MainViewModel] (ENC-1031 grouping). */
class MainBiometricDeps
    @Inject
    constructor(
        val getBiometricEncryptCipherUseCase: GetBiometricEncryptCipherUseCase,
        val getBiometricDecryptCipherUseCase: GetBiometricDecryptCipherUseCase,
        val storeBiometricDekUseCase: StoreBiometricDekUseCase,
        val decryptBiometricDekUseCase: DecryptBiometricDekUseCase,
    )
