package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveAppBarChrome
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSettingsSection
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveThemeChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow
import com.browntowndev.enclave.core.ui.component.enclave.GoogleSignInButton
import com.browntowndev.enclave.core.ui.component.sheet.TosBottomSheet
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.component.vault.VaultReauthBottomSheet
import com.browntowndev.enclave.core.ui.component.vault.VaultUserUiState
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.settings.usage.UsageSpendBottomSheet

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList")
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    customizationState: CustomizationUiState = uiState.customization,
    dataControlsState: DataControlsUiState = uiState.dataControls,
    memoriesState: MemoriesUiState = uiState.memories,
    feedbackState: FeedbackUiState = uiState.feedback,
    usageSpendState: UsageSpendSheetUiState = uiState.usageSpend,
    localModelsSheetState: LocalModelsSheetUiState = uiState.localModelsSheet,
    localModelEditorState: LocalModelEditorUiState = uiState.localModelEditor,
    apiProvidersSheetState: ApiProvidersSheetUiState = uiState.apiProvidersSheet,
    apiProviderEditorState: ApiProviderEditorUiState = uiState.apiProviderEditor,
    searchEditorsState: SearchEditorsUiState =
        SearchEditorsUiState(
            searchSkill = uiState.searchSkillEditor,
            xSearch = uiState.xSearchEditor,
            tabIndex = uiState.home.searchSkillTabIndex,
            isSheetOpen = uiState.home.isSearchSkillSheetOpen,
        ),
    ttsProvidersSheetState: TtsProvidersSheetUiState = uiState.ttsProvidersSheet,
    ttsProviderEditorState: TtsProviderEditorUiState = uiState.ttsProviderEditor,
    liveVoiceProvidersSheetState: LiveVoiceProvidersSheetUiState = uiState.liveVoiceProvidersSheet,
    liveVoiceProviderEditorState: LiveVoiceProviderEditorUiState = uiState.liveVoiceProviderEditor,
    mediaProvidersSheetState: MediaProvidersSheetUiState = uiState.mediaProvidersSheet,
    mediaProviderEditorState: MediaProviderEditorUiState = uiState.mediaProviderEditor,
    assignmentsState: ModelAssignmentsUiState = uiState.assignments,
    deletionState: DeletionFlowUiState = uiState.deletion,
    vaultReauthState: VaultReauthSheetState = uiState.vaultReauthSheet,
    onCloseClick: () -> Unit,
    onNavigateToProfileBuilder: () -> Unit = {},
    onLoginClick: () -> Unit,
    onLogoutClick: () -> Unit,
    onOpenSubscription: () -> Unit = {},
    onThemeChange: (AppThemeUi) -> Unit,
    onThemeFamilyChange: (ThemeFamilyUi) -> Unit = {},
    onHapticResponseChange: (Boolean) -> Unit,
    onBackgroundInferenceChange: (Boolean) -> Unit,
    onShowDataControlsSheet: (Boolean) -> Unit,
    onAutomaticErrorTrackingChange: (Boolean) -> Unit,
    onRequestDeleteAllChats: () -> Unit,
    onConfirmDeleteAllChats: () -> Unit,
    onRequestDeleteAllMedia: () -> Unit,
    onConfirmDeleteAllMedia: () -> Unit,
    onRequestDeleteAllMemories: () -> Unit,
    onConfirmDeleteAllMemories: () -> Unit,
    onRequestDeleteAllArtifacts: () -> Unit,
    onConfirmDeleteAllArtifacts: () -> Unit,
    onRequestDeleteAccount: () -> Unit,
    onConfirmDeleteAccount: () -> Unit,
    onDismissDataControlsConfirmation: () -> Unit,
    onShowMemoriesSheet: (Boolean) -> Unit,
    onAddMemory: () -> Unit,
    onEditMemory: (StoredMemory) -> Unit,
    onUpdateMemoryDraft: (String, MemoryCategoryUi) -> Unit,
    onSaveMemory: () -> Unit,
    onCancelMemoryEdit: () -> Unit,
    onDeleteMemory: (String) -> Unit,
    onShowTosSheet: (Boolean) -> Unit,
    onShowFeedbackSheet: (Boolean) -> Unit,
    onShowUsageSpendSheet: (Boolean) -> Unit,
    onUsageSpendPeriodChange: (UsagePeriodUi) -> Unit,
    onShowOssLicensesSheet: (Boolean) -> Unit,
    onShowVisionSettingsSheet: (Boolean) -> Unit,
    onNavigateToModelConfigure: (ModelTypeUi) -> Unit,
    onSetDefaultModel: (
        ModelTypeUi,
        String?,
        String?,
        String?,
        String?,
        String?,
    ) -> Unit,
    onShowLocalModelsSheet: (Boolean) -> Unit,
    onShowByokSheet: (Boolean) -> Unit,
    onNavigateToByokConfigure: () -> Unit,
    onStartCreateApiModelAsset: () -> Unit,
    onShowSearchSkillSheet: (Boolean) -> Unit,
    onSearchSkillTabChange: (Int) -> Unit,
    onSearchEnabledChange: (Boolean) -> Unit,
    onSearchProviderChange: (SearchProviderUi) -> Unit,
    onTavilyApiKeyChange: (String) -> Unit,
    onClearTavilyApiKey: () -> Unit,
    onExaApiKeyChange: (String) -> Unit,
    onClearExaApiKey: () -> Unit,
    onUpdateShowSearchProviderSwitchAlert: (Boolean) -> Unit,
    onSaveSearchSkillSettings: (onSuccess: () -> Unit) -> Unit,
    onXSearchEnabledChange: (Boolean) -> Unit,
    onXApiKeyChange: (String) -> Unit,
    onClearXApiKey: () -> Unit,
    onSaveXSearchSettings: (onSuccess: () -> Unit) -> Unit,
    onSelectApiModelAsset: (ApiModelAssetUi?) -> Unit,
    onSelectApiModelConfig: (ApiModelConfigUi?) -> Unit,
    onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    onDeleteApiModelConfig: (String, () -> Unit) -> Unit,
    onShowTtsProvidersSheet: (Boolean) -> Unit,
    onNavigateToTtsConfigure: () -> Unit,
    onStartCreateTtsProviderAsset: () -> Unit,
    onSelectTtsProviderAsset: (TtsProviderAssetUi?) -> Unit,
    onDeleteTtsProviderAsset: (String) -> Unit,
    onShowLiveVoiceProvidersSheet: (Boolean) -> Unit = {},
    onNavigateToLiveVoiceConfigure: () -> Unit = {},
    onStartCreateLiveVoiceProviderAsset: () -> Unit = {},
    onSelectLiveVoiceProviderAsset: (LiveVoiceProviderAssetUi?) -> Unit = {},
    onDeleteLiveVoiceProviderAsset: (String) -> Unit = {},
    onNavigateToCacConfigure: () -> Unit = {},
    onShowMediaProvidersSheet: (Boolean) -> Unit,
    onNavigateToMediaConfigure: () -> Unit,
    onStartCreateMediaProviderAsset: () -> Unit,
    onSelectMediaProviderAsset: (MediaProviderAssetUi?) -> Unit,
    onDeleteMediaProviderAsset: (String) -> Unit,
    onNavigateToLocalModelConfigure: () -> Unit,
    onSelectLocalModelAsset: (LocalModelAssetUi?) -> Unit,
    onSelectLocalModelConfig: (LocalModelConfigUi?) -> Unit,
    onDeleteLocalModelAsset: (String) -> Unit,
    onDeleteLocalModelConfig: (String) -> Unit,
    onConfirmDeletionWithReassignment: (String?, String?, String?) -> Unit,
    onDismissDeletionSafety: () -> Unit,
    onDeleteModelPack: (String) -> Unit = {},
    onSubmitVaultReauthPassword: (String) -> Unit = {},
    onConfirmAdoptCloudFromSettings: () -> Unit = {},
    onCancelVaultReauth: () -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val sheetUiState =
        uiState.withSettingsSlices(
            customizationState = customizationState,
            dataControlsState = dataControlsState,
            memoriesState = memoriesState,
            feedbackState = feedbackState,
            usageSpendState = usageSpendState,
            localModelsSheetState = localModelsSheetState,
            localModelEditorState = localModelEditorState,
            apiProvidersSheetState = apiProvidersSheetState,
            apiProviderEditorState = apiProviderEditorState,
            searchEditorsState = searchEditorsState,
            ttsProvidersSheetState = ttsProvidersSheetState,
            ttsProviderEditorState = ttsProviderEditorState,
            liveVoiceProvidersSheetState = liveVoiceProvidersSheetState,
            liveVoiceProviderEditorState = liveVoiceProviderEditorState,
            mediaProvidersSheetState = mediaProvidersSheetState,
            mediaProviderEditorState = mediaProviderEditorState,
            assignmentsState = assignmentsState,
            deletionState = deletionState,
            vaultReauthState = vaultReauthState,
        )
    // Glass-host route (ENC-430, ENC-421/425 seam): with an EnclaveGlassHost
    // above and the Tonal family, the content column is the haze source and
    // this top bar glazes over the list scrolling beneath it; without a host
    // or under Neo the bar renders solid in-flow (chrome.top = 0 there).
    EnclaveTabScaffold(
        snackbarHostState = snackbarHostState,
        horizontalPadding = EnclaveThemeAccessor.screenHorizontalPadding,
        overlayTopBar = true,
        topBar = {
            EnclaveAppBarChrome {
                Text(
                    text = "Settings",
                    style = EnclaveThemeAccessor.spec.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                EnclaveIconButton(
                    onClick = onCloseClick,
                    icon = Icons.Default.Close,
                    contentDescription = "Close settings",
                )
            }
        },
    ) { chrome ->
        val navigationBarsBottom =
            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        LazyColumn(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            contentPadding = PaddingValues(top = chrome.top, bottom = navigationBarsBottom),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
        ) {
            item {
                AccountSection(
                    authState = uiState.home.auth,
                    subscription = uiState.home.subscription,
                    isReindexing = uiState.home.isReindexing,
                    reindexProgress = uiState.home.reindexProgress,
                    onLoginClick = onLoginClick,
                    onLogoutClick = onLogoutClick,
                    onOpenSubscription = onOpenSubscription,
                )
            }

            item {
                EnclaveSectionHeader(text = "Appearance")
                ThemeFamilySelection(
                    selectedFamily = uiState.home.themeFamily,
                    onThemeFamilyChange = onThemeFamilyChange,
                )
                Spacer(modifier = Modifier.height(8.dp))
                ThemeSelection(
                    selectedTheme = uiState.home.theme,
                    onThemeChange = onThemeChange,
                )
            }

            item {
                EnclaveSectionHeader(text = "Experience")
                EnclaveSettingsSection {
                    EnclaveToggleRow(
                        title = "Haptic Response",
                        icon = Icons.Default.Vibration,
                        checked = uiState.home.hapticResponse,
                        onCheckedChange = onHapticResponseChange,
                    )
                    EnclaveToggleRow(
                        title = "Background Inference",
                        subtitle = "Allow chat generation to continue when the app is in the background",
                        icon = Icons.Default.Cloud,
                        checked = uiState.home.backgroundInferenceEnabled,
                        onCheckedChange = onBackgroundInferenceChange,
                    )
                }
            }

            item {
                EnclaveSectionHeader(text = "Models")
                EnclaveSettingsSection {
                    EnclaveNavRow(
                        title = "Model Role Assignments",
                        subtitle = "Set models for chat, media, and tts",
                        icon = Icons.AutoMirrored.Filled.Rule,
                        onClick = { onNavigateToModelConfigure(ModelTypeUi.MAIN) },
                    )
                    EnclaveNavRow(
                        title = "Local Models",
                        subtitle = "Manage on-device models",
                        icon = Icons.Default.Memory,
                        onClick = { onShowLocalModelsSheet(true) },
                    )
                    EnclaveNavRow(
                        title = "API Models",
                        subtitle = "Manage API keys and presets",
                        icon = Icons.Default.Cloud,
                        onClick = { onShowByokSheet(true) },
                    )
                    EnclaveNavRow(
                        title = "Text to Speech Models",
                        subtitle = "Manage TTS voices and API keys",
                        icon = Icons.Default.Vibration,
                        onClick = { onShowTtsProvidersSheet(true) },
                    )
                    EnclaveNavRow(
                        title = "Live Voice",
                        subtitle = "Manage realtime speech-to-speech providers",
                        icon = Icons.Default.GraphicEq,
                        onClick = { onShowLiveVoiceProvidersSheet(true) },
                    )
                    EnclaveNavRow(
                        title = "Media Generation Models",
                        subtitle = "Manage Image and Video generation APIs",
                        icon = Icons.Default.Palette,
                        onClick = { onShowMediaProvidersSheet(true) },
                    )
                }
            }

            item {
                SettingsToolsSection(
                    searchSkillEnabled = searchEditorsState.searchSkill.enabled,
                    xSearchEnabled = searchEditorsState.xSearch.enabled,
                    onShowSearchSkillSheet = onShowSearchSkillSheet,
                    onShowVisionSettingsSheet = onShowVisionSettingsSheet,
                    onNavigateToProfileBuilder = onNavigateToProfileBuilder,
                    onNavigateToCacConfigure = onNavigateToCacConfigure,
                )
            }

            item {
                EnclaveSectionHeader(text = "Data & Privacy")
                EnclaveSettingsSection {
                    EnclaveNavRow(
                        title = "Usage & Spend",
                        icon = Icons.Default.BarChart,
                        onClick = { onShowUsageSpendSheet(true) },
                        modifier = Modifier.testTag("usage_spend_row"),
                    )
                    EnclaveNavRow(
                        title = "Memories",
                        icon = Icons.Default.SmartToy,
                        onClick = { onShowMemoriesSheet(true) },
                    )
                    EnclaveNavRow(
                        title = "Data Controls",
                        icon = Icons.Default.Shield,
                        onClick = { onShowDataControlsSheet(true) },
                    )
                }
            }

            item {
                EnclaveSectionHeader(text = "About")
                EnclaveSettingsSection {
                    EnclaveNavRow(
                        title = "Terms of Service",
                        icon = Icons.Default.Info,
                        onClick = { onShowTosSheet(true) },
                    )
                    EnclaveNavRow(
                        title = "Feedback",
                        icon = Icons.Default.Feedback,
                        onClick = { onShowFeedbackSheet(true) },
                    )
                    EnclaveNavRow(
                        title = "Licenses & Attributions",
                        icon = Icons.Default.Info,
                        onClick = { onShowOssLicensesSheet(true) },
                    )
                }
            }
        }

        if (uiState.home.isVisionSettingsSheetOpen) {
            VisionSettingsBottomSheet(
                uiState = sheetUiState,
                onDismiss = { onShowVisionSettingsSheet(false) },
                onSetDefaultModel = onSetDefaultModel,
            )
        }

        if (apiProvidersSheetState.isVisible) {
            ByokBottomSheet(
                uiState = sheetUiState,
                onDismiss = { onShowByokSheet(false) },
                onNavigateToByokConfigure = onNavigateToByokConfigure,
                onStartCreateApiModelAsset = onStartCreateApiModelAsset,
                onSelectApiModelAsset = onSelectApiModelAsset,
                onSelectApiModelConfig = onSelectApiModelConfig,
                onDeleteApiModelAsset = onDeleteApiModelAsset,
                onDeleteApiModelConfig = onDeleteApiModelConfig,
                onConfirmDeletionWithReassignment = onConfirmDeletionWithReassignment,
                onDismissDeletionSafety = onDismissDeletionSafety,
            )
        }

        if (ttsProvidersSheetState.isVisible) {
            TtsProvidersBottomSheet(
                uiState = sheetUiState,
                onDismiss = { onShowTtsProvidersSheet(false) },
                onNavigateToTtsConfigure = onNavigateToTtsConfigure,
                onStartCreateTtsProviderAsset = onStartCreateTtsProviderAsset,
                onSelectTtsProviderAsset = onSelectTtsProviderAsset,
                onDeleteTtsProviderAsset = onDeleteTtsProviderAsset,
            )
        }

        if (liveVoiceProvidersSheetState.isVisible) {
            LiveVoiceProvidersBottomSheet(
                uiState = sheetUiState,
                onDismiss = { onShowLiveVoiceProvidersSheet(false) },
                onNavigateToLiveVoiceConfigure = onNavigateToLiveVoiceConfigure,
                onStartCreateLiveVoiceProviderAsset = onStartCreateLiveVoiceProviderAsset,
                onSelectLiveVoiceProviderAsset = onSelectLiveVoiceProviderAsset,
                onDeleteLiveVoiceProviderAsset = onDeleteLiveVoiceProviderAsset,
            )
        }

        if (dataControlsState.isSheetOpen) {
            DataControlsBottomSheet(
                uiState = sheetUiState,
                actions =
                    DataControlsActions(
                        onDismiss = { onShowDataControlsSheet(false) }, onAutomaticErrorTrackingChange = onAutomaticErrorTrackingChange,
                        onRequestDeleteAllChats = onRequestDeleteAllChats, onConfirmDeleteAllChats = onConfirmDeleteAllChats,
                        onRequestDeleteAllMedia = onRequestDeleteAllMedia, onConfirmDeleteAllMedia = onConfirmDeleteAllMedia,
                        onRequestDeleteAllMemories = onRequestDeleteAllMemories, onConfirmDeleteAllMemories = onConfirmDeleteAllMemories,
                        onRequestDeleteAllArtifacts = onRequestDeleteAllArtifacts,
                        onConfirmDeleteAllArtifacts = onConfirmDeleteAllArtifacts,
                        onRequestDeleteAccount = onRequestDeleteAccount, onConfirmDeleteAccount = onConfirmDeleteAccount,
                        onDismissConfirmation = onDismissDataControlsConfirmation,
                    ),
            )
        }

        if (memoriesState.isSheetOpen) {
            MemoriesBottomSheet(
                uiState = sheetUiState,
                onDismiss = { onShowMemoriesSheet(false) },
                onAddMemory = onAddMemory,
                onEditMemory = onEditMemory,
                onUpdateMemoryDraft = onUpdateMemoryDraft,
                onSaveMemory = onSaveMemory,
                onCancelMemoryEdit = onCancelMemoryEdit,
                onDeleteMemory = onDeleteMemory,
            )
        }

        if (localModelsSheetState.isVisible) {
            LocalModelsBottomSheet(
                uiState = sheetUiState,
                onDismiss = { onShowLocalModelsSheet(false) },
                onNavigateToLocalModelConfigure = onNavigateToLocalModelConfigure,
                onSelectLocalModelAsset = onSelectLocalModelAsset,
                onSelectLocalModelConfig = onSelectLocalModelConfig,
                onDeleteLocalModelAsset = onDeleteLocalModelAsset,
                onDeleteLocalModelConfig = onDeleteLocalModelConfig,
                onConfirmDeletionWithReassignment = onConfirmDeletionWithReassignment,
                onDismissDeletionSafety = onDismissDeletionSafety,
                onDeleteModelPack = onDeleteModelPack,
            )
        }

        if (mediaProvidersSheetState.isVisible) {
            MediaProvidersBottomSheet(
                uiState = sheetUiState,
                onDismiss = { onShowMediaProvidersSheet(false) },
                onNavigateToMediaConfigure = onNavigateToMediaConfigure,
                onStartCreateMediaProviderAsset = onStartCreateMediaProviderAsset,
                onSelectMediaProviderAsset = onSelectMediaProviderAsset,
                onDeleteMediaProviderAsset = onDeleteMediaProviderAsset,
            )
        }

        if (searchEditorsState.isSheetOpen) {
            SearchSkillBottomSheet(
                uiState = sheetUiState,
                onDismiss = { onShowSearchSkillSheet(false) },
                onTabChange = onSearchSkillTabChange,
                onSearchEnabledChange = onSearchEnabledChange,
                onSearchProviderChange = onSearchProviderChange,
                onTavilyApiKeyChange = onTavilyApiKeyChange,
                onClearTavilyApiKey = onClearTavilyApiKey,
                onExaApiKeyChange = onExaApiKeyChange,
                onClearExaApiKey = onClearExaApiKey,
                onUpdateShowSearchProviderSwitchAlert = onUpdateShowSearchProviderSwitchAlert,
                onSaveWebSearch = {
                    onSaveSearchSkillSettings {
                        // Success handled by onDismiss or similar
                    }
                },
                onXSearchEnabledChange = onXSearchEnabledChange,
                onXApiKeyChange = onXApiKeyChange,
                onClearXApiKey = onClearXApiKey,
                onSaveXSearch = onSaveXSearchSettings,
            )
        }

        if (uiState.home.isOssLicensesSheetOpen) {
            OssLicensesBottomSheet(
                onDismiss = { onShowOssLicensesSheet(false) },
            )
        }

        if (uiState.home.isTosSheetOpen) {
            TosBottomSheet(onDismiss = { onShowTosSheet(false) })
        }

        UsageSpendBottomSheet(
            state = usageSpendState,
            onDismiss = { onShowUsageSpendSheet(false) },
            onPeriodChange = onUsageSpendPeriodChange,
        )

        when (val sheet = vaultReauthState) {
            VaultReauthSheetState.Hidden -> Unit
            is VaultReauthSheetState.EnterPassword -> {
                VaultReauthBottomSheet(
                    authState = uiState.home.auth.toVaultAuthUiState(),
                    errorMessage = sheet.errorMessage,
                    isUnlocking = sheet.isUnlocking,
                    showConfirmDialog = false,
                    isReconciling = false,
                    onSubmitVaultPassword = onSubmitVaultReauthPassword,
                    onConfirmAdoptCloud = onConfirmAdoptCloudFromSettings,
                    onCancelReconciliation = onCancelVaultReauth,
                    onDismiss = onCancelVaultReauth,
                )
            }
            is VaultReauthSheetState.ConfirmClobber -> {
                VaultReauthBottomSheet(
                    authState = uiState.home.auth.toVaultAuthUiState(),
                    errorMessage = null,
                    isUnlocking = false,
                    showConfirmDialog = true,
                    isReconciling = sheet.isReconciling,
                    onSubmitVaultPassword = onSubmitVaultReauthPassword,
                    onConfirmAdoptCloud = onConfirmAdoptCloudFromSettings,
                    onCancelReconciliation = onCancelVaultReauth,
                    onDismiss = onCancelVaultReauth,
                )
            }
        }
    }
}


