package com.browntowndev.enclave.feature.settings

import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth for the Local Models transient form state
 * (ENC-525).
 *
 * The settings main sheet selects an asset or config on
 * [SettingsViewModel] and then navigates to the Local Model configure
 * destination, which reads the same draft. Holding the flow here
 * (instead of per-ViewModel instances) keeps that handoff identical
 * to the pre-split graph-scoped ViewModel, while
 * [LocalModelConfigureViewModel] stays destination-scoped.
 * [SettingsViewModel.onCleared] resets the holder when the settings
 * graph is popped, matching the old graph-scoped lifetime. The
 * settings-wide snackbar channel stays in [ByokConfigureStateHolder]
 * (slice-1 design) and is not duplicated here.
 *
 * Lifetime precondition: the MAIN destination composes the
 * graph-scoped [SettingsViewModel] before any configure destination
 * reads this holder, and [SettingsViewModel.onCleared] owns [reset].
 * The holder outlives a destination-scoped configure ViewModel, so a
 * graph pop with in-flight configure delegate work can leave stale
 * transient state for the next settings entry. The main sheet
 * overwrites the selection draft before configure opens again, so
 * the residual exposure is stale discovery state.
 */
@Singleton
internal class LocalModelConfigureStateHolder
    @Inject
    constructor() {
        val localModelsState = MutableStateFlow(LocalModelsTransientState())

        fun reset() {
            localModelsState.value = LocalModelsTransientState()
        }
    }
