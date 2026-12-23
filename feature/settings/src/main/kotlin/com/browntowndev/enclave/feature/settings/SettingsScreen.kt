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
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.ui.unit.Dp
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
    val accountCallbacks = SettingsAccountCallbacks(onLoginClick, onLogoutClick, onRetrySyncClick, onOpenSubscription)
    val appearanceCallbacks = SettingsAppearanceCallbacks(onThemeFamilyChange, onThemeChange)
    val experienceCallbacks = SettingsExperienceCallbacks(onHapticResponseChange, onBackgroundInferenceChange)
    val dictationCallbacks = SettingsDictationCallbacks(onTranscriptionModeChange, onDictationStyleChange)
    val modelsCallbacks = SettingsModelsCallbacks(
        onNavigateToModelConfigure, onShowLocalModelsSheet, onShowByokSheet,
        onShowTtsProvidersSheet, onShowLiveVoiceProvidersSheet, onShowMediaProvidersSheet, onNavigateToConnectors)
    val toolsCallbacks = SettingsToolsCallbacks(onShowSearchSkillSheet, onShowVisionSettingsSheet, onNavigateToProfileBuilder)
    val privacyCallbacks = SettingsPrivacyCallbacks(onShowUsageSpendSheet, onShowMemoriesSheet, onShowDataControlsSheet)
    val aboutCallbacks = SettingsAboutCallbacks(onShowTosSheet, onShowFeedbackSheet, onShowOssLicensesSheet)
    val visionCallbacks = SettingsVisionCallbacks(onShowVisionSettingsSheet, onSetDefaultModel)
    val byokCallbacks = SettingsByokCallbacks(onShowByokSheet, onNavigateToByokConfigure,
        onStartCreateApiModelAsset, onSelectApiModelAsset,
        onSelectApiModelConfig, onDeleteApiModelAsset, onDeleteApiModelConfig, onDeleteVaultCredential,
        onConfirmDeletionWithReassignment, onDismissDeletionSafety)
    val providerCallbacks = SettingsProviderCallbacks(onShowTtsProvidersSheet, onNavigateToTtsConfigure,
        onStartCreateTtsProviderAsset, onSelectTtsProviderAsset,
        onDeleteTtsProviderAsset, onShowLiveVoiceProvidersSheet, onNavigateToLiveVoiceConfigure,
        onStartCreateLiveVoiceProviderAsset, onSelectLiveVoiceProviderAsset, onDeleteLiveVoiceProviderAsset,
        onShowMediaProvidersSheet, onNavigateToMediaConfigure, onStartCreateMediaProviderAsset,
        onSelectMediaProviderAsset, onDeleteMediaProviderAsset)
    val localModelsCallbacks = SettingsLocalModelsCallbacks(onShowLocalModelsSheet, onNavigateToLocalModelConfigure,
        onSelectLocalModelAsset, onSelectLocalModelConfig,
        onDeleteLocalModelAsset, onDeleteLocalModelConfig, onConfirmDeletionWithReassignment, onDismissDeletionSafety,
        onDeleteModelPack)
    val dataControlsActions = DataControlsActions(
        onDismiss = { onShowDataControlsSheet(false) }, onAutomaticErrorTrackingChange = onAutomaticErrorTrackingChange,
        onRequestDeleteAllChats = onRequestDeleteAllChats, onConfirmDeleteAllChats = onConfirmDeleteAllChats,
        onRequestDeleteAllMedia = onRequestDeleteAllMedia, onConfirmDeleteAllMedia = onConfirmDeleteAllMedia,
        onRequestDeleteAllMemories = onRequestDeleteAllMemories, onConfirmDeleteAllMemories = onConfirmDeleteAllMemories,
        onRequestDeleteAllArtifacts = onRequestDeleteAllArtifacts, onConfirmDeleteAllArtifacts = onConfirmDeleteAllArtifacts,
        onRequestDeleteAccount = onRequestDeleteAccount, onConfirmDeleteAccount = onConfirmDeleteAccount,
        onDismissConfirmation = onDismissDataControlsConfirmation)
    val memoriesCallbacks = SettingsMemoriesCallbacks(
        onShowMemoriesSheet, onAddMemory, onEditMemory, onUpdateMemoryDraft, onSaveMemory, onCancelMemoryEdit, onDeleteMemory)
    val searchSkillActions = SearchSkillSheetActions(onSearchSkillTabChange, onSearchEnabledChange,
        onSearchProviderChange, onTavilyApiKeyChange, onClearTavilyApiKey,
        onExaApiKeyChange, onClearExaApiKey, onUpdateShowSearchProviderSwitchAlert, onSaveSearchSkillSettings,
        onXSearchEnabledChange, onXApiKeyChange, onClearXApiKey, onSaveXSearchSettings)
    val infoCallbacks = SettingsInfoCallbacks(
        onShowOssLicensesSheet, onShowTosSheet, onShowUsageSpendSheet, onUsageSpendPeriodChange,
        onSubmitVaultReauthPassword, onConfirmAdoptCloudFromSettings, onCancelVaultReauth)
    SettingsScaffoldHost(
        uiState = uiState, snackbarHostState = snackbarHostState, onCloseClick = onCloseClick,
        listHolders = SettingsListHolders(
            accountCallbacks, appearanceCallbacks, experienceCallbacks, dictationCallbacks,
            modelsCallbacks, toolsCallbacks, privacyCallbacks, aboutCallbacks),
        sheetHolders = SettingsSheetHolders(
            visionCallbacks, byokCallbacks, providerCallbacks, localModelsCallbacks,
            dataControlsActions, memoriesCallbacks, searchSkillActions, infoCallbacks),
    )
}

