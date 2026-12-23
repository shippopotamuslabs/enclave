package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSettingsSection
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList")
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onCloseClick: () -> Unit,
    onNavigateToProfileBuilder: () -> Unit = {},
    onLoginClick: () -> Unit,
    onLogoutClick: () -> Unit,
    onOpenSubscription: () -> Unit = {},
    onThemeChange: (AppThemeUi) -> Unit,
    onThemeFamilyChange: (ThemeFamilyUi) -> Unit = {},
    onHapticResponseChange: (Boolean) -> Unit,
    onBackgroundInferenceChange: (Boolean) -> Unit,
    onTranscriptionModeChange: (TranscriptionModeUi) -> Unit = {},
    onDictationStyleChange: (DictationStyleUi) -> Unit = {},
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
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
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
    onDeleteVaultCredential: (String, String, () -> Unit) -> Unit = { _, _, _ -> },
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
    onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit,
    onDismissDeletionSafety: () -> Unit,
    onDeleteModelPack: (String) -> Unit = {},
    onSubmitVaultReauthPassword: (String) -> Unit = {},
    onConfirmAdoptCloudFromSettings: () -> Unit = {},
    onCancelVaultReauth: () -> Unit = {},
    onRetrySyncClick: () -> Unit = {},
    onNavigateToConnectors: () -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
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
                    syncIndexingStatus = uiState.home.syncIndexingStatus,
                    onLoginClick = onLoginClick,
                    onLogoutClick = onLogoutClick,
                    onRetrySyncClick = onRetrySyncClick,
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
                EnclaveSectionHeader(text = "Dictation")
                DictationSettingsSection(
                    transcriptionMode = uiState.home.transcriptionMode,
                    dictationStyle = uiState.home.dictationStyle,
                    isSignedIn = uiState.home.auth is AuthStateUi.Authenticated,
                    onTranscriptionModeChange = onTranscriptionModeChange,
                    onDictationStyleChange = onDictationStyleChange,
                )
            }

            item {
                EnclaveSectionHeader(text = "Connectors")
                EnclaveSettingsSection {
                    EnclaveNavRow(
                        title = "Connectors",
                        subtitle = "Connect and manage external accounts",
                        icon = Icons.Default.Extension,
                        onClick = onNavigateToConnectors,
                        modifier = Modifier.testTag("connectors_row"),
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
                    searchSkillEnabled = uiState.searchSkillEditor.enabled,
                    xSearchEnabled = uiState.xSearchEditor.enabled,
                    onShowSearchSkillSheet = onShowSearchSkillSheet,
                    onShowVisionSettingsSheet = onShowVisionSettingsSheet,
                    onNavigateToProfileBuilder = onNavigateToProfileBuilder,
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

        VisionSheetSection(
            uiState = uiState,
            onShowVisionSettingsSheet = onShowVisionSettingsSheet,
            onSetDefaultModel = onSetDefaultModel,
        )

        ByokSheetSection(
            uiState = uiState,
            onShowByokSheet = onShowByokSheet,
            onNavigateToByokConfigure = onNavigateToByokConfigure,
            onStartCreateApiModelAsset = onStartCreateApiModelAsset,
            onSelectApiModelAsset = onSelectApiModelAsset,
            onSelectApiModelConfig = onSelectApiModelConfig,
            onDeleteApiModelAsset = onDeleteApiModelAsset,
            onDeleteApiModelConfig = onDeleteApiModelConfig,
            onDeleteVaultCredential = onDeleteVaultCredential,
            onConfirmDeletionWithReassignment = onConfirmDeletionWithReassignment,
            onDismissDeletionSafety = onDismissDeletionSafety,
        )

        TtsSheetSection(
            uiState = uiState,
            onShowTtsProvidersSheet = onShowTtsProvidersSheet,
            onNavigateToTtsConfigure = onNavigateToTtsConfigure,
            onStartCreateTtsProviderAsset = onStartCreateTtsProviderAsset,
            onSelectTtsProviderAsset = onSelectTtsProviderAsset,
            onDeleteTtsProviderAsset = onDeleteTtsProviderAsset,
        )

        LiveVoiceSheetSection(
            uiState = uiState,
            onShowLiveVoiceProvidersSheet = onShowLiveVoiceProvidersSheet,
            onNavigateToLiveVoiceConfigure = onNavigateToLiveVoiceConfigure,
            onStartCreateLiveVoiceProviderAsset = onStartCreateLiveVoiceProviderAsset,
            onSelectLiveVoiceProviderAsset = onSelectLiveVoiceProviderAsset,
            onDeleteLiveVoiceProviderAsset = onDeleteLiveVoiceProviderAsset,
        )

        DataControlsSheetSection(
            uiState = uiState,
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

        MemoriesSheetSection(
            uiState = uiState,
            onShowMemoriesSheet = onShowMemoriesSheet,
            onAddMemory = onAddMemory,
            onEditMemory = onEditMemory,
            onUpdateMemoryDraft = onUpdateMemoryDraft,
            onSaveMemory = onSaveMemory,
            onCancelMemoryEdit = onCancelMemoryEdit,
            onDeleteMemory = onDeleteMemory,
        )

        LocalModelsSheetSection(
            uiState = uiState,
            onShowLocalModelsSheet = onShowLocalModelsSheet,
            onNavigateToLocalModelConfigure = onNavigateToLocalModelConfigure,
            onSelectLocalModelAsset = onSelectLocalModelAsset,
            onSelectLocalModelConfig = onSelectLocalModelConfig,
            onDeleteLocalModelAsset = onDeleteLocalModelAsset,
            onDeleteLocalModelConfig = onDeleteLocalModelConfig,
            onConfirmDeletionWithReassignment = onConfirmDeletionWithReassignment,
            onDismissDeletionSafety = onDismissDeletionSafety,
            onDeleteModelPack = onDeleteModelPack,
        )

        MediaProvidersSheetSection(
            uiState = uiState,
            onShowMediaProvidersSheet = onShowMediaProvidersSheet,
            onNavigateToMediaConfigure = onNavigateToMediaConfigure,
            onStartCreateMediaProviderAsset = onStartCreateMediaProviderAsset,
            onSelectMediaProviderAsset = onSelectMediaProviderAsset,
            onDeleteMediaProviderAsset = onDeleteMediaProviderAsset,
        )

        SearchSkillSheetSection(
            uiState = uiState,
            onShowSearchSkillSheet = onShowSearchSkillSheet,
            actions =
                SearchSkillSheetActions(
                    onSearchSkillTabChange = onSearchSkillTabChange,
                    onSearchEnabledChange = onSearchEnabledChange,
                    onSearchProviderChange = onSearchProviderChange,
                    onTavilyApiKeyChange = onTavilyApiKeyChange,
                    onClearTavilyApiKey = onClearTavilyApiKey,
                    onExaApiKeyChange = onExaApiKeyChange,
                    onClearExaApiKey = onClearExaApiKey,
                    onUpdateShowSearchProviderSwitchAlert = onUpdateShowSearchProviderSwitchAlert,
                    onSaveSearchSkillSettings = onSaveSearchSkillSettings,
                    onXSearchEnabledChange = onXSearchEnabledChange,
                    onXApiKeyChange = onXApiKeyChange,
                    onClearXApiKey = onClearXApiKey,
                    onSaveXSearchSettings = onSaveXSearchSettings,
                ),
        )

        InfoSheetsSection(
            uiState = uiState,
            onShowOssLicensesSheet = onShowOssLicensesSheet,
            onShowTosSheet = onShowTosSheet,
            onShowUsageSpendSheet = onShowUsageSpendSheet,
            onUsageSpendPeriodChange = onUsageSpendPeriodChange,
        )

        VaultReauthSheetSection(
            uiState = uiState,
            onSubmitVaultReauthPassword = onSubmitVaultReauthPassword,
            onConfirmAdoptCloudFromSettings = onConfirmAdoptCloudFromSettings,
            onCancelVaultReauth = onCancelVaultReauth,
        )
    }
}

