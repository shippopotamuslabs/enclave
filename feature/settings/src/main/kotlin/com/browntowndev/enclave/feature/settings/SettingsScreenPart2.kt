package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSettingsSection

internal fun LazyListScope.settingsToolsItem(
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

internal fun LazyListScope.settingsPrivacyItem(privacy: SettingsPrivacyCallbacks) {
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

internal fun LazyListScope.settingsAboutItem(about: SettingsAboutCallbacks) {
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

// ENC-943 (LongMethod, 73 lines): Compose screen body: declarative layout in reading order.; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsProviderSheetsHost(
    uiState: SettingsUiState,
    holders: SettingsSheetHolders,
) {
    val vision = holders.vision
    val byok = holders.byok
    val providers = holders.providers
    val localModels = holders.localModels
    VisionSheetSection(
        uiState = uiState,
        onShowVisionSettingsSheet = vision.onShowVisionSettingsSheet,
        onSetDefaultModel = vision.onSetDefaultModel,
    )
    ByokSheetSection(
        callbacks =
            ByokSheetCallbacks(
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
                onDismiss = {},
                hideAndNavigate = {},
                hideSheet = {},
                onRequestDeleteTarget = {},
            ),
    )
    TtsSheetSection(
        ttsSheetSectionArgs =
            TtsSheetSectionArgs(
                uiState = uiState,
                onShowTtsProvidersSheet = providers.onShowTtsProvidersSheet,
                onNavigateToTtsConfigure = providers.onNavigateToTtsConfigure,
                onStartCreateTtsProviderAsset = providers.onStartCreateTtsProviderAsset,
                onSelectTtsProviderAsset = providers.onSelectTtsProviderAsset,
                onDeleteTtsProviderAsset = providers.onDeleteTtsProviderAsset,
            ),
    )
    LiveVoiceSheetSection(
        liveVoiceSheetSectionArgs =
            LiveVoiceSheetSectionArgs(
                uiState = uiState,
                onShowLiveVoiceProvidersSheet = providers.onShowLiveVoiceProvidersSheet,
                onNavigateToLiveVoiceConfigure = providers.onNavigateToLiveVoiceConfigure,
                onStartCreateLiveVoiceProviderAsset = providers.onStartCreateLiveVoiceProviderAsset,
                onSelectLiveVoiceProviderAsset = providers.onSelectLiveVoiceProviderAsset,
                onDeleteLiveVoiceProviderAsset = providers.onDeleteLiveVoiceProviderAsset,
            ),
    )
    LocalModelsSheetSection(
        localModelsSheetSectionArgs =
            LocalModelsSheetSectionArgs(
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
        mediaProvidersSheetSectionArgs =
            MediaProvidersSheetSectionArgs(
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
internal fun SettingsInfoSheetsHost(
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
        memoriesSheetSectionArgs =
            MemoriesSheetSectionArgs(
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
        uiState = uiState,
        onShowOssLicensesSheet = info.onShowOssLicensesSheet,
        onShowTosSheet = info.onShowTosSheet,
        onShowUsageSpendSheet = info.onShowUsageSpendSheet,
        onUsageSpendPeriodChange = info.onUsageSpendPeriodChange,
    )
    VaultReauthSheetSection(
        uiState = uiState,
        onSubmitVaultReauthPassword = info.onSubmitVaultReauthPassword,
        onConfirmAdoptCloudFromSettings = info.onConfirmAdoptCloudFromSettings,
        onCancelVaultReauth = info.onCancelVaultReauth,
    )
}
