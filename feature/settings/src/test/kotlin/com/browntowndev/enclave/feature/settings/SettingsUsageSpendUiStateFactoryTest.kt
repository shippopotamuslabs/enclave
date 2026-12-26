package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.settings.ApplyApiModelMetadataDefaultsUseCase
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUiMapper
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUiMapper
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsage
import com.browntowndev.enclave.domain.model.inference.ProvidedMonthlyUsageResult
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySourceKind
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
        period: UsagePeriod = UsagePeriod.CURRENT_MONTH,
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
                period = period,
            )
        assertTrue(section is ProvidedUsageSectionUi.Success, "was $section")
        return section as ProvidedUsageSectionUi.Success
    }

    @Test
    fun `ENC-578 meter fill counts settled plus reserved and clamps`() {
        val section = providedSuccess()

        val meter = requireNotNull(section.meter)
        assertEquals(0.33f, meter.totalFraction, 0.0001f)
        assertEquals(0.315f, meter.settledFraction, 0.0001f)
        assertEquals("$15.75 used of $50", meter.headlineLabel)
        assertEquals("32%", meter.percentLabel)
        assertEquals("Includes $0.75 held by a running session", meter.legendLabel)
        assertEquals("FreeAccess · $50", meter.chipLabel)
        assertEquals("$12.50", meter.tokensLabel)
        assertEquals("$3.25", meter.computeLabel)
        assertEquals("$15.75", section.usedLabel)
        assertEquals("$0.75", section.reservedLabel)
        assertEquals(ProvidedUsageMeterStateUi.NORMAL, meter.state)
        assertNull(meter.statusLabel)

        val overAllowance =
            providedSuccess(
                settledTokensMicroUsd = 55_000_000,
                settledComputeMicroUsd = 0,
                reservedComputeMicroUsd = 0,
            )
        val overMeter = requireNotNull(overAllowance.meter)
        assertEquals(1f, overMeter.totalFraction, 0.0001f)
        assertEquals(1f, overMeter.settledFraction, 0.0001f)
        assertEquals("$55.00 used of $50", overMeter.headlineLabel)
        assertEquals("100%", overMeter.percentLabel)
        assertNull(overMeter.legendLabel)
    }

    @Test
    fun `ENC-578 freeAccess and standard plans label the short reset date`() {
        assertEquals("Resets Jan 1", requireNotNull(providedSuccess().meter).resetLabel)
        assertEquals(
            "Resets Jan 15",
            requireNotNull(
                providedSuccess(
                    planKey = "standard",
                    periodEndMillis = stripePeriodEndMillis,
                ).meter,
            ).resetLabel,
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

        val meter = requireNotNull(section.meter)
        assertEquals(0.85f, meter.totalFraction, 0.0001f)
        assertEquals(0.825f, meter.settledFraction, 0.0001f)
        assertEquals("82%", meter.percentLabel)
        assertEquals(ProvidedUsageMeterStateUi.NEAR_CAP, meter.state)
        assertEquals("Near your limit for this period.", meter.statusLabel)
    }

    @Test
    fun `ENC-578 exhausted state names what pauses until the period resets`() {
        val section =
            providedSuccess(
                settledTokensMicroUsd = 40_000_000,
                settledComputeMicroUsd = 9_250_000,
                reservedComputeMicroUsd = 750_000,
            )

        val meter = requireNotNull(section.meter)
        assertEquals(1f, meter.totalFraction, 0.0001f)
        assertEquals("98%", meter.percentLabel)
        assertEquals(ProvidedUsageMeterStateUi.EXHAUSTED, meter.state)
        assertEquals(
            "Included usage is used up. New cloud chats and coding sessions " +
                "pause until Jan 1. Your own keys still work.",
            meter.statusLabel,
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

        val meter = requireNotNull(section.meter)
        assertEquals(0f, meter.totalFraction, 0.0001f)
        assertEquals(0f, meter.settledFraction, 0.0001f)
        assertEquals("0%", meter.percentLabel)
        assertEquals(ProvidedUsageMeterStateUi.NORMAL, meter.state)
        assertEquals("$0.00 used of $0", meter.headlineLabel)
    }

    @Test
    fun `ENC-578 non-positive allowance with spend is exhausted with a full meter`() {
        val withSpend =
            requireNotNull(
                providedSuccess(
                    allowanceMicroUsd = 0,
                    settledTokensMicroUsd = 1_000_000,
                    settledComputeMicroUsd = 0,
                    reservedComputeMicroUsd = 0,
                ).meter,
            )
        assertEquals(1f, withSpend.totalFraction, 0.0001f)
        assertEquals("100%", withSpend.percentLabel)
        assertEquals(ProvidedUsageMeterStateUi.EXHAUSTED, withSpend.state)
        assertEquals("$1.00 used of $0", withSpend.headlineLabel)

        val negativeAllowance =
            requireNotNull(
                providedSuccess(
                    allowanceMicroUsd = -50_000_000,
                    settledTokensMicroUsd = 1_000_000,
                    settledComputeMicroUsd = 0,
                    reservedComputeMicroUsd = 0,
                ).meter,
            )
        assertEquals(1f, negativeAllowance.totalFraction, 0.0001f)
        assertEquals(ProvidedUsageMeterStateUi.EXHAUSTED, negativeAllowance.state)

        // The zero-spend sub-case stays empty and normal.
        val zeroSpend =
            requireNotNull(
                providedSuccess(
                    allowanceMicroUsd = 0,
                    settledTokensMicroUsd = 0,
                    settledComputeMicroUsd = 0,
                    reservedComputeMicroUsd = 0,
                ).meter,
            )
        assertEquals(0f, zeroSpend.totalFraction, 0.0001f)
        assertEquals(ProvidedUsageMeterStateUi.NORMAL, zeroSpend.state)
        assertNull(zeroSpend.statusLabel)
    }

    @Test
    fun `ENC-512 percent fixtures and activity label format`() {
        fun pct(tokens: Long, compute: Long) =
            requireNotNull(providedSuccess(settledTokensMicroUsd = tokens, settledComputeMicroUsd = compute, reservedComputeMicroUsd = 0).meter).percentLabel
        assertEquals("25%", pct(9_100_000, 3_300_000))
        assertEquals("82%", pct(33_900_000, 7_300_000))
        assertEquals("100%", pct(41_600_000, 8_400_000))
        val normal = requireNotNull(providedSuccess(settledTokensMicroUsd = 9_100_000, settledComputeMicroUsd = 3_300_000, reservedComputeMicroUsd = 3_000_000).meter)
        assertEquals("$12.40 used of $50", normal.headlineLabel)
        assertEquals("Includes $3.00 held by a running session", normal.legendLabel)
        assertEquals("$9.10", normal.tokensLabel)
        assertEquals("$3.30", normal.computeLabel)
        val row = com.browntowndev.enclave.domain.model.telemetry.ProviderUsageSpendRow("OpenAI", BigDecimal("0.01"), 1, 1284, 2_100_000, TelemetrySourceKind.REMOTE)
        val state = mapper.mapUsageSpend(UsageSpendSummary(UsagePeriod.CURRENT_MONTH, null, null, BigDecimal.ZERO, 1, 0, listOf(row)), isVisible = true)
        assertEquals("1,284 req · 2.1M tok", state.providerRows.single().activityLabel)
    }

    @Test
    fun `ENC-578 lifetime mapping carries no meter`() {
        assertNull(providedSuccess(period = UsagePeriod.LIFETIME).meter)
        assertTrue(providedSuccess(period = UsagePeriod.CURRENT_MONTH).meter != null)
    }

    @Test
    fun `ENC-512 activity label promotes rounded K values and falls back at zero tokens`() {
        fun activityLabel(totalTokens: Int, requestCount: Int = 1284, turnCount: Int = 3) =
            mapper
                .mapUsageSpend(
                    UsageSpendSummary(
                        UsagePeriod.CURRENT_MONTH,
                        null,
                        null,
                        BigDecimal.ZERO,
                        turnCount,
                        0,
                        listOf(
                            com.browntowndev.enclave.domain.model.telemetry.ProviderUsageSpendRow(
                                "OpenAI",
                                BigDecimal("0.01"),
                                turnCount,
                                requestCount,
                                totalTokens,
                                TelemetrySourceKind.REMOTE,
                            ),
                        ),
                    ),
                    isVisible = true,
                ).providerRows
                .single()
                .activityLabel

        assertEquals("1,284 req · 1M tok", activityLabel(999_950))
        assertEquals("1,284 req · 1M tok", activityLabel(999_999))
        assertEquals("1,284 req · 2.2M tok", activityLabel(2_150_000))
        assertEquals("1,284 req · 2.1M tok", activityLabel(2_100_000))
        assertEquals("$0.010000 · 3 turns", activityLabel(0))
    }

    @Test
    fun `ENC-512 local rows stay out of your keys`() {
        val local =
            com.browntowndev.enclave.domain.model.telemetry.ProviderUsageSpendRow(
                "LiteRT",
                null,
                2,
                2,
                60,
                TelemetrySourceKind.LOCAL,
            )
        val remote =
            com.browntowndev.enclave.domain.model.telemetry.ProviderUsageSpendRow(
                "OpenAI",
                BigDecimal("0.01"),
                1,
                1,
                1200,
                TelemetrySourceKind.REMOTE,
            )
        val state =
            mapper.mapUsageSpend(
                UsageSpendSummary(UsagePeriod.CURRENT_MONTH, null, null, BigDecimal("0.01"), 3, 0, listOf(local, remote)),
                isVisible = true,
            )
        assertEquals(listOf("LiteRT", "OpenAI"), state.providerRows.map { it.providerLabel })
        assertEquals(listOf("OpenAI"), state.yourKeysRows.map { it.providerLabel })

        val onlyLocal =
            mapper.mapUsageSpend(
                UsageSpendSummary(UsagePeriod.CURRENT_MONTH, null, null, BigDecimal.ZERO, 2, 0, listOf(local)),
                isVisible = true,
            )
        assertTrue(onlyLocal.yourKeysRows.isEmpty())
        assertEquals(listOf("LiteRT"), onlyLocal.providerRows.map { it.providerLabel })
    }
}