@Suppress("LongParameterList")
private fun SettingsUiState.withSettingsSlices(
    customizationState: CustomizationUiState,
    dataControlsState: DataControlsUiState,
    memoriesState: MemoriesUiState,
    feedbackState: FeedbackUiState,
    usageSpendState: UsageSpendSheetUiState,
    localModelsSheetState: LocalModelsSheetUiState,
    localModelEditorState: LocalModelEditorUiState,
    apiProvidersSheetState: ApiProvidersSheetUiState,
    apiProviderEditorState: ApiProviderEditorUiState,
    searchEditorsState: SearchEditorsUiState,
    ttsProvidersSheetState: TtsProvidersSheetUiState,
    ttsProviderEditorState: TtsProviderEditorUiState,
    liveVoiceProvidersSheetState: LiveVoiceProvidersSheetUiState,
    liveVoiceProviderEditorState: LiveVoiceProviderEditorUiState,
    mediaProvidersSheetState: MediaProvidersSheetUiState,
    mediaProviderEditorState: MediaProviderEditorUiState,
    assignmentsState: ModelAssignmentsUiState,
    deletionState: DeletionFlowUiState,
    vaultReauthState: VaultReauthSheetState,
): SettingsUiState =
    copy(
        customization = customizationState,
        dataControls = dataControlsState,
        memories = memoriesState,
        feedback = feedbackState,
        usageSpend = usageSpendState,
        localModelsSheet = localModelsSheetState,
        localModelEditor = localModelEditorState,
        apiProvidersSheet = apiProvidersSheetState,
        apiProviderEditor = apiProviderEditorState,
        searchSkillEditor = searchEditorsState.searchSkill,
        xSearchEditor = searchEditorsState.xSearch,
        ttsProvidersSheet = ttsProvidersSheetState,
        ttsProviderEditor = ttsProviderEditorState,
        liveVoiceProvidersSheet = liveVoiceProvidersSheetState,
        liveVoiceProviderEditor = liveVoiceProviderEditorState,
        mediaProvidersSheet = mediaProvidersSheetState,
        mediaProviderEditor = mediaProviderEditorState,
        assignments = assignmentsState,
        deletion = deletionState,
        vaultReauthSheet = vaultReauthState,
        home =
            home.copy(
                isLocalModelsSheetOpen = localModelsSheetState.isVisible,
                isApiProvidersSheetOpen = apiProvidersSheetState.isVisible,
                isDataControlsSheetOpen = dataControlsState.isSheetOpen,
                isMemoriesSheetOpen = memoriesState.isSheetOpen,
                isFeedbackSheetOpen = feedbackState.isSheetOpen,
                isUsageSpendSheetOpen = usageSpendState.isVisible,
                isTtsProvidersSheetOpen = ttsProvidersSheetState.isVisible,
                isLiveVoiceProvidersSheetOpen = liveVoiceProvidersSheetState.isVisible,
                isMediaProvidersSheetOpen = mediaProvidersSheetState.isVisible,
                isSearchSkillSheetOpen = searchEditorsState.isSheetOpen,
                searchSkillTabIndex = searchEditorsState.tabIndex,
            ),
    )

