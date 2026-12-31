package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable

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
}
