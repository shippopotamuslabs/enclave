package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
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

// ENC-943 (LongMethod, 66 lines): Compose screen body: declarative layout in reading order.; grouping rejected: extracting would fragment the declarative reading order.
// ENC-943 (LongParameterList, 78 params): Cohesive input contract for this single operation; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongMethod", "LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onCloseClick: () -> Unit,
    onNavigateToProfileBuilder: () -> Unit = {},
    onLoginClick: () -> Unit,
    onLogoutClick: () -> Unit,
    onOpenSubscription: () -> Unit = {},
    onThemeChange: (AppThemeUi) -> Unit,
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
    listState: LazyListState = rememberLazyListState(),
) {
    val accountCallbacks = SettingsAccountCallbacks(onLoginClick, onLogoutClick, onRetrySyncClick, onOpenSubscription)
    val appearanceCallbacks = SettingsAppearanceCallbacks(onThemeChange)
    val experienceCallbacks = SettingsExperienceCallbacks(onHapticResponseChange, onBackgroundInferenceChange)
    val dictationCallbacks = SettingsDictationCallbacks(onTranscriptionModeChange, onDictationStyleChange)
    val modelsCallbacks =
        SettingsModelsCallbacks(
            onNavigateToModelConfigure,
            onShowLocalModelsSheet,
            onShowByokSheet,
            onShowTtsProvidersSheet,
            onShowLiveVoiceProvidersSheet,
            onShowMediaProvidersSheet,
            onNavigateToConnectors,
        )
    val toolsCallbacks = SettingsToolsCallbacks(onShowSearchSkillSheet, onShowVisionSettingsSheet, onNavigateToProfileBuilder)
    val privacyCallbacks = SettingsPrivacyCallbacks(onShowUsageSpendSheet, onShowMemoriesSheet, onShowDataControlsSheet)
    val aboutCallbacks = SettingsAboutCallbacks(onShowTosSheet, onShowFeedbackSheet, onShowOssLicensesSheet)
    val visionCallbacks = SettingsVisionCallbacks(onShowVisionSettingsSheet, onSetDefaultModel)
    val byokCallbacks =
        ByokSheetCallbacks(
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
            onDismiss = {},
            hideAndNavigate = {},
            hideSheet = {},
            onRequestDeleteTarget = {},
        )
    val providerCallbacks =
        SettingsProviderCallbacks(
            onShowTtsProvidersSheet,
            onNavigateToTtsConfigure,
            onStartCreateTtsProviderAsset,
            onSelectTtsProviderAsset,
            onDeleteTtsProviderAsset,
            onShowLiveVoiceProvidersSheet,
            onNavigateToLiveVoiceConfigure,
            onStartCreateLiveVoiceProviderAsset,
            onSelectLiveVoiceProviderAsset,
            onDeleteLiveVoiceProviderAsset,
            onShowMediaProvidersSheet,
            onNavigateToMediaConfigure,
            onStartCreateMediaProviderAsset,
            onSelectMediaProviderAsset,
            onDeleteMediaProviderAsset,
        )
    val localModelsCallbacks =
        SettingsLocalModelsCallbacks(
            onShowLocalModelsSheet,
            onNavigateToLocalModelConfigure,
            onSelectLocalModelAsset,
            onSelectLocalModelConfig,
            onDeleteLocalModelAsset,
            onDeleteLocalModelConfig,
            onConfirmDeletionWithReassignment,
            onDismissDeletionSafety,
            onDeleteModelPack,
        )
    val dataControlsActions =
        DataControlsActions(
            onDismiss = { onShowDataControlsSheet(false) },
            onAutomaticErrorTrackingChange = onAutomaticErrorTrackingChange,
            onRequestDeleteAllChats = onRequestDeleteAllChats,
            onConfirmDeleteAllChats = onConfirmDeleteAllChats,
            onRequestDeleteAllMedia = onRequestDeleteAllMedia,
            onConfirmDeleteAllMedia = onConfirmDeleteAllMedia,
            onRequestDeleteAllMemories = onRequestDeleteAllMemories,
            onConfirmDeleteAllMemories = onConfirmDeleteAllMemories,
            onRequestDeleteAllArtifacts = onRequestDeleteAllArtifacts,
            onConfirmDeleteAllArtifacts = onConfirmDeleteAllArtifacts,
            onRequestDeleteAccount = onRequestDeleteAccount,
            onConfirmDeleteAccount = onConfirmDeleteAccount,
            onDismissConfirmation = onDismissDataControlsConfirmation,
        )
    val memoriesCallbacks =
        SettingsMemoriesCallbacks(
            onShowMemoriesSheet,
            onAddMemory,
            onEditMemory,
            onUpdateMemoryDraft,
            onSaveMemory,
            onCancelMemoryEdit,
            onDeleteMemory,
        )
    val searchSkillActions =
        SearchSkillSheetActions(
            onSearchSkillTabChange,
            onSearchEnabledChange,
            onSearchProviderChange,
            onTavilyApiKeyChange,
            onClearTavilyApiKey,
            onExaApiKeyChange,
            onClearExaApiKey,
            onUpdateShowSearchProviderSwitchAlert,
            onSaveSearchSkillSettings,
            onXSearchEnabledChange,
            onXApiKeyChange,
            onClearXApiKey,
            onSaveXSearchSettings,
        )
    val infoCallbacks =
        SettingsInfoCallbacks(
            onShowOssLicensesSheet,
            onShowTosSheet,
            onShowUsageSpendSheet,
            onUsageSpendPeriodChange,
            onSubmitVaultReauthPassword,
            onConfirmAdoptCloudFromSettings,
            onCancelVaultReauth,
        )
    SettingsScaffoldHost(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onCloseClick = onCloseClick,
        listState = listState,
        listHolders =
            SettingsListHolders(
                accountCallbacks,
                appearanceCallbacks,
                experienceCallbacks,
                dictationCallbacks,
                modelsCallbacks,
                toolsCallbacks,
                privacyCallbacks,
                aboutCallbacks,
            ),
        sheetHolders =
            SettingsSheetHolders(
                visionCallbacks,
                byokCallbacks,
                providerCallbacks,
                localModelsCallbacks,
                dataControlsActions,
                memoriesCallbacks,
                searchSkillActions,
                infoCallbacks,
            ),
    )
}

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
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

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class SettingsSheetHolders(
    val vision: SettingsVisionCallbacks,
    val byok: ByokSheetCallbacks,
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
// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
private fun SettingsScaffoldHost(
    uiState: SettingsUiState,
    snackbarHostState: SnackbarHostState,
    onCloseClick: () -> Unit,
    listState: LazyListState,
    listHolders: SettingsListHolders,
    sheetHolders: SettingsSheetHolders,
) {
    EnclaveTabScaffold(
        snackbarHostState = snackbarHostState,
        horizontalPadding = EnclaveThemeAccessor.screenHorizontalPadding,
        overlayTopBar = true,
        topBar = { SettingsTopBar(onCloseClick) },
    ) { chrome ->
        SettingsContentList(
            uiState = uiState,
            topPadding = chrome.top,
            listState = listState,
            holders = listHolders,
        )
        SettingsProviderSheetsHost(uiState = uiState, holders = sheetHolders)
        SettingsInfoSheetsHost(
            uiState = uiState,
            holders = sheetHolders,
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

// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
private class SettingsModelsCallbacks(
    val onNavigateToModelConfigure: (ModelTypeUi) -> Unit,
    val onShowLocalModelsSheet: (Boolean) -> Unit,
    val onShowByokSheet: (Boolean) -> Unit,
    val onShowTtsProvidersSheet: (Boolean) -> Unit,
    val onShowLiveVoiceProvidersSheet: (Boolean) -> Unit,
    val onShowMediaProvidersSheet: (Boolean) -> Unit,
    val onNavigateToConnectors: () -> Unit,
)

internal class SettingsToolsCallbacks(
    val onShowSearchSkillSheet: (Boolean) -> Unit,
    val onShowVisionSettingsSheet: (Boolean) -> Unit,
    val onNavigateToProfileBuilder: () -> Unit,
)

internal class SettingsPrivacyCallbacks(
    val onShowUsageSpendSheet: (Boolean) -> Unit,
    val onShowMemoriesSheet: (Boolean) -> Unit,
    val onShowDataControlsSheet: (Boolean) -> Unit,
)

internal class SettingsAboutCallbacks(
    val onShowTosSheet: (Boolean) -> Unit,
    val onShowFeedbackSheet: (Boolean) -> Unit,
    val onShowOssLicensesSheet: (Boolean) -> Unit,
)

internal class SettingsVisionCallbacks(
    val onShowVisionSettingsSheet: (Boolean) -> Unit,
    val onSetDefaultModel: (
        ModelTypeUi,
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit,
)

// ENC-943 (LongParameterList, 15 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class SettingsProviderCallbacks(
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

// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class SettingsLocalModelsCallbacks(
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

// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class SettingsMemoriesCallbacks(
    val onShowMemoriesSheet: (Boolean) -> Unit,
    val onAddMemory: () -> Unit,
    val onEditMemory: (StoredMemory) -> Unit,
    val onUpdateMemoryDraft: (String, MemoryCategoryUi) -> Unit,
    val onSaveMemory: () -> Unit,
    val onCancelMemoryEdit: () -> Unit,
    val onDeleteMemory: (String) -> Unit,
)

// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
internal class SettingsInfoCallbacks(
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
    listState: LazyListState,
    holders: SettingsListHolders,
) {
    val navigationBarsBottom =
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        state = listState,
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
                title = "BYOK",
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
