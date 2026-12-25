package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class SettingsScreenTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun experienceSection_removesHapticPressAndKeepsHapticResponse() {
        composeExtension.setContent {
            EnclaveTheme {
                SettingsScreen(
                    uiState =
                        MockSettingsData.baseUiState.copy(
                            home = MockSettingsData.baseUiState.home.copy(hapticResponse = true),
                        ),
                    onCloseClick = {},
                    onLoginClick = {},
                    onLogoutClick = {},
                    onThemeChange = {},
                    onHapticResponseChange = {},
                    onBackgroundInferenceChange = {},
                    onShowDataControlsSheet = {},
                    onAutomaticErrorTrackingChange = {},
                    onRequestDeleteAllChats = {},
                    onConfirmDeleteAllChats = {},
                    onRequestDeleteAllMedia = {},
                    onConfirmDeleteAllMedia = {},
                    onRequestDeleteAllMemories = {},
                    onConfirmDeleteAllMemories = {},
                    onRequestDeleteAllArtifacts = {},
                    onConfirmDeleteAllArtifacts = {},
                    onRequestDeleteAccount = {},
                    onConfirmDeleteAccount = {},
                    onDismissDataControlsConfirmation = {},
                    onShowMemoriesSheet = {},
                    onAddMemory = {},
                    onEditMemory = {},
                    onUpdateMemoryDraft = { _, _ -> },
                    onSaveMemory = {},
                    onCancelMemoryEdit = {},
                    onDeleteMemory = {},
                    onShowTosSheet = {},
                    onShowFeedbackSheet = {},
                    onShowUsageSpendSheet = {},
                    onUsageSpendPeriodChange = {},
                    onShowOssLicensesSheet = {},
                    onShowVisionSettingsSheet = {},
                    onNavigateToModelConfigure = {},
                    onSetDefaultModel = { _, _ -> },
                    onShowLocalModelsSheet = {},
                    onShowByokSheet = {},
                    onNavigateToByokConfigure = {},
                    onStartCreateApiModelAsset = {},
                    onShowSearchSkillSheet = {},
                    onSearchSkillTabChange = {},
                    onSearchEnabledChange = {},
                    onSearchProviderChange = {},
                    onTavilyApiKeyChange = {},
                    onClearTavilyApiKey = {},
                    onExaApiKeyChange = {},
                    onClearExaApiKey = {},
                    onUpdateShowSearchProviderSwitchAlert = {},
                    onSaveSearchSkillSettings = { onSuccess -> onSuccess() },
                    onXSearchEnabledChange = {},
                    onXApiKeyChange = {},
                    onClearXApiKey = {},
                    onSaveXSearchSettings = { onSuccess -> onSuccess() },
                    onSelectApiModelAsset = {},
                    onSelectApiModelConfig = {},
                    onDeleteApiModelAsset = { _, _ -> },
                    onDeleteApiModelConfig = { _, _ -> },
                    onShowTtsProvidersSheet = {},
                    onNavigateToTtsConfigure = {},
                    onStartCreateTtsProviderAsset = {},
                    onSelectTtsProviderAsset = {},
                    onDeleteTtsProviderAsset = {},
                    onShowMediaProvidersSheet = {},
                    onNavigateToMediaConfigure = {},
                    onStartCreateMediaProviderAsset = {},
                    onSelectMediaProviderAsset = {},
                    onDeleteMediaProviderAsset = {},
                    onNavigateToLocalModelConfigure = {},
                    onSelectLocalModelAsset = {},
                    onSelectLocalModelConfig = {},
                    onDeleteLocalModelAsset = {},
                    onDeleteLocalModelConfig = {},
                    onConfirmDeletionWithReassignment = { _ -> },
                    onDismissDeletionSafety = {},
                )
            }
        }

        composeExtension.onAllNodesWithText("Haptic Press").assertCountEquals(0)
        // The theme-family picker (ENC-9) and Connectors section (ENC-1086) push
        // Experience below the fold; scroll the lazy list until the row composes.
        composeExtension.onNode(hasScrollAction()).performScrollToNode(hasText("Haptic Response"))
        composeExtension.onNodeWithText("Haptic Response").assertIsDisplayed()
        // ENC-1069: the toggle row carries merged toggleable semantics (title
        // text + On state on the one row node); the assertion is unchanged.
        composeExtension
            .onNode(hasText("Haptic Response") and isOn())
            .assertIsOn()
        // ENC-1086: main Settings shows the Connectors entry and no GitHub section.
        composeExtension.onAllNodesWithText("Connect your GitHub account.").assertCountEquals(0)
        composeExtension.onNode(hasScrollAction()).performScrollToNode(hasText("Connectors"))
        composeExtension.onAllNodesWithText("Connectors")[0].assertExists()
    }

    // ENC-583: Advanced is the single home of every provider-key (BYOK)
    // row; Models keeps only the default path (assignments, local models).
    @Test
    fun advancedSection_collectsProviderKeyRowsExactlyOnce() {
        var byokShows = 0
        var ttsShows = 0
        composeExtension.setContent {
            EnclaveTheme {
                SettingsScreen(
                    uiState = MockSettingsData.baseUiState,
                    onCloseClick = {},
                    onLoginClick = {},
                    onLogoutClick = {},
                    onThemeChange = {},
                    onHapticResponseChange = {},
                    onBackgroundInferenceChange = {},
                    onShowDataControlsSheet = {},
                    onAutomaticErrorTrackingChange = {},
                    onRequestDeleteAllChats = {},
                    onConfirmDeleteAllChats = {},
                    onRequestDeleteAllMedia = {},
                    onConfirmDeleteAllMedia = {},
                    onRequestDeleteAllMemories = {},
                    onConfirmDeleteAllMemories = {},
                    onRequestDeleteAllArtifacts = {},
                    onConfirmDeleteAllArtifacts = {},
                    onRequestDeleteAccount = {},
                    onConfirmDeleteAccount = {},
                    onDismissDataControlsConfirmation = {},
                    onShowMemoriesSheet = {},
                    onAddMemory = {},
                    onEditMemory = {},
                    onUpdateMemoryDraft = { _, _ -> },
                    onSaveMemory = {},
                    onCancelMemoryEdit = {},
                    onDeleteMemory = {},
                    onShowTosSheet = {},
                    onShowFeedbackSheet = {},
                    onShowUsageSpendSheet = {},
                    onUsageSpendPeriodChange = {},
                    onShowOssLicensesSheet = {},
                    onShowVisionSettingsSheet = {},
                    onNavigateToModelConfigure = {},
                    onSetDefaultModel = { _, _ -> },
                    onShowLocalModelsSheet = {},
                    onShowByokSheet = { show -> if (show) byokShows++ },
                    onNavigateToByokConfigure = {},
                    onStartCreateApiModelAsset = {},
                    onShowSearchSkillSheet = {},
                    onSearchSkillTabChange = {},
                    onSearchEnabledChange = {},
                    onSearchProviderChange = {},
                    onTavilyApiKeyChange = {},
                    onClearTavilyApiKey = {},
                    onExaApiKeyChange = {},
                    onClearExaApiKey = {},
                    onUpdateShowSearchProviderSwitchAlert = {},
                    onSaveSearchSkillSettings = { onSuccess -> onSuccess() },
                    onXSearchEnabledChange = {},
                    onXApiKeyChange = {},
                    onClearXApiKey = {},
                    onSaveXSearchSettings = { onSuccess -> onSuccess() },
                    onSelectApiModelAsset = {},
                    onSelectApiModelConfig = {},
                    onDeleteApiModelAsset = { _, _ -> },
                    onDeleteApiModelConfig = { _, _ -> },
                    onShowTtsProvidersSheet = { show -> if (show) ttsShows++ },
                    onNavigateToTtsConfigure = {},
                    onStartCreateTtsProviderAsset = {},
                    onSelectTtsProviderAsset = {},
                    onDeleteTtsProviderAsset = {},
                    onShowMediaProvidersSheet = {},
                    onNavigateToMediaConfigure = {},
                    onStartCreateMediaProviderAsset = {},
                    onSelectMediaProviderAsset = {},
                    onDeleteMediaProviderAsset = {},
                    onNavigateToLocalModelConfigure = {},
                    onSelectLocalModelAsset = {},
                    onSelectLocalModelConfig = {},
                    onDeleteLocalModelAsset = {},
                    onDeleteLocalModelConfig = {},
                    onConfirmDeletionWithReassignment = { _ -> },
                    onDismissDeletionSafety = {},
                )
            }
        }

        // Default path (Models) still owns its rows, exactly once.
        composeExtension.onNode(hasScrollAction()).performScrollToNode(hasText("Local Models"))
        composeExtension.onAllNodesWithText("Local Models", substring = false).assertCountEquals(1)
        composeExtension.onAllNodesWithText("Model Role Assignments", substring = false).assertCountEquals(1)

        // Advanced collects each provider-key row exactly once, in one place.
        composeExtension.onNode(hasScrollAction()).performScrollToNode(hasText("BYOK", substring = false))
        composeExtension.onNodeWithTag("advanced_section_header").assertIsDisplayed()
        composeExtension.onAllNodesWithTag("advanced_section_header").assertCountEquals(1)
        composeExtension.onAllNodesWithTag("byok_row").assertCountEquals(1)
        composeExtension.onAllNodesWithTag("tts_providers_row").assertCountEquals(1)
        composeExtension.onAllNodesWithTag("live_voice_row").assertCountEquals(1)
        composeExtension.onAllNodesWithTag("media_providers_row").assertCountEquals(1)
        composeExtension.onAllNodesWithText("BYOK", substring = false).assertCountEquals(1)

        composeExtension.onNodeWithTag("byok_row").performClick()
        assertEquals(1, byokShows)
        composeExtension.onNodeWithTag("tts_providers_row").performClick()
        assertEquals(1, ttsShows)
    }

    @Test
    fun notSubscribed_showsSubscribeAction() {
        var opened = false
        renderWithSubscription(SubscriptionUiState.NotSubscribed) { opened = true }

        composeExtension.onNodeWithText("Enclave subscription").assertIsDisplayed()
        composeExtension.onNodeWithText("Not subscribed").assertIsDisplayed()
        composeExtension.onNodeWithText("Subscribe").performScrollTo().assertIsDisplayed()
        composeExtension.onNodeWithText("Subscribe").performClick()
        assert(opened)
    }

    @Test
    fun subscribed_showsManageActionWithExpiryLabel() {
        renderWithSubscription(SubscriptionUiState.Subscribed(expiryLabel = "Active until Nov 14, 2023")) {}

        composeExtension.onNodeWithText("Enclave subscription").assertIsDisplayed()
        composeExtension.onNodeWithText("Active until Nov 14, 2023").assertIsDisplayed()
        composeExtension.onNodeWithText("Manage subscription").performScrollTo().assertIsDisplayed()
        composeExtension.onAllNodesWithText("Subscribe", substring = false).assertCountEquals(0)
    }

    @Test
    fun subscriptionError_showsStatusWithoutAction() {
        renderWithSubscription(SubscriptionUiState.Error) {}

        composeExtension.onNodeWithText("Could not load subscription status.").assertIsDisplayed()
        composeExtension.onAllNodesWithText("Subscribe", substring = false).assertCountEquals(0)
        composeExtension.onAllNodesWithText("Manage subscription", substring = false).assertCountEquals(0)
    }

    @Test
    fun hiddenSubscription_rendersNothing() {
        renderWithSubscription(SubscriptionUiState.Hidden) {}

        composeExtension.onAllNodesWithText("Enclave subscription").assertCountEquals(0)
    }

    @Test
    fun accountSection_hidesSyncIndicatorWhenIdle_andShowsRunningOrRetryWhenActiveOrFailed() {
        val signedInAuth =
            AuthStateUi.Authenticated(
                UserProfileUi(uid = "u1", displayName = "Sean", email = "sean@example.com", photoUrl = null),
            )
        var retryClicks = 0

        val idleState =
            MockSettingsData.baseUiState.copy(
                home =
                    MockSettingsData.baseUiState.home.copy(
                        auth = signedInAuth,
                        syncIndexingStatus = SyncIndexingStatusUi.Idle,
                    ),
            )
        composeExtension.setContent {
            EnclaveTheme {
                renderSyncTestScreen(uiState = idleState, onRetrySyncClick = { retryClicks++ })
            }
        }
        composeExtension.onAllNodesWithText("Retry", substring = false).assertCountEquals(0)
        composeExtension.onAllNodesWithText("Syncing", substring = true).assertCountEquals(0)
    }

    @Test
    fun accountSection_showsRunningStatusAndFailedRetryButton() {
        val signedInAuth =
            AuthStateUi.Authenticated(
                UserProfileUi(uid = "u1", displayName = "Sean", email = "sean@example.com", photoUrl = null),
            )
        var retryClicks = 0
        composeExtension.setContent {
            EnclaveTheme {
                renderSyncTestScreen(
                    uiState =
                        MockSettingsData.baseUiState.copy(
                            home =
                                MockSettingsData.baseUiState.home.copy(
                                    auth = signedInAuth,
                                    syncIndexingStatus = SyncIndexingStatusUi.Failed("Sync failed: timeout"),
                                ),
                        ),
                    onRetrySyncClick = { retryClicks++ },
                )
            }
        }
        composeExtension.onNodeWithText("Sync failed: timeout").assertIsDisplayed()
        composeExtension.onNodeWithText("Retry").performClick()
        assertEquals(1, retryClicks)
    }

    @Test
    fun accountSection_showsRunningSyncLabelWithoutRetry() {
        val signedInAuth =
            AuthStateUi.Authenticated(
                UserProfileUi(uid = "u1", displayName = "Sean", email = "sean@example.com", photoUrl = null),
            )
        composeExtension.setContent {
            EnclaveTheme {
                renderSyncTestScreen(
                    uiState =
                        MockSettingsData.baseUiState.copy(
                            home =
                                MockSettingsData.baseUiState.home.copy(
                                    auth = signedInAuth,
                                    syncIndexingStatus =
                                        SyncIndexingStatusUi.Running(
                                            label = "Indexing data (3/10)...",
                                            progressFraction = 0.3f,
                                        ),
                                ),
                        ),
                    onRetrySyncClick = {},
                )
            }
        }
        composeExtension.onNodeWithText("Indexing data (3/10)...").assertIsDisplayed()
        composeExtension.onAllNodesWithText("Retry", substring = false).assertCountEquals(0)
    }

    @androidx.compose.runtime.Composable
    private fun renderSyncTestScreen(
        uiState: SettingsUiState,
        onRetrySyncClick: () -> Unit,
    ) {
        SettingsScreen(
            uiState = uiState,
            onCloseClick = {},
            onLoginClick = {},
            onLogoutClick = {},
            onOpenSubscription = {},
            onRetrySyncClick = onRetrySyncClick,
            onThemeChange = {},
            onHapticResponseChange = {},
            onBackgroundInferenceChange = {},
            onShowDataControlsSheet = {},
            onAutomaticErrorTrackingChange = {},
            onRequestDeleteAllChats = {},
            onConfirmDeleteAllChats = {},
            onRequestDeleteAllMedia = {},
            onConfirmDeleteAllMedia = {},
            onRequestDeleteAllMemories = {},
            onConfirmDeleteAllMemories = {},
            onRequestDeleteAllArtifacts = {},
            onConfirmDeleteAllArtifacts = {},
            onRequestDeleteAccount = {},
            onConfirmDeleteAccount = {},
            onDismissDataControlsConfirmation = {},
            onShowMemoriesSheet = {},
            onAddMemory = {},
            onEditMemory = {},
            onUpdateMemoryDraft = { _, _ -> },
            onSaveMemory = {},
            onCancelMemoryEdit = {},
            onDeleteMemory = {},
            onShowTosSheet = {},
            onShowFeedbackSheet = {},
            onShowUsageSpendSheet = {},
            onUsageSpendPeriodChange = {},
            onShowOssLicensesSheet = {},
            onShowVisionSettingsSheet = {},
            onNavigateToModelConfigure = {},
            onSetDefaultModel = { _, _ -> },
            onShowLocalModelsSheet = {},
            onShowByokSheet = {},
            onNavigateToByokConfigure = {},
            onStartCreateApiModelAsset = {},
            onShowSearchSkillSheet = {},
            onSearchSkillTabChange = {},
            onSearchEnabledChange = {},
            onSearchProviderChange = {},
            onTavilyApiKeyChange = {},
            onClearTavilyApiKey = {},
            onExaApiKeyChange = {},
            onClearExaApiKey = {},
            onUpdateShowSearchProviderSwitchAlert = {},
            onSaveSearchSkillSettings = { onSuccess -> onSuccess() },
            onXSearchEnabledChange = {},
            onXApiKeyChange = {},
            onClearXApiKey = {},
            onSaveXSearchSettings = { onSuccess -> onSuccess() },
            onSelectApiModelAsset = {},
            onSelectApiModelConfig = {},
            onDeleteApiModelAsset = { _, _ -> },
            onDeleteApiModelConfig = { _, _ -> },
            onShowTtsProvidersSheet = {},
            onNavigateToTtsConfigure = {},
            onStartCreateTtsProviderAsset = {},
            onSelectTtsProviderAsset = {},
            onDeleteTtsProviderAsset = {},
            onShowMediaProvidersSheet = {},
            onNavigateToMediaConfigure = {},
            onStartCreateMediaProviderAsset = {},
            onSelectMediaProviderAsset = {},
            onDeleteMediaProviderAsset = {},
            onNavigateToLocalModelConfigure = {},
            onSelectLocalModelAsset = {},
            onSelectLocalModelConfig = {},
            onDeleteLocalModelAsset = {},
            onDeleteLocalModelConfig = {},
            onConfirmDeletionWithReassignment = { _ -> },
            onDismissDeletionSafety = {},
        )
    }

    private fun renderWithSubscription(
        subscription: SubscriptionUiState,
        onOpenSubscription: () -> Unit,
    ) {
        composeExtension.setContent {
            EnclaveTheme {
                SettingsScreen(
                    uiState =
                        MockSettingsData.baseUiState.copy(
                            home = MockSettingsData.baseUiState.home.copy(subscription = subscription),
                        ),
                    onCloseClick = {},
                    onLoginClick = {},
                    onLogoutClick = {},
                    onOpenSubscription = onOpenSubscription,
                    onThemeChange = {},
                    onHapticResponseChange = {},
                    onBackgroundInferenceChange = {},
                    onShowDataControlsSheet = {},
                    onAutomaticErrorTrackingChange = {},
                    onRequestDeleteAllChats = {},
                    onConfirmDeleteAllChats = {},
                    onRequestDeleteAllMedia = {},
                    onConfirmDeleteAllMedia = {},
                    onRequestDeleteAllMemories = {},
                    onConfirmDeleteAllMemories = {},
                    onRequestDeleteAllArtifacts = {},
                    onConfirmDeleteAllArtifacts = {},
                    onRequestDeleteAccount = {},
                    onConfirmDeleteAccount = {},
                    onDismissDataControlsConfirmation = {},
                    onShowMemoriesSheet = {},
                    onAddMemory = {},
                    onEditMemory = {},
                    onUpdateMemoryDraft = { _, _ -> },
                    onSaveMemory = {},
                    onCancelMemoryEdit = {},
                    onDeleteMemory = {},
                    onShowTosSheet = {},
                    onShowFeedbackSheet = {},
                    onShowUsageSpendSheet = {},
                    onUsageSpendPeriodChange = {},
                    onShowOssLicensesSheet = {},
                    onShowVisionSettingsSheet = {},
                    onNavigateToModelConfigure = {},
                    onSetDefaultModel = { _, _ -> },
                    onShowLocalModelsSheet = {},
                    onShowByokSheet = {},
                    onNavigateToByokConfigure = {},
                    onStartCreateApiModelAsset = {},
                    onShowSearchSkillSheet = {},
                    onSearchSkillTabChange = {},
                    onSearchEnabledChange = {},
                    onSearchProviderChange = {},
                    onTavilyApiKeyChange = {},
                    onClearTavilyApiKey = {},
                    onExaApiKeyChange = {},
                    onClearExaApiKey = {},
                    onUpdateShowSearchProviderSwitchAlert = {},
                    onSaveSearchSkillSettings = { onSuccess -> onSuccess() },
                    onXSearchEnabledChange = {},
                    onXApiKeyChange = {},
                    onClearXApiKey = {},
                    onSaveXSearchSettings = { onSuccess -> onSuccess() },
                    onSelectApiModelAsset = {},
                    onSelectApiModelConfig = {},
                    onDeleteApiModelAsset = { _, _ -> },
                    onDeleteApiModelConfig = { _, _ -> },
                    onShowTtsProvidersSheet = {},
                    onNavigateToTtsConfigure = {},
                    onStartCreateTtsProviderAsset = {},
                    onSelectTtsProviderAsset = {},
                    onDeleteTtsProviderAsset = {},
                    onShowMediaProvidersSheet = {},
                    onNavigateToMediaConfigure = {},
                    onStartCreateMediaProviderAsset = {},
                    onSelectMediaProviderAsset = {},
                    onDeleteMediaProviderAsset = {},
                    onNavigateToLocalModelConfigure = {},
                    onSelectLocalModelAsset = {},
                    onSelectLocalModelConfig = {},
                    onDeleteLocalModelAsset = {},
                    onDeleteLocalModelConfig = {},
                    onConfirmDeletionWithReassignment = { _ -> },
                    onDismissDeletionSafety = {},
                )
            }
        }
    }
}
