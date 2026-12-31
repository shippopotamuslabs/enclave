package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.domain.model.update.LatestRelease
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Mutable startup state owned by [MainViewModel] and shared with its
 * coordinators. Holds the [AppStartupState] flow plus the pending values
 * that cross the startup, auth, vault-gate, and cloud-sync flows
 * (ENC-1377: extracted from MainViewModel so collaborators own the state
 * their functions use).
 */
internal class MainStartupStateHolder {
    val startupState = MutableStateFlow<AppStartupState>(AppStartupState.Loading)

    var pendingWipePreviousUid: String? = null
    var pendingUpdateRelease: LatestRelease? = null
    var pendingHasProvidedDefault: Boolean? = null
    var pendingOnboardingCompleted: Boolean? = null
    var lastAuthenticatedUid: String? = null
    var ownerClaimAttemptedUid: String? = null
}