private class SettingsListHolders(
    val account: SettingsAccountCallbacks,
    val appearance: SettingsAppearanceCallbacks,
    val experience: SettingsExperienceCallbacks,
    val dictation: SettingsDictationCallbacks,
    val models: SettingsModelsCallbacks,
    val tools: SettingsToolsCallbacks,
    val privacy: SettingsPrivacyCallbacks,
    val about: SettingsAboutCallbacks,
)

private class SettingsSheetHolders(
    val vision: SettingsVisionCallbacks,
    val byok: SettingsByokCallbacks,
    val providers: SettingsProviderCallbacks,
    val localModels: SettingsLocalModelsCallbacks,
    val dataControls: DataControlsActions,
    val memories: SettingsMemoriesCallbacks,
    val searchSkill: SearchSkillSheetActions,
    val info: SettingsInfoCallbacks,
)

// Glass-host route (ENC-430, ENC-421/425 seam): with an EnclaveGlassHost
// above and the Tonal family, the content column is the haze source and
// this top bar glazes over the list scrolling beneath it; without a host
// or under Neo the bar renders solid in-flow (chrome.top = 0 there).
@Composable
private fun SettingsScaffoldHost(
    uiState: SettingsUiState,
    snackbarHostState: SnackbarHostState,
    onCloseClick: () -> Unit,
    listHolders: SettingsListHolders,
    sheetHolders: SettingsSheetHolders,
) {
    EnclaveTabScaffold(
        snackbarHostState = snackbarHostState,
        horizontalPadding = EnclaveThemeAccessor.screenHorizontalPadding,
        overlayTopBar = true,
        topBar = { SettingsTopBar(onCloseClick) },
    ) { chrome ->
        SettingsContentList(uiState = uiState, topPadding = chrome.top, holders = listHolders)
        SettingsProviderSheetsHost(uiState = uiState, holders = sheetHolders)
        SettingsInfoSheetsHost(
            uiState = uiState, holders = sheetHolders,
            showSearchSkillSheet = listHolders.tools.onShowSearchSkillSheet,
        )
    }
}

@Composable
private fun SettingsTopBar(onCloseClick: () -> Unit) {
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
}

private class SettingsAccountCallbacks(
    val onLoginClick: () -> Unit,
    val onLogoutClick: () -> Unit,
    val onRetrySyncClick: () -> Unit,
    val onOpenSubscription: () -> Unit,
)

private class SettingsAppearanceCallbacks(
    val onThemeFamilyChange: (ThemeFamilyUi) -> Unit,
    val onThemeChange: (AppThemeUi) -> Unit,
)

private class SettingsExperienceCallbacks(
    val onHapticResponseChange: (Boolean) -> Unit,
    val onBackgroundInferenceChange: (Boolean) -> Unit,
)

private class SettingsDictationCallbacks(
    val onTranscriptionModeChange: (TranscriptionModeUi) -> Unit,
    val onDictationStyleChange: (DictationStyleUi) -> Unit,
)

private class SettingsModelsCallbacks(
    val onNavigateToModelConfigure: (ModelTypeUi) -> Unit,
    val onShowLocalModelsSheet: (Boolean) -> Unit,
    val onShowByokSheet: (Boolean) -> Unit,
    val onShowTtsProvidersSheet: (Boolean) -> Unit,
    val onShowLiveVoiceProvidersSheet: (Boolean) -> Unit,
    val onShowMediaProvidersSheet: (Boolean) -> Unit,
    val onNavigateToConnectors: () -> Unit,
)

