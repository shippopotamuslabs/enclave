package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus
import com.browntowndev.enclave.domain.model.telemetry.UsagePeriod
import com.browntowndev.enclave.domain.model.telemetry.UsageSpendSummary
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigDecimal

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

    // ENC-1371: retained gated-start flag shows retry only while Idle.
    @Test
    fun `retained sync retry shows while indexing is Idle`() {
        val state =
            factory.create(
                minimalArgs().copy(syncRetryRequired = true, isGoogleSignInInFlight = true),
            )

        assertTrue(state.home.showSyncRetry)
        assertTrue(state.home.isGoogleSignInInFlight)
    }

    @Test
    fun `retained sync retry does not double-render while indexing Failed`() {
        val state =
            factory.create(
                minimalArgs().copy(
                    syncRetryRequired = true,
                    syncIndexingStatus =
                        SyncIndexingStatus.Failed(
                            phase = com.browntowndev.enclave.domain.model.sync.SyncIndexingPhase.CLOUD_SYNC,
                        ),
                ),
            )

        assertFalse(state.home.showSyncRetry)
    }

    @Test
    fun `no retained sync retry hides retry while indexing is Idle`() {
        val state = factory.create(minimalArgs())

        assertFalse(state.home.showSyncRetry)
        assertFalse(state.home.isGoogleSignInInFlight)
    }
}
