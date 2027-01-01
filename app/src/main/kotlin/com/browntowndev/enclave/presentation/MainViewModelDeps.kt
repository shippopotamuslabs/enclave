package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.application.usecase.auth.GetAuthStateUseCase
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase
import com.browntowndev.enclave.application.usecase.download.InitializeModelsUseCase
import com.browntowndev.enclave.application.usecase.inference.ResumePendingIndexingUseCase
import com.browntowndev.enclave.application.usecase.auth.SignOutWithoutLocalTeardownUseCase
import com.browntowndev.enclave.application.usecase.security.LocalDataOwner
import com.browntowndev.enclave.application.usecase.security.VaultReconciler
import com.browntowndev.enclave.application.usecase.security.VaultSessionInteractor
import com.browntowndev.enclave.application.usecase.update.CheckForAppUpdateUseCase
import com.browntowndev.enclave.application.usecase.update.DismissAppUpdateUseCase
import javax.inject.Inject

/**
 * Startup, auth, and update dependencies for [MainViewModel]. Grouped so
 * the ViewModel stays under the constructor-parameter threshold (ENC-1031).
 */
// ENC-1436 (LongParameterList): Hilt @Inject holder already groups these use cases for MainViewModel; each param is a distinct injected use case.
@Suppress("LongParameterList")
class MainStartupDeps
    @Inject
    constructor(
        val getAuthStateUseCase: GetAuthStateUseCase,
        val loginWithGoogleUseCase: LoginWithGoogleUseCase,
        val initializeModelsUseCase: InitializeModelsUseCase,
        val resumePendingIndexingUseCase: ResumePendingIndexingUseCase,
        val checkForAppUpdateUseCase: CheckForAppUpdateUseCase,
        val dismissAppUpdateUseCase: DismissAppUpdateUseCase,
        val getDefaultModelsUseCase: GetDefaultModelsUseCase,
    )

/** Vault-session dependencies for [MainViewModel] (ENC-1031 grouping). */
class MainVaultDeps
    @Inject
    constructor(
        val vaultSession: VaultSessionInteractor,
        val vaultReconciler: VaultReconciler,
        val signOutWithoutLocalTeardownUseCase: SignOutWithoutLocalTeardownUseCase,
        val localDataOwner: LocalDataOwner,
    )