private class SettingsToolsCallbacks(
    val onShowSearchSkillSheet: (Boolean) -> Unit,
    val onShowVisionSettingsSheet: (Boolean) -> Unit,
    val onNavigateToProfileBuilder: () -> Unit,
)

private class SettingsPrivacyCallbacks(
    val onShowUsageSpendSheet: (Boolean) -> Unit,
    val onShowMemoriesSheet: (Boolean) -> Unit,
    val onShowDataControlsSheet: (Boolean) -> Unit,
)

private class SettingsAboutCallbacks(
    val onShowTosSheet: (Boolean) -> Unit,
    val onShowFeedbackSheet: (Boolean) -> Unit,
    val onShowOssLicensesSheet: (Boolean) -> Unit,
)

private class SettingsVisionCallbacks(
    val onShowVisionSettingsSheet: (Boolean) -> Unit,
    val onSetDefaultModel: (
        ModelTypeUi,
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit,
)

private class SettingsByokCallbacks(
    val onShowByokSheet: (Boolean) -> Unit,
    val onNavigateToByokConfigure: () -> Unit,
    val onStartCreateApiModelAsset: () -> Unit,
    val onSelectApiModelAsset: (ApiModelAssetUi?) -> Unit,
    val onSelectApiModelConfig: (ApiModelConfigUi?) -> Unit,
    val onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    val onDeleteApiModelConfig: (String, () -> Unit) -> Unit,
    val onDeleteVaultCredential: (String, String, () -> Unit) -> Unit,
    val onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit,
    val onDismissDeletionSafety: () -> Unit,
)

private class SettingsProviderCallbacks(
    val onShowTtsProvidersSheet: (Boolean) -> Unit,
    val onNavigateToTtsConfigure: () -> Unit,
    val onStartCreateTtsProviderAsset: () -> Unit,
    val onSelectTtsProviderAsset: (TtsProviderAssetUi?) -> Unit,
    val onDeleteTtsProviderAsset: (String) -> Unit,
    val onShowLiveVoiceProvidersSheet: (Boolean) -> Unit,
    val onNavigateToLiveVoiceConfigure: () -> Unit,
    val onStartCreateLiveVoiceProviderAsset: () -> Unit,
    val onSelectLiveVoiceProviderAsset: (LiveVoiceProviderAssetUi?) -> Unit,
    val onDeleteLiveVoiceProviderAsset: (String) -> Unit,
    val onShowMediaProvidersSheet: (Boolean) -> Unit,
    val onNavigateToMediaConfigure: () -> Unit,
    val onStartCreateMediaProviderAsset: () -> Unit,
    val onSelectMediaProviderAsset: (MediaProviderAssetUi?) -> Unit,
    val onDeleteMediaProviderAsset: (String) -> Unit,
)

private class SettingsLocalModelsCallbacks(
    val onShowLocalModelsSheet: (Boolean) -> Unit,
    val onNavigateToLocalModelConfigure: () -> Unit,
    val onSelectLocalModelAsset: (LocalModelAssetUi?) -> Unit,
    val onSelectLocalModelConfig: (LocalModelConfigUi?) -> Unit,
    val onDeleteLocalModelAsset: (String) -> Unit,
    val onDeleteLocalModelConfig: (String) -> Unit,
    val onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit,
    val onDismissDeletionSafety: () -> Unit,
    val onDeleteModelPack: (String) -> Unit,
)

private class SettingsMemoriesCallbacks(
    val onShowMemoriesSheet: (Boolean) -> Unit,
    val onAddMemory: () -> Unit,
    val onEditMemory: (StoredMemory) -> Unit,
    val onUpdateMemoryDraft: (String, MemoryCategoryUi) -> Unit,
    val onSaveMemory: () -> Unit,
    val onCancelMemoryEdit: () -> Unit,
    val onDeleteMemory: (String) -> Unit,
)

private class SettingsInfoCallbacks(
    val onShowOssLicensesSheet: (Boolean) -> Unit,
    val onShowTosSheet: (Boolean) -> Unit,
    val onShowUsageSpendSheet: (Boolean) -> Unit,
    val onUsageSpendPeriodChange: (UsagePeriodUi) -> Unit,
    val onSubmitVaultReauthPassword: (String) -> Unit,
    val onConfirmAdoptCloudFromSettings: () -> Unit,
    val onCancelVaultReauth: () -> Unit,
)

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.SettingsContentList(
    uiState: SettingsUiState,
    topPadding: Dp,
    holders: SettingsListHolders,
) {
    val navigationBarsBottom =
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        modifier =
            Modifier
                .weight(1f)
                .fillMaxWidth(),
        contentPadding = PaddingValues(top = topPadding, bottom = navigationBarsBottom),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        settingsAccountItem(uiState = uiState, account = holders.account)
        settingsAppearanceItem(uiState = uiState, appearance = holders.appearance)
        settingsExperienceItem(uiState = uiState, experience = holders.experience)
        settingsDictationItem(uiState = uiState, dictation = holders.dictation)
        settingsConnectorsItem(models = holders.models)
        settingsModelsItem(models = holders.models)
        settingsToolsItem(uiState = uiState, tools = holders.tools)
        settingsPrivacyItem(privacy = holders.privacy)
        settingsAboutItem(about = holders.about)
    }
}