private fun AuthStateUi.toVaultAuthUiState(): VaultAuthUiState =
    when (this) {
        is AuthStateUi.Authenticated ->
            VaultAuthUiState.Authenticated(
                VaultUserUiState(
                    uid = user.uid,
                    displayName = user.displayName,
                    email = user.email,
                    photoUrl = user.photoUrl,
                ),
            )
        AuthStateUi.Unauthenticated -> VaultAuthUiState.Unauthenticated
        AuthStateUi.Loading -> VaultAuthUiState.Loading
        is AuthStateUi.Error -> VaultAuthUiState.Error(message)
    }

/** @deprecated Prefer [EnclaveSectionHeader]; kept for other settings flows still on legacy section headers. */
@Composable
fun SectionHeader(text: String) {
    EnclaveSectionHeader(text = text)
}

@Composable
fun AccountSection(
    authState: AuthStateUi,
    subscription: SubscriptionUiState = SubscriptionUiState.Hidden,
    isReindexing: Boolean,
    reindexProgress: Float,
    onLoginClick: () -> Unit,
    onLogoutClick: () -> Unit,
    onOpenSubscription: () -> Unit = {},
) {
    EnclaveSectionHeader(text = "Account")
    // Same stacking as the other Settings sections: subscription panel and
    // account/sign-in panel keep the shared row gap instead of sitting flush.
    // SubscriptionRow renders nothing when Hidden, so no gap appears then.
    EnclaveSettingsSection {
        SubscriptionRow(
            subscription = subscription,
            onOpenSubscription = onOpenSubscription,
        )
        when (authState) {
            is AuthStateUi.Authenticated -> {
                EnclavePanel {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (authState.user.photoUrl != null) {
                            AsyncImage(
                                model = authState.user.photoUrl,
                                contentDescription = "Profile picture",
                                modifier =
                                    Modifier
                                        .size(40.dp)
                                        .clip(EnclaveThemeAccessor.shapes.pillShape),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = null,
                                modifier = Modifier.size(40.dp),
                                tint = EnclaveThemeAccessor.colors.textMuted,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = authState.user.displayName ?: "User",
                                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            authState.user.email?.let { email ->
                                Text(
                                    text = email,
                                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                                    color = EnclaveThemeAccessor.colors.textMuted,
                                )
                            }
                        }
                        EnclaveIconButton(
                            onClick = onLogoutClick,
                            icon = Icons.Default.Logout,
                            contentDescription = "Logout",
                        )
                    }
                    if (isReindexing) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(
                                text = "Syncing and indexing models...",
                                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                                color = EnclaveThemeAccessor.colors.accent,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                            LinearProgressIndicator(
                                progress = { reindexProgress },
                                modifier = Modifier.fillMaxWidth().height(4.dp),
                                color = EnclaveThemeAccessor.colors.accent,
                                trackColor = EnclaveThemeAccessor.colors.surfaceSunken,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                }
            }
            AuthStateUi.Unauthenticated -> {
                GoogleSignInButton(onClick = onLoginClick)
            }
            AuthStateUi.Loading -> {
                EnclavePanel {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        Text(text = "Loading account...")
                    }
                }
            }
            is AuthStateUi.Error -> {
                EnclavePanel {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Error: ${authState.message}",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        EnclaveIconButton(
                            onClick = onLoginClick,
                            icon = Icons.Default.AccountCircle,
                            contentDescription = "Retry Login",
                        )
                    }
                }
            }
        }
    }
}

