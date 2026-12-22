package com.browntowndev.enclave.feature.settings

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single source of truth for the BYOK/search transient form state (ENC-521).
 *
 * The settings main sheet selects an asset or preset on [SettingsViewModel]
 * and then navigates to the BYOK configure destination, which reads the same
 * draft. Holding the flows here (instead of per-ViewModel instances) keeps
 * that handoff and the configure ↔ custom-headers draft sharing identical
 * to the pre-split graph-scoped ViewModel, while [ByokConfigureViewModel]
 * stays destination-scoped. [SettingsViewModel.onCleared] resets the holder
 * when the settings graph is popped, matching the old graph-scoped lifetime.
 *
 * Lifetime precondition: the MAIN destination composes the graph-scoped
 * [SettingsViewModel] before any configure destination reads this holder,
 * and [SettingsViewModel.onCleared] owns [reset]. The holder outlives a
 * destination-scoped configure ViewModel, so a graph pop with in-flight
 * configure delegate work can leave stale transient state for the next
 * settings entry. The main sheet overwrites the selection draft before
 * configure opens again, so the residual exposure is stale discovery state.
 * [reset] drains the queued snackbar messages and clears every key flow,
 * including the Tavily key flow, so a later settings session never shows a
 * stale message from a previous session. [reset] never closes the snackbar
 * channel, so messages sent after a reset still deliver normally.
 */
@Singleton
internal class ByokConfigureStateHolder
    @Inject
    constructor() {
        val apiState = MutableStateFlow(ApiProvidersTransientState())
        val searchSkillState = MutableStateFlow(SearchSkillTransientState())
        val deletionState = MutableStateFlow(DeletionTransientState())
        val currentApiKey = MutableStateFlow("")
        val currentTavilyApiKey = MutableStateFlow("")
        val currentExaApiKey = MutableStateFlow("")
        val snackbarChannel = Channel<String>(Channel.BUFFERED)
        val snackbarMessages: Flow<String> = snackbarChannel.receiveAsFlow()

        fun reset() {
            // Drain queued snackbar messages so a message buffered in this
            // session never surfaces in a later settings session.
            var drained = snackbarChannel.tryReceive()
            while (drained.isSuccess) {
                drained = snackbarChannel.tryReceive()
            }
            apiState.value = ApiProvidersTransientState()
            searchSkillState.value = SearchSkillTransientState()
            deletionState.value = DeletionTransientState()
            currentApiKey.value = ""
            currentTavilyApiKey.value = ""
            currentExaApiKey.value = ""
        }
    }
