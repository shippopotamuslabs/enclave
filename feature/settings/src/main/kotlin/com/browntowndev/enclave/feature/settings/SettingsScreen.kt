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
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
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
    onConfirmDeletionWithReassignment: (String?, String?, String?) -> Unit,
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

        VisionAndByokSheetsSection(
            uiState = uiState,
            onShowVisionSettingsSheet = onShowVisionSettingsSheet,
            onSetDefaultModel = onSetDefaultModel,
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

        TtsAndLiveVoiceSheetsSection(
            uiState = uiState,
            onShowTtsProvidersSheet = onShowTtsProvidersSheet,
            onNavigateToTtsConfigure = onNavigateToTtsConfigure,
            onStartCreateTtsProviderAsset = onStartCreateTtsProviderAsset,
            onSelectTtsProviderAsset = onSelectTtsProviderAsset,
            onDeleteTtsProviderAsset = onDeleteTtsProviderAsset,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VisionAndByokSheetsSection(
    uiState: SettingsUiState,
    onShowVisionSettingsSheet: (Boolean) -> Unit,
    onSetDefaultModel: (
        ModelTypeUi,
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit,
    onShowByokSheet: (Boolean) -> Unit,
    onNavigateToByokConfigure: () -> Unit,
    onStartCreateApiModelAsset: () -> Unit,
    onSelectApiModelAsset: (ApiModelAssetUi?) -> Unit,
    onSelectApiModelConfig: (ApiModelConfigUi?) -> Unit,
    onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    onDeleteApiModelConfig: (String, () -> Unit) -> Unit,
    onDeleteVaultCredential: (String, String, () -> Unit) -> Unit,
    onConfirmDeletionWithReassignment: (String?, String?, String?) -> Unit,
    onDismissDeletionSafety: () -> Unit,
) {
    if (uiState.home.isVisionSettingsSheetOpen) {
        VisionSettingsBottomSheet(
            uiState = uiState,
            onDismiss = { onShowVisionSettingsSheet(false) },
            onSetDefaultModel = onSetDefaultModel,
        )
    }

    if (uiState.home.isApiProvidersSheetOpen) {
        ByokBottomSheet(
            uiState = uiState,
            onDismiss = { onShowByokSheet(false) },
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
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TtsAndLiveVoiceSheetsSection(
    uiState: SettingsUiState,
    onShowTtsProvidersSheet: (Boolean) -> Unit,
    onNavigateToTtsConfigure: () -> Unit,
    onStartCreateTtsProviderAsset: () -> Unit,
    onSelectTtsProviderAsset: (TtsProviderAssetUi?) -> Unit,
    onDeleteTtsProviderAsset: (String) -> Unit,
    onShowLiveVoiceProvidersSheet: (Boolean) -> Unit,
    onNavigateToLiveVoiceConfigure: () -> Unit,
    onStartCreateLiveVoiceProviderAsset: () -> Unit,
    onSelectLiveVoiceProviderAsset: (LiveVoiceProviderAssetUi?) -> Unit,
    onDeleteLiveVoiceProviderAsset: (String) -> Unit,
) {
    if (uiState.home.isTtsProvidersSheetOpen) {
        TtsProvidersBottomSheet(
            uiState = uiState,
            onDismiss = { onShowTtsProvidersSheet(false) },
            onNavigateToTtsConfigure = onNavigateToTtsConfigure,
            onStartCreateTtsProviderAsset = onStartCreateTtsProviderAsset,
            onSelectTtsProviderAsset = onSelectTtsProviderAsset,
            onDeleteTtsProviderAsset = onDeleteTtsProviderAsset,
        )
    }

    if (uiState.home.isLiveVoiceProvidersSheetOpen) {
        LiveVoiceProvidersBottomSheet(
            uiState = uiState,
            onDismiss = { onShowLiveVoiceProvidersSheet(false) },
            onNavigateToLiveVoiceConfigure = onNavigateToLiveVoiceConfigure,
            onStartCreateLiveVoiceProviderAsset = onStartCreateLiveVoiceProviderAsset,
            onSelectLiveVoiceProviderAsset = onSelectLiveVoiceProviderAsset,
            onDeleteLiveVoiceProviderAsset = onDeleteLiveVoiceProviderAsset,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DataControlsSheetSection(
    uiState: SettingsUiState,
    actions: DataControlsActions,
) {
    if (uiState.home.isDataControlsSheetOpen) {
        DataControlsBottomSheet(
            uiState = uiState,
            actions = actions,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MemoriesSheetSection(
    uiState: SettingsUiState,
    onShowMemoriesSheet: (Boolean) -> Unit,
    onAddMemory: () -> Unit,
    onEditMemory: (StoredMemory) -> Unit,
    onUpdateMemoryDraft: (String, MemoryCategoryUi) -> Unit,
    onSaveMemory: () -> Unit,
    onCancelMemoryEdit: () -> Unit,
    onDeleteMemory: (String) -> Unit,
) {
    if (uiState.home.isMemoriesSheetOpen) {
        MemoriesBottomSheet(
            uiState = uiState,
            onDismiss = { onShowMemoriesSheet(false) },
            onAddMemory = onAddMemory,
            onEditMemory = onEditMemory,
            onUpdateMemoryDraft = onUpdateMemoryDraft,
            onSaveMemory = onSaveMemory,
            onCancelMemoryEdit = onCancelMemoryEdit,
            onDeleteMemory = onDeleteMemory,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalModelsSheetSection(
    uiState: SettingsUiState,
    onShowLocalModelsSheet: (Boolean) -> Unit,
    onNavigateToLocalModelConfigure: () -> Unit,
    onSelectLocalModelAsset: (LocalModelAssetUi?) -> Unit,
    onSelectLocalModelConfig: (LocalModelConfigUi?) -> Unit,
    onDeleteLocalModelAsset: (String) -> Unit,
    onDeleteLocalModelConfig: (String) -> Unit,
    onConfirmDeletionWithReassignment: (String?, String?, String?) -> Unit,
    onDismissDeletionSafety: () -> Unit,
    onDeleteModelPack: (String) -> Unit,
) {
    if (uiState.home.isLocalModelsSheetOpen) {
        LocalModelsSheetRoute(
            uiState = uiState,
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaProvidersSheetSection(
    uiState: SettingsUiState,
    onShowMediaProvidersSheet: (Boolean) -> Unit,
    onNavigateToMediaConfigure: () -> Unit,
    onStartCreateMediaProviderAsset: () -> Unit,
    onSelectMediaProviderAsset: (MediaProviderAssetUi?) -> Unit,
    onDeleteMediaProviderAsset: (String) -> Unit,
) {
    if (uiState.home.isMediaProvidersSheetOpen) {
        MediaProvidersBottomSheet(
            uiState = uiState,
            onDismiss = { onShowMediaProvidersSheet(false) },
            onNavigateToMediaConfigure = onNavigateToMediaConfigure,
            onStartCreateMediaProviderAsset = onStartCreateMediaProviderAsset,
            onSelectMediaProviderAsset = onSelectMediaProviderAsset,
            onDeleteMediaProviderAsset = onDeleteMediaProviderAsset,
        )
    }
}

private data class SearchSkillSheetActions(
    val onSearchSkillTabChange: (Int) -> Unit,
    val onSearchEnabledChange: (Boolean) -> Unit,
    val onSearchProviderChange: (SearchProviderUi) -> Unit,
    val onTavilyApiKeyChange: (String) -> Unit,
    val onClearTavilyApiKey: () -> Unit,
    val onExaApiKeyChange: (String) -> Unit,
    val onClearExaApiKey: () -> Unit,
    val onUpdateShowSearchProviderSwitchAlert: (Boolean) -> Unit,
    val onSaveSearchSkillSettings: (onSuccess: () -> Unit) -> Unit,
    val onXSearchEnabledChange: (Boolean) -> Unit,
    val onXApiKeyChange: (String) -> Unit,
    val onClearXApiKey: () -> Unit,
    val onSaveXSearchSettings: (onSuccess: () -> Unit) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchSkillSheetSection(
    uiState: SettingsUiState,
    onShowSearchSkillSheet: (Boolean) -> Unit,
    actions: SearchSkillSheetActions,
) {
    if (uiState.home.isSearchSkillSheetOpen) {
        SearchSkillBottomSheet(
            uiState = uiState,
            onDismiss = { onShowSearchSkillSheet(false) },
            onTabChange = actions.onSearchSkillTabChange,
            onSearchEnabledChange = actions.onSearchEnabledChange,
            onSearchProviderChange = actions.onSearchProviderChange,
            onTavilyApiKeyChange = actions.onTavilyApiKeyChange,
            onClearTavilyApiKey = actions.onClearTavilyApiKey,
            onExaApiKeyChange = actions.onExaApiKeyChange,
            onClearExaApiKey = actions.onClearExaApiKey,
            onUpdateShowSearchProviderSwitchAlert = actions.onUpdateShowSearchProviderSwitchAlert,
            onSaveWebSearch = {
                actions.onSaveSearchSkillSettings {
                    // Success handled by onDismiss or similar
                }
            },
            onXSearchEnabledChange = actions.onXSearchEnabledChange,
            onXApiKeyChange = actions.onXApiKeyChange,
            onClearXApiKey = actions.onClearXApiKey,
            onSaveXSearch = actions.onSaveXSearchSettings,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InfoSheetsSection(
    uiState: SettingsUiState,
    onShowOssLicensesSheet: (Boolean) -> Unit,
    onShowTosSheet: (Boolean) -> Unit,
    onShowUsageSpendSheet: (Boolean) -> Unit,
    onUsageSpendPeriodChange: (UsagePeriodUi) -> Unit,
) {
    if (uiState.home.isOssLicensesSheetOpen) {
        OssLicensesBottomSheet(
            onDismiss = { onShowOssLicensesSheet(false) },
        )
    }

    if (uiState.home.isTosSheetOpen) {
        TosBottomSheet(onDismiss = { onShowTosSheet(false) })
    }

    UsageSpendBottomSheet(
        state = uiState.usageSpend,
        onDismiss = { onShowUsageSpendSheet(false) },
        onPeriodChange = onUsageSpendPeriodChange,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VaultReauthSheetSection(
    uiState: SettingsUiState,
    onSubmitVaultReauthPassword: (String) -> Unit,
    onConfirmAdoptCloudFromSettings: () -> Unit,
    onCancelVaultReauth: () -> Unit,
) {
    when (val sheet = uiState.vaultReauthSheet) {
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

@Composable
private fun SettingsToolsSection(
    searchSkillEnabled: Boolean,
    xSearchEnabled: Boolean,
    onShowSearchSkillSheet: (Boolean) -> Unit,
    onShowVisionSettingsSheet: (Boolean) -> Unit,
    onNavigateToProfileBuilder: () -> Unit,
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
