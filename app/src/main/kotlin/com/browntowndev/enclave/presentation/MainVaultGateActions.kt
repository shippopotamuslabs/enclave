package com.browntowndev.enclave.presentation

/**
 * The vault-gate actions in `MainViewModelVaultGate.kt` that the startup
 * and auth coordinators call. [MainViewModel] binds each action to its
 * extension function so the coordinators stay decoupled from the
 * ViewModel receiver (ENC-1377).
 */
internal class MainVaultGateActions(
    val resolveColdStartOwnerGate: suspend () -> ColdStartOwnerGate,
    val ownerGateFor: suspend (authenticatedUid: String?) -> OwnerGateSnapshot,
    val startCloudListenerIfEligible: suspend () -> Unit,
    val commitVaultUnlocked: ((AppStartupState.Ready) -> AppStartupState.Ready) -> Unit,
)
