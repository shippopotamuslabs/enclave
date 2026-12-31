package com.browntowndev.enclave.feature.settings

import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Settings-screen transient flows that used to live on [SettingsViewModel]
 * (ENC-1060). Graph-scoped like [TtsConfigureStateHolder]: this holder
 * outlives the ViewModel, and [SettingsViewModel.onCleared] calls [reset]
 * when the settings graph is popped (ENC-521).
 */
@Singleton
internal class SettingsTransientStateHolder
    @Inject
    constructor() {
        val sheetVisibility = MutableStateFlow(SheetVisibilityState())
        val memoriesState = MutableStateFlow(MemoriesTransientState())
        val feedbackText = MutableStateFlow("")
        val dataControlsState = MutableStateFlow(DataControlsTransientState())
        val xSearchState = MutableStateFlow(XSearchTransientState())
        val usageSpendPeriod = MutableStateFlow(UsagePeriodUi.LIFETIME)
        val providedUsageOpenRequests = MutableStateFlow(0)
        val currentXApiKey = MutableStateFlow("")

        // ENC-1371: retained when sheetless sign-in's sync start stops at the
        // entitlement gate (SyncSubscriptionRequired enqueues no work, so the
        // indexing status stays Idle); drives the account retry action.
        val syncRetryRequired = MutableStateFlow(false)

        // ENC-1371: true while a Google sign-in sequence is in flight;
        // disables the sign-in buttons (single-flight guard lives in the delegate).
        val isGoogleSignInInFlight = MutableStateFlow(false)

        // ENC-1372: true while an account-switch wipe confirmation is pending
        // after a settings sign-in changed the authenticated uid.
        val pendingAccountSwitchWipe = MutableStateFlow(false)

        // ENC-1372: true while the confirmed account-switch wipe runs.
        val isAccountSwitchWipeRunning = MutableStateFlow(false)

        // ENC-1372: a wipe attempt already started deleting local data, so the
        // confirmation must not promise that cancelling keeps the data.
        val accountSwitchWipeLocalDataMayBeDeleted = MutableStateFlow(false)

        fun onUsageSpendPeriodChange(period: UsagePeriodUi) {
            usageSpendPeriod.value = period
        }

        fun reset() {
            sheetVisibility.value = SheetVisibilityState()
            memoriesState.value = MemoriesTransientState()
            feedbackText.value = ""
            dataControlsState.value = DataControlsTransientState()
            xSearchState.value = XSearchTransientState()
            usageSpendPeriod.value = UsagePeriodUi.LIFETIME
            providedUsageOpenRequests.value = 0
            currentXApiKey.value = ""
            syncRetryRequired.value = false
            isGoogleSignInInFlight.value = false
            pendingAccountSwitchWipe.value = false
            isAccountSwitchWipeRunning.value = false
            accountSwitchWipeLocalDataMayBeDeleted.value = false
        }
    }
