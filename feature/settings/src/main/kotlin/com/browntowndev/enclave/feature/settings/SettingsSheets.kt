package com.browntowndev.enclave.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSettingsSection
import com.browntowndev.enclave.core.ui.component.sheet.TosBottomSheet
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.component.vault.VaultReauthBottomSheet
import com.browntowndev.enclave.core.ui.component.vault.VaultUserUiState
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ByokSheetSection(
    uiState: SettingsUiState,
    onShowByokSheet: (Boolean) -> Unit,
    onNavigateToByokConfigure: () -> Unit,
    onStartCreateApiModelAsset: () -> Unit,
    onSelectApiModelAsset: (ApiModelAssetUi?) -> Unit,
    onSelectApiModelConfig: (ApiModelConfigUi?) -> Unit,
    onDeleteApiModelAsset: (String, () -> Unit) -> Unit,
    onDeleteApiModelConfig: (String, () -> Unit) -> Unit,
    onDeleteVaultCredential: (String, String, () -> Unit) -> Unit,
    onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit,
    onDismissDeletionSafety: () -> Unit,
) {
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
internal fun TtsSheetSection(
    uiState: SettingsUiState,
    onShowTtsProvidersSheet: (Boolean) -> Unit,
    onNavigateToTtsConfigure: () -> Unit,
    onStartCreateTtsProviderAsset: () -> Unit,
    onSelectTtsProviderAsset: (TtsProviderAssetUi?) -> Unit,
    onDeleteTtsProviderAsset: (String) -> Unit,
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveVoiceSheetSection(
    uiState: SettingsUiState,
    onShowLiveVoiceProvidersSheet: (Boolean) -> Unit,
    onNavigateToLiveVoiceConfigure: () -> Unit,
    onStartCreateLiveVoiceProviderAsset: () -> Unit,
    onSelectLiveVoiceProviderAsset: (LiveVoiceProviderAssetUi?) -> Unit,
    onDeleteLiveVoiceProviderAsset: (String) -> Unit,
) {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemoriesSheetSection(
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
internal fun LocalModelsSheetSection(
    uiState: SettingsUiState,
    onShowLocalModelsSheet: (Boolean) -> Unit,
    onNavigateToLocalModelConfigure: () -> Unit,
    onSelectLocalModelAsset: (LocalModelAssetUi?) -> Unit,
    onSelectLocalModelConfig: (LocalModelConfigUi?) -> Unit,
    onDeleteLocalModelAsset: (String) -> Unit,
    onDeleteLocalModelConfig: (String) -> Unit,
    onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit,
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
internal fun MediaProvidersSheetSection(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VaultReauthSheetSection(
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
internal fun SettingsToolsSection(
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
            onConfirmDeletionWithReassignment = { _ -> },
            onDismissDeletionSafety = {},
        )
    }
}
