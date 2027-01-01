package com.browntowndev.enclave.feature.settings

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.sheet.TosBottomSheet
import com.browntowndev.enclave.feature.settings.usage.UsageSpendBottomSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VisionSheetSection(
    uiState: SettingsUiState,
    onShowVisionSettingsSheet: (Boolean) -> Unit,
    onSetDefaultModel: (
        ModelTypeUi,
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit,
) {
    if (uiState.home.isVisionSettingsSheetOpen) {
        VisionSettingsBottomSheet(
            uiState = uiState,
            onDismiss = { onShowVisionSettingsSheet(false) },
            onSetDefaultModel = onSetDefaultModel,
        )
    }
}

internal data class ByokSheetCallbacks(
    val uiState: SettingsUiState,
    val onShowByokSheet: (Boolean) -> Unit,
    val onDismiss: () -> Unit,
    val onNavigateToByokConfigure: () -> Unit,
    val onStartCreateApiModelAsset: () -> Unit,
    val onSelectApiModelAsset: (ApiModelAssetUi?) -> Unit,
    val onSelectApiModelConfig: (ApiModelConfigUi?) -> Unit,
    val onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    val onDeleteApiModelConfig: (String, () -> Unit) -> Unit,
    val onDeleteVaultCredential: (VaultDeleteRequest, () -> Unit) -> Unit,
    val onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit,
    val onDismissDeletionSafety: () -> Unit,
    val hideAndNavigate: (() -> Unit) -> Unit,
    val hideSheet: () -> Unit,
    val onRequestDeleteTarget: (ByokDeleteTarget) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ByokSheetSection(callbacks: ByokSheetCallbacks) {
    if (callbacks.uiState.home.isApiProvidersSheetOpen) {
        ByokBottomSheet(
            uiState = callbacks.uiState,
            onDismiss = { callbacks.onShowByokSheet(false) },
            onNavigateToByokConfigure = callbacks.onNavigateToByokConfigure,
            onStartCreateApiModelAsset = callbacks.onStartCreateApiModelAsset,
            onSelectApiModelAsset = callbacks.onSelectApiModelAsset,
            onSelectApiModelConfig = callbacks.onSelectApiModelConfig,
            onDeleteApiModelAsset = callbacks.onDeleteApiModelAsset,
            onDeleteApiModelConfig = callbacks.onDeleteApiModelConfig,
            onDeleteVaultCredential = callbacks.onDeleteVaultCredential,
            onConfirmDeletionWithReassignment = callbacks.onConfirmDeletionWithReassignment,
            onDismissDeletionSafety = callbacks.onDismissDeletionSafety,
        )
    }
}

internal data class TtsSheetSectionArgs(
    val uiState: SettingsUiState,
    val onShowTtsProvidersSheet: (Boolean) -> Unit,
    val onNavigateToTtsConfigure: () -> Unit,
    val onStartCreateTtsProviderAsset: () -> Unit,
    val onSelectTtsProviderAsset: (TtsProviderAssetUi?) -> Unit,
    val onDeleteTtsProviderAsset: (String) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TtsSheetSection(ttsSheetSectionArgs: TtsSheetSectionArgs) {
    if (ttsSheetSectionArgs.uiState.home.isTtsProvidersSheetOpen) {
        TtsProvidersBottomSheet(
            uiState = ttsSheetSectionArgs.uiState,
            callbacks =
                TtsProviderSheetCallbacks(
                    onDismiss = { ttsSheetSectionArgs.onShowTtsProvidersSheet(false) },
                    onNavigateToTtsConfigure = ttsSheetSectionArgs.onNavigateToTtsConfigure,
                    onStartCreateTtsProviderAsset = ttsSheetSectionArgs.onStartCreateTtsProviderAsset,
                    onSelectTtsProviderAsset = ttsSheetSectionArgs.onSelectTtsProviderAsset,
                    onDeleteTtsProviderAsset = ttsSheetSectionArgs.onDeleteTtsProviderAsset,
                ),
        )
    }
}

internal data class LiveVoiceSheetSectionArgs(
    val uiState: SettingsUiState,
    val onShowLiveVoiceProvidersSheet: (Boolean) -> Unit,
    val onNavigateToLiveVoiceConfigure: () -> Unit,
    val onStartCreateLiveVoiceProviderAsset: () -> Unit,
    val onSelectLiveVoiceProviderAsset: (LiveVoiceProviderAssetUi?) -> Unit,
    val onDeleteLiveVoiceProviderAsset: (String) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveVoiceSheetSection(liveVoiceSheetSectionArgs: LiveVoiceSheetSectionArgs) {
    if (liveVoiceSheetSectionArgs.uiState.home.isLiveVoiceProvidersSheetOpen) {
        LiveVoiceProvidersBottomSheet(
            uiState = liveVoiceSheetSectionArgs.uiState,
            callbacks =
                LiveVoiceProviderSheetCallbacks(
                    onDismiss = { liveVoiceSheetSectionArgs.onShowLiveVoiceProvidersSheet(false) },
                    onNavigateToLiveVoiceConfigure = liveVoiceSheetSectionArgs.onNavigateToLiveVoiceConfigure,
                    onStartCreateLiveVoiceProviderAsset = liveVoiceSheetSectionArgs.onStartCreateLiveVoiceProviderAsset,
                    onSelectLiveVoiceProviderAsset = liveVoiceSheetSectionArgs.onSelectLiveVoiceProviderAsset,
                    onDeleteLiveVoiceProviderAsset = liveVoiceSheetSectionArgs.onDeleteLiveVoiceProviderAsset,
                ),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DataControlsSheetSection(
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

internal data class MemoriesSheetSectionArgs(
    val uiState: SettingsUiState,
    val onShowMemoriesSheet: (Boolean) -> Unit,
    val onAddMemory: () -> Unit,
    val onEditMemory: (StoredMemory) -> Unit,
    val onUpdateMemoryDraft: (String, MemoryCategoryUi) -> Unit,
    val onSaveMemory: () -> Unit,
    val onCancelMemoryEdit: () -> Unit,
    val onDeleteMemory: (String) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemoriesSheetSection(memoriesSheetSectionArgs: MemoriesSheetSectionArgs) {
    if (memoriesSheetSectionArgs.uiState.home.isMemoriesSheetOpen) {
        MemoriesBottomSheet(
            uiState = memoriesSheetSectionArgs.uiState,
            onDismiss = { memoriesSheetSectionArgs.onShowMemoriesSheet(false) },
            onAddMemory = memoriesSheetSectionArgs.onAddMemory,
            onEditMemory = memoriesSheetSectionArgs.onEditMemory,
            onUpdateMemoryDraft = memoriesSheetSectionArgs.onUpdateMemoryDraft,
            onSaveMemory = memoriesSheetSectionArgs.onSaveMemory,
            onCancelMemoryEdit = memoriesSheetSectionArgs.onCancelMemoryEdit,
            onDeleteMemory = memoriesSheetSectionArgs.onDeleteMemory,
        )
    }
}

internal data class LocalModelsSheetSectionArgs(
    val uiState: SettingsUiState,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocalModelsSheetSection(localModelsSheetSectionArgs: LocalModelsSheetSectionArgs) {
    if (localModelsSheetSectionArgs.uiState.home.isLocalModelsSheetOpen) {
        LocalModelsSheetRoute(
            uiState = localModelsSheetSectionArgs.uiState,
            callbacks =
                LocalModelsSheetCallbacks(
                    onDismiss = { localModelsSheetSectionArgs.onShowLocalModelsSheet(false) },
                    onNavigateToLocalModelConfigure = localModelsSheetSectionArgs.onNavigateToLocalModelConfigure,
                    onSelectLocalModelAsset = localModelsSheetSectionArgs.onSelectLocalModelAsset,
                    onSelectLocalModelConfig = localModelsSheetSectionArgs.onSelectLocalModelConfig,
                    onDeleteLocalModelAsset = localModelsSheetSectionArgs.onDeleteLocalModelAsset,
                    onDeleteLocalModelConfig = localModelsSheetSectionArgs.onDeleteLocalModelConfig,
                    onConfirmDeletionWithReassignment = localModelsSheetSectionArgs.onConfirmDeletionWithReassignment,
                    onDismissDeletionSafety = localModelsSheetSectionArgs.onDismissDeletionSafety,
                    onDeleteModelPack = localModelsSheetSectionArgs.onDeleteModelPack,
                ),
        )
    }
}

internal data class MediaProvidersSheetSectionArgs(
    val uiState: SettingsUiState,
    val onShowMediaProvidersSheet: (Boolean) -> Unit,
    val onNavigateToMediaConfigure: () -> Unit,
    val onStartCreateMediaProviderAsset: () -> Unit,
    val onSelectMediaProviderAsset: (MediaProviderAssetUi?) -> Unit,
    val onDeleteMediaProviderAsset: (String) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaProvidersSheetSection(mediaProvidersSheetSectionArgs: MediaProvidersSheetSectionArgs) {
    if (mediaProvidersSheetSectionArgs.uiState.home.isMediaProvidersSheetOpen) {
        MediaProvidersBottomSheet(
            uiState = mediaProvidersSheetSectionArgs.uiState,
            callbacks =
                MediaProviderSheetCallbacks(
                    onDismiss = { mediaProvidersSheetSectionArgs.onShowMediaProvidersSheet(false) },
                    onNavigateToMediaConfigure = mediaProvidersSheetSectionArgs.onNavigateToMediaConfigure,
                    onStartCreateMediaProviderAsset = mediaProvidersSheetSectionArgs.onStartCreateMediaProviderAsset,
                    onSelectMediaProviderAsset = mediaProvidersSheetSectionArgs.onSelectMediaProviderAsset,
                    onDeleteMediaProviderAsset = mediaProvidersSheetSectionArgs.onDeleteMediaProviderAsset,
                ),
        )
    }
}

internal data class SearchSkillSheetActions(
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
internal fun SearchSkillSheetSection(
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
internal fun InfoSheetsSection(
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