/**
 * Subscription row in the account area. Only [SubscriptionUiState.Subscribed] and
 * [SubscriptionUiState.NotSubscribed] render an action; [SubscriptionUiState.Error] shows the
 * status alone and [SubscriptionUiState.Hidden] renders nothing.
 */
@Composable
fun SubscriptionRow(
    subscription: SubscriptionUiState,
    onOpenSubscription: () -> Unit,
) {
    when (subscription) {
        SubscriptionUiState.Hidden -> Unit
        is SubscriptionUiState.Subscribed -> {
            SubscriptionPanel(
                statusText = subscription.expiryLabel ?: "Subscribed",
                actionText = "Manage subscription",
                onOpenSubscription = onOpenSubscription,
            )
        }
        SubscriptionUiState.NotSubscribed -> {
            SubscriptionPanel(
                statusText = "Not subscribed",
                actionText = "Subscribe",
                onOpenSubscription = onOpenSubscription,
            )
        }
        SubscriptionUiState.Error -> {
            SubscriptionPanel(
                statusText = "Could not load subscription status.",
                actionText = null,
                onOpenSubscription = onOpenSubscription,
            )
        }
    }
}

@Composable
private fun SubscriptionPanel(
    statusText: String,
    actionText: String?,
    onOpenSubscription: () -> Unit,
) {
    EnclavePanel {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Enclave subscription",
                    style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = statusText,
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                )
            }
            if (actionText != null) {
                EnclaveTextButton(
                    text = actionText,
                    onClick = onOpenSubscription,
                )
            }
        }
    }
}