private fun LazyListScope.settingsAccountItem(
    uiState: SettingsUiState,
    account: SettingsAccountCallbacks,
) {
    item {
        AccountSection(
            authState = uiState.home.auth,
            subscription = uiState.home.subscription,
            syncIndexingStatus = uiState.home.syncIndexingStatus,
            onLoginClick = account.onLoginClick,
            onLogoutClick = account.onLogoutClick,
            onRetrySyncClick = account.onRetrySyncClick,
            onOpenSubscription = account.onOpenSubscription,
        )
    }
}

private fun LazyListScope.settingsAppearanceItem(
    uiState: SettingsUiState,
    appearance: SettingsAppearanceCallbacks,
) {
    item {
        EnclaveSectionHeader(text = "Appearance")
        ThemeFamilySelection(
            selectedFamily = uiState.home.themeFamily,
            onThemeFamilyChange = appearance.onThemeFamilyChange,
        )
        Spacer(modifier = Modifier.height(8.dp))
        ThemeSelection(
            selectedTheme = uiState.home.theme,
            onThemeChange = appearance.onThemeChange,
        )
    }
}

private fun LazyListScope.settingsExperienceItem(
    uiState: SettingsUiState,
    experience: SettingsExperienceCallbacks,
) {
    item {
        EnclaveSectionHeader(text = "Experience")
        EnclaveSettingsSection {
            EnclaveToggleRow(
                title = "Haptic Response",
                icon = Icons.Default.Vibration,
                checked = uiState.home.hapticResponse,
                onCheckedChange = experience.onHapticResponseChange,
            )
            EnclaveToggleRow(
                title = "Background Inference",
                subtitle = "Allow chat generation to continue when the app is in the background",
                icon = Icons.Default.Cloud,
                checked = uiState.home.backgroundInferenceEnabled,
                onCheckedChange = experience.onBackgroundInferenceChange,
            )
        }
    }
}

private fun LazyListScope.settingsDictationItem(
    uiState: SettingsUiState,
    dictation: SettingsDictationCallbacks,
) {
    item {
        EnclaveSectionHeader(text = "Dictation")
        DictationSettingsSection(
            transcriptionMode = uiState.home.transcriptionMode,
            dictationStyle = uiState.home.dictationStyle,
            isSignedIn = uiState.home.auth is AuthStateUi.Authenticated,
            onTranscriptionModeChange = dictation.onTranscriptionModeChange,
            onDictationStyleChange = dictation.onDictationStyleChange,
        )
    }
}

private fun LazyListScope.settingsConnectorsItem(models: SettingsModelsCallbacks) {
    item {
        EnclaveSectionHeader(text = "Connectors")
        EnclaveSettingsSection {
            EnclaveNavRow(
                title = "Connectors",
                subtitle = "Connect and manage external accounts",
                icon = Icons.Default.Extension,
                onClick = models.onNavigateToConnectors,
                modifier = Modifier.testTag("connectors_row"),
            )
        }
    }
}

