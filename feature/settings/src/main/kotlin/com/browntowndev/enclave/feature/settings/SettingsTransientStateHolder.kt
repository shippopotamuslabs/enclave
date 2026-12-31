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
        val vaultReauthSheet = MutableStateFlow<VaultReauthSheetState>(VaultReauthSheetState.Hidden)
        val usageSpendPeriod = MutableStateFlow(UsagePeriodUi.LIFETIME)
        val providedUsageOpenRequests = MutableStateFlow(0)
        val currentXApiKey = MutableStateFlow("")

        fun onUsageSpendPeriodChange(period: UsagePeriodUi) {
            usageSpendPeriod.value = period
        }

        fun reset() {
            sheetVisibility.value = SheetVisibilityState()
            memoriesState.value = MemoriesTransientState()
            feedbackText.value = ""
            dataControlsState.value = DataControlsTransientState()
            xSearchState.value = XSearchTransientState()
            vaultReauthSheet.value = VaultReauthSheetState.Hidden
            usageSpendPeriod.value = UsagePeriodUi.LIFETIME
            providedUsageOpenRequests.value = 0
            currentXApiKey.value = ""
        }
    }
