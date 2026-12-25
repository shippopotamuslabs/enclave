package com.browntowndev.enclave.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveNavRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSettingsSection
import com.browntowndev.enclave.core.ui.component.vault.VaultAuthUiState
import com.browntowndev.enclave.core.ui.component.vault.VaultReauthBottomSheet
import com.browntowndev.enclave.core.ui.component.vault.VaultUserUiState
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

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
    showSearchSkills: Boolean = true,
    onShowSearchSkillSheet: (Boolean) -> Unit,
    onShowVisionSettingsSheet: (Boolean) -> Unit,
    onNavigateToProfileBuilder: () -> Unit,
) {
    EnclaveSectionHeader(text = "Tools")
    EnclaveSettingsSection {
        if (showSearchSkills) {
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
        }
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

// ENC-943 (LongMethod, 85 lines): Preview fixture builder: declarative sample data; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongMethod")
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