private fun LazyListScope.settingsModelsItem(models: SettingsModelsCallbacks) {
    item {
        EnclaveSectionHeader(text = "Models")
        EnclaveSettingsSection {
            EnclaveNavRow(
                title = "Model Role Assignments",
                subtitle = "Set models for chat, media, and tts",
                icon = Icons.AutoMirrored.Filled.Rule,
                onClick = { models.onNavigateToModelConfigure(ModelTypeUi.MAIN) },
            )
            EnclaveNavRow(
                title = "Local Models",
                subtitle = "Manage on-device models",
                icon = Icons.Default.Memory,
                onClick = { models.onShowLocalModelsSheet(true) },
            )
            EnclaveNavRow(
                title = "API Models",
                subtitle = "Manage API keys and presets",
                icon = Icons.Default.Cloud,
                onClick = { models.onShowByokSheet(true) },
            )
            EnclaveNavRow(
                title = "Text to Speech Models",
                subtitle = "Manage TTS voices and API keys",
                icon = Icons.Default.Vibration,
                onClick = { models.onShowTtsProvidersSheet(true) },
            )
            EnclaveNavRow(
                title = "Live Voice",
                subtitle = "Manage realtime speech-to-speech providers",
                icon = Icons.Default.GraphicEq,
                onClick = { models.onShowLiveVoiceProvidersSheet(true) },
            )
            EnclaveNavRow(
                title = "Media Generation Models",
                subtitle = "Manage Image and Video generation APIs",
                icon = Icons.Default.Palette,
                onClick = { models.onShowMediaProvidersSheet(true) },
            )
        }
    }
}

private fun LazyListScope.settingsToolsItem(
    uiState: SettingsUiState,
    tools: SettingsToolsCallbacks,
) {
    item {
        SettingsToolsSection(
            searchSkillEnabled = uiState.searchSkillEditor.enabled,
            xSearchEnabled = uiState.xSearchEditor.enabled,
            onShowSearchSkillSheet = tools.onShowSearchSkillSheet,
            onShowVisionSettingsSheet = tools.onShowVisionSettingsSheet,
            onNavigateToProfileBuilder = tools.onNavigateToProfileBuilder,
        )
    }
}

private fun LazyListScope.settingsPrivacyItem(privacy: SettingsPrivacyCallbacks) {
    item {
        EnclaveSectionHeader(text = "Data & Privacy")
        EnclaveSettingsSection {
            EnclaveNavRow(
                title = "Usage & Spend",
                icon = Icons.Default.BarChart,
                onClick = { privacy.onShowUsageSpendSheet(true) },
                modifier = Modifier.testTag("usage_spend_row"),
            )
            EnclaveNavRow(
                title = "Memories",
                icon = Icons.Default.SmartToy,
                onClick = { privacy.onShowMemoriesSheet(true) },
            )
            EnclaveNavRow(
                title = "Data Controls",
                icon = Icons.Default.Shield,
                onClick = { privacy.onShowDataControlsSheet(true) },
            )
        }
    }
}

