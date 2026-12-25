package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsage
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import com.browntowndev.enclave.feature.settings.usage.UsageSpendUiMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class SettingsUsageSpendUiStateFactoryTest {
    private val factory =
        buildSettingsUiStateFactory(
            localModelAssetUiMapper = LocalModelAssetUiMapper(),
            apiModelAssetUiMapper = ApiModelAssetUiMapper(),
            ttsProviderAssetUiMapper = TtsProviderAssetUiMapper(),
            mediaProviderAssetUiMapper = MediaProviderAssetUiMapper(),
            apiDiscoveryUiFilter = ApiDiscoveryUiFilter(),
            applyApiModelMetadataDefaultsUseCase = ApplyApiModelMetadataDefaultsUseCase(),
            usageSpendUiMapper = UsageSpendUiMapper(),
        )

    @Test
    fun `TEL_011 zero data settings view renders deterministic empty state`() {
        val state =
            factory.create(
                SettingsUiStateCreateArgs(
                    persistedSettings = SettingsData(),
                    localAssets = emptyList(),
                    apiAssets = emptyList(),
                    ttsAssets = emptyList(),
                    mediaAssets = emptyList(),
                    defaultModels = emptyList(),
                    authState = AuthState.Loading,
                    sheetVisibility = SheetVisibilityState(usageSpend = true),
                    memories = emptyList(),
                    feedbackText = "",
                    localModelsState = LocalModelsTransientState(),
                    apiState = ApiProvidersTransientState(),
                    ttsState = TtsProvidersTransientState(),
                    mediaState = MediaProvidersTransientState(),
                    searchSkillState = SearchSkillTransientState(),
                    assignmentsState = AssignmentDialogTransientState(),
                    deletionState = DeletionTransientState(),
                    memoriesState = MemoriesTransientState(),
                    dataControlsState = DataControlsTransientState(),
                    currentTavilyApiKey = "",
                    currentExaApiKey = "",
                    currentXApiKey = "",
                    xSearchState = XSearchTransientState(),
                    vaultReauthSheet = VaultReauthSheetState.Hidden,
                    usageSpendSummary =
                        UsageSpendSummary(
                            period = UsagePeriod.LIFETIME,
                            periodStartUtcMs = null,
                            periodEndUtcMs = null,
                            totalCostUsd = BigDecimal.ZERO,
                            telemetryBackedTurnCount = 0,
                            missingCostTurnCount = 0,
                            providerBreakdown = emptyList(),
                        ),
                ),
            )

        assertEquals("$0.000000", state.usageSpend.totalCostLabel)
        assertEquals("No usage recorded", state.usageSpend.emptyMessage)
        assertEquals(0, state.usageSpend.providerRows.size)
        assertNull(state.usageSpend.missingCostTurnsLabel)
    }

    private val mapper = UsageSpendUiMapper()

    // 2027-01-01T00:00:00Z: the freeAccess calendar-month period end.
    private val freeAccessPeriodEndMillis = 1_798_761_600_000L

    // 2027-01-15T00:00:00Z: a Stripe billing period end.
    private val stripePeriodEndMillis = 1_799_971_200_000L

    private fun providedSuccess(
        planKey: String = "freeAccess",
        allowanceMicroUsd: Long = 50_000_000,
        settledTokensMicroUsd: Long = 12_500_000,
        settledComputeMicroUsd: Long = 3_250_000,
        reservedTokensMicroUsd: Long = 0,
        reservedComputeMicroUsd: Long = 750_000,
        periodEndMillis: Long = freeAccessPeriodEndMillis,
    ): ProvidedUsageSectionUi.Success {
        val section =
            mapper.mapProvidedUsage(
                ProvidedMonthlyUsageResult.Success(
                    ProvidedMonthlyUsage(
                        periodKey = "m_2026-12",
                        planKey = planKey,
                        allowanceMicroUsd = allowanceMicroUsd,
                        settledTokensMicroUsd = settledTokensMicroUsd,
                        settledComputeMicroUsd = settledComputeMicroUsd,
                        reservedTokensMicroUsd = reservedTokensMicroUsd,
                        reservedComputeMicroUsd = reservedComputeMicroUsd,
                        periodEndMillis = periodEndMillis,
                    ),
                ),
                isVisible = true,
            )
        assertTrue(section is ProvidedUsageSectionUi.Success, "was $section")
        return section as ProvidedUsageSectionUi.Success
    }

    @Test
    fun `ENC-578 meter fill counts settled plus reserved and clamps`() {
        val section = providedSuccess()

        // ($12.5 + $3.25 settled + $0.75 reserved) / $50 = 0.33. The
        // settled-only rows stay unchanged.
        assertEquals(0.33f, section.meterFillFraction, 0.0001f)
        assertEquals("$16.5 of $50 this period", section.meterHeadlineLabel)
        assertEquals("$15.75", section.usedLabel)
        assertEquals("$0.75", section.reservedLabel)
        assertEquals(ProvidedUsageMeterStateUi.NORMAL, section.meterState)
        assertNull(section.meterStatusLabel)

        val overAllowance =
            providedSuccess(
                settledTokensMicroUsd = 55_000_000,
                settledComputeMicroUsd = 0,
                reservedComputeMicroUsd = 0,
            )
        assertEquals(1f, overAllowance.meterFillFraction, 0.0001f)
        assertEquals("$55 of $50 this period", overAllowance.meterHeadlineLabel)
    }

    @Test
    fun `ENC-578 freeAccess labels calendar reset and Stripe labels renewal`() {
        assertEquals("Resets Jan 1, 2027", providedSuccess().periodLabel)
        assertEquals(
            "Renews Jan 15, 2027",
            providedSuccess(planKey = "standard", periodEndMillis = stripePeriodEndMillis).periodLabel,
        )
    }

    @Test
    fun `ENC-578 near-cap state starts at eighty percent of allowance`() {
        val section =
            providedSuccess(
                allowanceMicroUsd = 20_000_000,
                settledTokensMicroUsd = 14_000_000,
                settledComputeMicroUsd = 2_500_000,
                reservedComputeMicroUsd = 500_000,
            )

        assertEquals(0.85f, section.meterFillFraction, 0.0001f)
        assertEquals(ProvidedUsageMeterStateUi.NEAR_CAP, section.meterState)
        assertEquals("You're near this period's limit.", section.meterStatusLabel)
    }

    @Test
    fun `ENC-578 exhausted state names what pauses until the period resets`() {
        val section =
            providedSuccess(
                settledTokensMicroUsd = 40_000_000,
                settledComputeMicroUsd = 9_250_000,
                reservedComputeMicroUsd = 750_000,
            )

        assertEquals(1f, section.meterFillFraction, 0.0001f)
        assertEquals(ProvidedUsageMeterStateUi.EXHAUSTED, section.meterState)
        assertEquals(
            "Monthly inference allowance exhausted. " +
                "Provided models and new cloud sessions pause until Jan 1, 2027.",
            section.meterStatusLabel,
        )
    }

    @Test
    fun `ENC-578 zero allowance renders an empty normal meter`() {
        val section =
            providedSuccess(
                allowanceMicroUsd = 0,
                settledTokensMicroUsd = 0,
                settledComputeMicroUsd = 0,
                reservedComputeMicroUsd = 0,
            )

        assertEquals(0f, section.meterFillFraction, 0.0001f)
        assertEquals(ProvidedUsageMeterStateUi.NORMAL, section.meterState)
        assertEquals("$0 of $0 this period", section.meterHeadlineLabel)
    }
}
