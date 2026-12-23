package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import java.math.BigDecimal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Characterization (ENC-942): [SettingsUiStateCreateArgs] carries the
 * former 32 `create()` parameters with the same names, defaults, and
 * binding semantics, so holder-built state matches pre-refactor
 * `SettingsUiStateAssembler.create` / `SettingsUiStateFactory.create`
 * output regardless of named-argument listing order.
 */
class SettingsUiStateFactoryArgOrderCharacterizationTest {
    private lateinit var factory: SettingsUiStateFactory

    @BeforeEach
    fun setup() {
        factory = buildSettingsUiStateFactory()
    }

    private fun usageSpendSummary() =
        UsageSpendSummary(
            period = UsagePeriod.LIFETIME,
            periodStartUtcMs = null,
            periodEndUtcMs = null,
            totalCostUsd = BigDecimal.ZERO,
            telemetryBackedTurnCount = 0,
            missingCostTurnCount = 0,
            providerBreakdown = emptyList(),
        )

    private fun minimalArgs() =
        SettingsUiStateCreateArgs(
            persistedSettings = SettingsData(),
            localAssets = emptyList(),
            apiAssets = emptyList(),
            ttsAssets = emptyList(),
            mediaAssets = emptyList(),
            defaultModels = emptyList(),
            authState = AuthState.Loading,
            sheetVisibility = SheetVisibilityState(),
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
            usageSpendSummary = usageSpendSummary(),
        )

    @Test
    fun `holder defaults match pre-refactor create defaults`() {
        val args = minimalArgs()

        assertTrue(args.liveVoiceAssets.isEmpty())
        assertEquals(EntitlementState.SignedOut, args.entitlementState)
        assertEquals(LiveVoiceProvidersTransientState(), args.liveVoiceState)
        assertTrue(args.modelPackRows.isEmpty())
        assertEquals(SyncIndexingStatus.Idle, args.syncIndexingStatus)
        assertTrue(args.localModelPresence.isEmpty())
        assertNull(args.providedMonthlyUsageResult)
    }

    @Test
    fun `holder-built state is identical regardless of named argument order`() {
        val canonical = factory.create(minimalArgs())
        val reordered =
            factory.create(
                SettingsUiStateCreateArgs(
                    usageSpendSummary = usageSpendSummary(),
                    vaultReauthSheet = VaultReauthSheetState.Hidden,
                    xSearchState = XSearchTransientState(),
                    currentXApiKey = "",
                    currentExaApiKey = "",
                    currentTavilyApiKey = "",
                    dataControlsState = DataControlsTransientState(),
                    memoriesState = MemoriesTransientState(),
                    deletionState = DeletionTransientState(),
                    assignmentsState = AssignmentDialogTransientState(),
                    searchSkillState = SearchSkillTransientState(),
                    mediaState = MediaProvidersTransientState(),
                    ttsState = TtsProvidersTransientState(),
                    apiState = ApiProvidersTransientState(),
                    localModelsState = LocalModelsTransientState(),
                    feedbackText = "",
                    memories = emptyList(),
                    sheetVisibility = SheetVisibilityState(),
                    authState = AuthState.Loading,
                    defaultModels = emptyList(),
                    mediaAssets = emptyList(),
                    ttsAssets = emptyList(),
                    apiAssets = emptyList(),
                    localAssets = emptyList(),
                    persistedSettings = SettingsData(),
                ),
            )

        assertEquals(canonical, reordered)
    }
}