private fun LazyListScope.settingsAboutItem(about: SettingsAboutCallbacks) {
    item {
        EnclaveSectionHeader(text = "About")
        EnclaveSettingsSection {
            EnclaveNavRow(
                title = "Terms of Service",
                icon = Icons.Default.Info,
                onClick = { about.onShowTosSheet(true) },
            )
            EnclaveNavRow(
                title = "Feedback",
                icon = Icons.Default.Feedback,
                onClick = { about.onShowFeedbackSheet(true) },
            )
            EnclaveNavRow(
                title = "Licenses & Attributions",
                icon = Icons.Default.Info,
                onClick = { about.onShowOssLicensesSheet(true) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsProviderSheetsHost(
    uiState: SettingsUiState,
    holders: SettingsSheetHolders,
) {
    val vision = holders.vision
    val byok = holders.byok
    val providers = holders.providers
    val localModels = holders.localModels
    VisionSheetSection(
        uiState = uiState, onShowVisionSettingsSheet = vision.onShowVisionSettingsSheet,
        onSetDefaultModel = vision.onSetDefaultModel,
    )
    ByokSheetSection(
        byokSheetSectionArgs = ByokSheetSectionArgs(
            uiState = uiState,
            onShowByokSheet = byok.onShowByokSheet,
            onNavigateToByokConfigure = byok.onNavigateToByokConfigure,
            onStartCreateApiModelAsset = byok.onStartCreateApiModelAsset,
            onSelectApiModelAsset = byok.onSelectApiModelAsset,
            onSelectApiModelConfig = byok.onSelectApiModelConfig,
            onDeleteApiModelAsset = byok.onDeleteApiModelAsset,
            onDeleteApiModelConfig = byok.onDeleteApiModelConfig,
            onDeleteVaultCredential = byok.onDeleteVaultCredential,
            onConfirmDeletionWithReassignment = byok.onConfirmDeletionWithReassignment,
            onDismissDeletionSafety = byok.onDismissDeletionSafety,
        ),
    )
    TtsSheetSection(
        ttsSheetSectionArgs = TtsSheetSectionArgs(
            uiState = uiState,
            onShowTtsProvidersSheet = providers.onShowTtsProvidersSheet,
            onNavigateToTtsConfigure = providers.onNavigateToTtsConfigure,
            onStartCreateTtsProviderAsset = providers.onStartCreateTtsProviderAsset,
            onSelectTtsProviderAsset = providers.onSelectTtsProviderAsset,
            onDeleteTtsProviderAsset = providers.onDeleteTtsProviderAsset,
        ),
    )
    LiveVoiceSheetSection(
        liveVoiceSheetSectionArgs = LiveVoiceSheetSectionArgs(
            uiState = uiState,
            onShowLiveVoiceProvidersSheet = providers.onShowLiveVoiceProvidersSheet,
            onNavigateToLiveVoiceConfigure = providers.onNavigateToLiveVoiceConfigure,
            onStartCreateLiveVoiceProviderAsset = providers.onStartCreateLiveVoiceProviderAsset,
            onSelectLiveVoiceProviderAsset = providers.onSelectLiveVoiceProviderAsset,
            onDeleteLiveVoiceProviderAsset = providers.onDeleteLiveVoiceProviderAsset,
        ),
    )
    LocalModelsSheetSection(
        localModelsSheetSectionArgs = LocalModelsSheetSectionArgs(
            uiState = uiState,
            onShowLocalModelsSheet = localModels.onShowLocalModelsSheet,
            onNavigateToLocalModelConfigure = localModels.onNavigateToLocalModelConfigure,
            onSelectLocalModelAsset = localModels.onSelectLocalModelAsset,
            onSelectLocalModelConfig = localModels.onSelectLocalModelConfig,
            onDeleteLocalModelAsset = localModels.onDeleteLocalModelAsset,
            onDeleteLocalModelConfig = localModels.onDeleteLocalModelConfig,
            onConfirmDeletionWithReassignment = localModels.onConfirmDeletionWithReassignment,
            onDismissDeletionSafety = localModels.onDismissDeletionSafety,
            onDeleteModelPack = localModels.onDeleteModelPack,
        ),
    )
    MediaProvidersSheetSection(
        mediaProvidersSheetSectionArgs = MediaProvidersSheetSectionArgs(
            uiState = uiState,
            onShowMediaProvidersSheet = providers.onShowMediaProvidersSheet,
            onNavigateToMediaConfigure = providers.onNavigateToMediaConfigure,
            onStartCreateMediaProviderAsset = providers.onStartCreateMediaProviderAsset,
            onSelectMediaProviderAsset = providers.onSelectMediaProviderAsset,
            onDeleteMediaProviderAsset = providers.onDeleteMediaProviderAsset,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsInfoSheetsHost(
    uiState: SettingsUiState,
    holders: SettingsSheetHolders,
    showSearchSkillSheet: (Boolean) -> Unit,
) {
    val dataControls = holders.dataControls
    val memories = holders.memories
    val searchSkill = holders.searchSkill
    val info = holders.info
    DataControlsSheetSection(uiState = uiState, actions = dataControls)
    MemoriesSheetSection(
        memoriesSheetSectionArgs = MemoriesSheetSectionArgs(
            uiState = uiState,
            onShowMemoriesSheet = memories.onShowMemoriesSheet,
            onAddMemory = memories.onAddMemory,
            onEditMemory = memories.onEditMemory,
            onUpdateMemoryDraft = memories.onUpdateMemoryDraft,
            onSaveMemory = memories.onSaveMemory,
            onCancelMemoryEdit = memories.onCancelMemoryEdit,
            onDeleteMemory = memories.onDeleteMemory,
        ),
    )
    SearchSkillSheetSection(uiState = uiState, onShowSearchSkillSheet = showSearchSkillSheet, actions = searchSkill)
    InfoSheetsSection(
        uiState = uiState, onShowOssLicensesSheet = info.onShowOssLicensesSheet, onShowTosSheet = info.onShowTosSheet,
        onShowUsageSpendSheet = info.onShowUsageSpendSheet, onUsageSpendPeriodChange = info.onUsageSpendPeriodChange,
    )
    VaultReauthSheetSection(
        uiState = uiState, onSubmitVaultReauthPassword = info.onSubmitVaultReauthPassword,
        onConfirmAdoptCloudFromSettings = info.onConfirmAdoptCloudFromSettings, onCancelVaultReauth = info.onCancelVaultReauth,
    )
}
