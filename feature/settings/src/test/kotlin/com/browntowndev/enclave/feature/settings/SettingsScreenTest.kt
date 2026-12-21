package com.browntowndev.enclave.feature.settings

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.Rule
import org.junit.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@Tag("slow")
class SettingsScreenTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun experienceSection_removesHapticPressAndKeepsHapticResponse() {
        composeTestRule.setContent {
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
                    onSetDefaultModel = { _, _, _, _, _, _, _ -> },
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
                    onConfirmDeletionWithReassignment = { _, _, _ -> },
                    onDismissDeletionSafety = {},
                )
            }
        }

        composeTestRule.onAllNodesWithText("Haptic Press").assertCountEquals(0)
        // The theme-family picker (ENC-9) and Connectors section (ENC-1086) push
        // Experience below the fold; scroll the lazy list until the row composes.
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("Haptic Response"))
        composeTestRule.onNodeWithText("Haptic Response").assertIsDisplayed()
        composeTestRule
            .onNode(hasAnySibling(hasText("Haptic Response")) and isOn(), useUnmergedTree = true)
            .assertIsOn()
        // ENC-1086: main Settings shows the Connectors entry and no GitHub section.
        composeTestRule.onAllNodesWithText("Connect your GitHub account.").assertCountEquals(0)
        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("Connectors"))
        composeTestRule.onAllNodesWithText("Connectors")[0].assertExists()
    }

    @Test
    fun notSubscribed_showsSubscribeAction() {
        var opened = false
        renderWithSubscription(SubscriptionUiState.NotSubscribed) { opened = true }

        composeTestRule.onNodeWithText("Enclave subscription").assertIsDisplayed()
        composeTestRule.onNodeWithText("Not subscribed").assertIsDisplayed()
        composeTestRule.onNodeWithText("Subscribe").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Subscribe").performClick()
        assert(opened)
    }

    @Test
    fun subscribed_showsManageActionWithExpiryLabel() {
        renderWithSubscription(SubscriptionUiState.Subscribed(expiryLabel = "Active until Nov 14, 2023")) {}

        composeTestRule.onNodeWithText("Enclave subscription").assertIsDisplayed()
        composeTestRule.onNodeWithText("Active until Nov 14, 2023").assertIsDisplayed()
        composeTestRule.onNodeWithText("Manage subscription").performScrollTo().assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Subscribe", substring = false).assertCountEquals(0)
    }

    @Test
    fun subscriptionError_showsStatusWithoutAction() {
        renderWithSubscription(SubscriptionUiState.Error) {}

        composeTestRule.onNodeWithText("Could not load subscription status.").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Subscribe", substring = false).assertCountEquals(0)
        composeTestRule.onAllNodesWithText("Manage subscription", substring = false).assertCountEquals(0)
    }

    @Test
    fun hiddenSubscription_rendersNothing() {
        renderWithSubscription(SubscriptionUiState.Hidden) {}

        composeTestRule.onAllNodesWithText("Enclave subscription").assertCountEquals(0)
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
        composeTestRule.setContent {
            EnclaveTheme {
                renderSyncTestScreen(uiState = idleState, onRetrySyncClick = { retryClicks++ })
            }
        }
        composeTestRule.onAllNodesWithText("Retry", substring = false).assertCountEquals(0)
        composeTestRule.onAllNodesWithText("Syncing", substring = true).assertCountEquals(0)
    }

    @Test
    fun accountSection_showsRunningStatusAndFailedRetryButton() {
        val signedInAuth =
            AuthStateUi.Authenticated(
                UserProfileUi(uid = "u1", displayName = "Sean", email = "sean@example.com", photoUrl = null),
            )
        var retryClicks = 0
        composeTestRule.setContent {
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
        composeTestRule.onNodeWithText("Sync failed: timeout").assertIsDisplayed()
        composeTestRule.onNodeWithText("Retry").performClick()
        assertEquals(1, retryClicks)
    }

    @Test
    fun accountSection_showsRunningSyncLabelWithoutRetry() {
        val signedInAuth =
            AuthStateUi.Authenticated(
                UserProfileUi(uid = "u1", displayName = "Sean", email = "sean@example.com", photoUrl = null),
            )
        composeTestRule.setContent {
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
        composeTestRule.onNodeWithText("Indexing data (3/10)...").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Retry", substring = false).assertCountEquals(0)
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
            onSetDefaultModel = { _, _, _, _, _, _, _ -> },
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
            onConfirmDeletionWithReassignment = { _, _, _ -> },
            onDismissDeletionSafety = {},
        )
    }

    private fun renderWithSubscription(
        subscription: SubscriptionUiState,
        onOpenSubscription: () -> Unit,
    ) {
        composeTestRule.setContent {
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
                    onSetDefaultModel = { _, _, _, _, _, _, _ -> },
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
                    onConfirmDeletionWithReassignment = { _, _, _ -> },
                    onDismissDeletionSafety = {},
                )
            }
        }
    }
}