@Composable
fun ThemeFamilySelection(
    selectedFamily: ThemeFamilyUi,
    onThemeFamilyChange: (ThemeFamilyUi) -> Unit,
) {
    // Stratum-style full-width segmented control (ENC-430): the family
    // switch recomposes the whole tree from the persisted preference, so
    // no restart is needed when the selection changes.
    EnclaveSegmentedControl(
        options = listOf("Shippopotamus Material", "Neo-Brutalist"),
        selectedIndex =
            when (selectedFamily) {
                ThemeFamilyUi.Tonal -> 0
                ThemeFamilyUi.NeoBrutalist -> 1
            },
        onOptionSelected = { index ->
            onThemeFamilyChange(
                if (index == 0) ThemeFamilyUi.Tonal else ThemeFamilyUi.NeoBrutalist,
            )
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun ThemeSelection(
    selectedTheme: AppThemeUi,
    onThemeChange: (AppThemeUi) -> Unit,
) {
    // Appearance per UI_DESIGN_SPEC SS1.4: System / Light / Dark only. A
    // persisted legacy DYNAMIC value selects no segment (-1) until the
    // user picks one of the three spec modes.
    EnclaveSegmentedControl(
        options = listOf("System", "Light", "Dark"),
        selectedIndex =
            when (selectedTheme) {
                AppThemeUi.SYSTEM -> 0
                AppThemeUi.LIGHT -> 1
                AppThemeUi.DARK -> 2
                AppThemeUi.DYNAMIC -> -1
            },
        onOptionSelected = { index ->
            onThemeChange(
                when (index) {
                    0 -> AppThemeUi.SYSTEM
                    1 -> AppThemeUi.LIGHT
                    else -> AppThemeUi.DARK
                },
            )
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun ThemeOption(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveThemeChip(
        text = text,
        selected = selected,
        onClick = onClick,
        modifier = modifier,
    )
}

// ==================== PREVIEWS ====================

@Preview(showBackground = true, name = "Theme Picker - Tonal Light")
@Composable
fun PreviewThemePickerTonalLight() {
    EnclaveTheme(darkTheme = false, themeFamily = com.browntowndev.enclave.core.ui.theme.EnclaveThemeId.Tonal) {
        ThemeFamilySelection(selectedFamily = ThemeFamilyUi.Tonal, onThemeFamilyChange = {})
    }
}

@Preview(showBackground = true, name = "Theme Picker - Neo Dark")
@Composable
fun PreviewThemePickerNeoDark() {
    EnclaveTheme(darkTheme = true, themeFamily = com.browntowndev.enclave.core.ui.theme.EnclaveThemeId.NeoBrutalist) {
        ThemeFamilySelection(selectedFamily = ThemeFamilyUi.NeoBrutalist, onThemeFamilyChange = {})
    }
}

@Composable
private fun SettingsToolsSection(
    searchSkillEnabled: Boolean,
    xSearchEnabled: Boolean,
    onShowSearchSkillSheet: (Boolean) -> Unit,
    onShowVisionSettingsSheet: (Boolean) -> Unit,
    onNavigateToProfileBuilder: () -> Unit,
    onNavigateToCacConfigure: () -> Unit,
) {
    EnclaveSectionHeader(text = "Tools")
    EnclaveSettingsSection {
        EnclaveNavRow(
            title = "Search Skills",
            subtitle =
                buildString {
                    when {
                        searchSkillEnabled && xSearchEnabled -> append("Web & X Enabled")
                        searchSkillEnabled -> append("Web Enabled")
                        xSearchEnabled -> append("X Enabled")
                        else -> append("Disabled")
                    }
                },
            icon = Icons.Default.Public,
            onClick = { onShowSearchSkillSheet(true) },
        )
        EnclaveNavRow(
            title = "Vision",
            subtitle = ModelTypeUi.VISION.toDomain().description,
            icon = Icons.Default.Visibility,
            onClick = { onShowVisionSettingsSheet(true) },
        )
        EnclaveNavRow(
            title = "Remote Coding",
            subtitle = "Run coding sessions on your CAC daemon",
            icon = Icons.Default.Code,
            onClick = onNavigateToCacConfigure,
        )
        EnclaveNavRow(
            title = "Psychological Profile",
            subtitle = "Build a profile from your AI conversation exports",
            icon = Icons.Default.Psychology,
            onClick = onNavigateToProfileBuilder,
        )
    }
}

@Preview(showBackground = true, name = "Main Settings Screen")
@Composable
fun PreviewSettingsScreen() {
    EnclaveTheme(darkTheme = true) {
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
            onEditMemory = { _ -> },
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
            onSetDefaultModel = { _, _, _, _, _, _ -> },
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
            onSaveSearchSkillSettings = {},
            onXSearchEnabledChange = {},
            onXApiKeyChange = {},
            onClearXApiKey = {},
            onSaveXSearchSettings = {},
            onSelectApiModelAsset = {},
            onSelectApiModelConfig = {},
            onDeleteApiModelAsset = { _, _ -> },
            onDeleteApiModelConfig = { _, _ -> },
            onShowTtsProvidersSheet = {},
            onNavigateToTtsConfigure = {},
            onStartCreateTtsProviderAsset = {},
            onSelectTtsProviderAsset = {},
            onDeleteTtsProviderAsset = {},
            onShowLiveVoiceProvidersSheet = {},
            onNavigateToLiveVoiceConfigure = {},
            onStartCreateLiveVoiceProviderAsset = {},
            onSelectLiveVoiceProviderAsset = {},
            onDeleteLiveVoiceProviderAsset = {},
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
