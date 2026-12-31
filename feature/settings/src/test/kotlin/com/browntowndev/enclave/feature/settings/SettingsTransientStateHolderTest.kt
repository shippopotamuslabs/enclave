package com.browntowndev.enclave.feature.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SettingsTransientStateHolderTest {
    @Test
    fun `reset restores every transient flow to its initial value`() {
        val holder = SettingsTransientStateHolder()
        holder.sheetVisibility.value = SheetVisibilityState(customization = true)
        holder.memoriesState.value = MemoriesTransientState(isEditing = true)
        holder.feedbackText.value = "draft"
        holder.dataControlsState.value = DataControlsTransientState(isDeleting = true)
        holder.xSearchState.value = XSearchTransientState(enabled = true)
        holder.vaultReauthSheet.value = VaultReauthSheetState.EnterPassword(errorMessage = "no")
        holder.usageSpendPeriod.value = UsagePeriodUi.CURRENT_MONTH
        holder.providedUsageOpenRequests.value = 3
        holder.currentXApiKey.value = "key"

        holder.reset()

        assertEquals(SheetVisibilityState(), holder.sheetVisibility.value)
        assertEquals(MemoriesTransientState(), holder.memoriesState.value)
        assertEquals("", holder.feedbackText.value)
        assertEquals(DataControlsTransientState(), holder.dataControlsState.value)
        assertEquals(XSearchTransientState(), holder.xSearchState.value)
        assertEquals(VaultReauthSheetState.Hidden, holder.vaultReauthSheet.value)
        assertEquals(UsagePeriodUi.LIFETIME, holder.usageSpendPeriod.value)
        assertEquals(0, holder.providedUsageOpenRequests.value)
        assertEquals("", holder.currentXApiKey.value)
    }
}
