package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Vibration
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
            searchSkillsSubtitle =
                when {
                    uiState.searchSkillEditor.enabled && uiState.xSearchEditor.enabled -> "Web & X Enabled"
                    uiState.searchSkillEditor.enabled -> "Web Enabled"
                    uiState.xSearchEditor.enabled -> "X Enabled"
                    else -> "Disabled"
                },
            showSearchSkills = uiState.home.accountPresence == AccountPresenceUi.SIGNED_IN,
            onShowSearchSkillSheet = tools.onShowSearchSkillSheet,
            onShowVisionSettingsSheet = tools.onShowVisionSettingsSheet,
            onNavigateToProfileBuilder = tools.onNavigateToProfileBuilder,
        )
    }
}

internal fun LazyListScope.settingsPrivacyItem(
    uiState: SettingsUiState,
    privacy: SettingsPrivacyCallbacks,
) {
    item {
        EnclaveSectionHeader(text = "Data & Privacy")
        EnclaveSettingsSection {
            if (uiState.home.accountPresence == AccountPresenceUi.SIGNED_IN) {
                EnclaveNavRow(
                    title = "Usage & Spend",
                    icon = Icons.Default.BarChart,
                    onClick = { privacy.onShowUsageSpendSheet(true) },
                    modifier = Modifier.testTag("usage_spend_row"),
                )
            }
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

// ENC-583: Advanced collects every provider-key (BYOK) entry point in
// exactly one place; Models keeps only the default path (assignments and
// on-device models). Rows keep their titles, icons, and callbacks — this
// is regrouping, not a rebuild; delegates and screens are unchanged.
internal fun LazyListScope.settingsAdvancedItem(advanced: SettingsAdvancedCallbacks) {
    item {
        EnclaveSectionHeader(
            text = "Advanced",
            modifier = Modifier.testTag("advanced_section_header"),
        )
        EnclaveSettingsSection {
            EnclaveNavRow(
                title = "BYOK",
                subtitle = "Manage API keys and presets",
                icon = Icons.Default.Cloud,
                onClick = { advanced.onShowByokSheet(true) },
                modifier = Modifier.testTag("byok_row"),
            )
            EnclaveNavRow(
                title = "Text to Speech Models",
                subtitle = "Manage TTS voices and API keys",
                icon = Icons.Default.Vibration,
                onClick = { advanced.onShowTtsProvidersSheet(true) },
                modifier = Modifier.testTag("tts_providers_row"),
            )
            EnclaveNavRow(
                title = "Live Voice",
                subtitle = "Manage realtime speech-to-speech providers",
                icon = Icons.Default.GraphicEq,
                onClick = { advanced.onShowLiveVoiceProvidersSheet(true) },
                modifier = Modifier.testTag("live_voice_row"),
            )
            EnclaveNavRow(
                title = "Media Generation Models",
                subtitle = "Manage Image and Video generation APIs",
                icon = Icons.Default.Palette,
                onClick = { advanced.onShowMediaProvidersSheet(true) },
                modifier = Modifier.testTag("media_providers_row"),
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
