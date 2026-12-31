package com.browntowndev.enclave.feature.settings

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.assignment.toDefaultModelTarget
import com.browntowndev.enclave.core.ui.component.vault.VaultMismatchConfirmDialog
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId

internal const val ENCLAVE_SUBSCRIBE_URL = "https://shippopotamuslabs.com/enclave/subscribe"

// ENC-943 (LongParameterList, 11 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
internal fun SettingsRoute(
    onCloseClick: () -> Unit,
    onNavigateToProfileBuilder: () -> Unit = {},
    onNavigateToModelConfigure: (ModelTypeUi) -> Unit,
    onNavigateToByokConfigure: () -> Unit,
    onNavigateToTtsConfigure: () -> Unit,
    onNavigateToLiveVoiceConfigure: () -> Unit,
    onNavigateToMediaConfigure: () -> Unit,
    onNavigateToLocalModelConfigure: () -> Unit,
    onNavigateToConnectors: () -> Unit = {},
    onOpenSubscription: (() -> Unit)? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = rememberSettingsSnackbarHostState(viewModel)
    val context = LocalContext.current
    val openSubscription =
        onOpenSubscription ?: {
            context.startActivity(Intent(Intent.ACTION_VIEW, ENCLAVE_SUBSCRIBE_URL.toUri()))
        }

    val onSetDefaultModel: (
        ModelTypeUi,
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit = { modelType, selection ->
        viewModel.onSetDefaultModel(modelType.toDomain(), selection.toDefaultModelTarget())
    }
    val onDeleteVaultCredential: (VaultDeleteRequest, () -> Unit) -> Unit =
        { request, onSuccess ->
            viewModel.onDeleteVaultedApiModelAsset(request, onSuccess)
        }
    val onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit = { ids ->
        viewModel.onConfirmDeletionWithReassignment(
            ids.localConfigId?.let { LocalModelConfigurationId(it) },
            ids.apiConfigId?.let { ApiModelConfigurationId(it) },
            ids.mediaProviderId?.let { MediaProviderId(it) },
        )
    }

    val navCallbacks =
        SettingsNavCallbacks(
            onCloseClick,
            onNavigateToProfileBuilder,
            onNavigateToModelConfigure,
            onNavigateToByokConfigure,
            onNavigateToTtsConfigure,
            onNavigateToLiveVoiceConfigure,
            onNavigateToMediaConfigure,
            onNavigateToLocalModelConfigure,
            onNavigateToConnectors,
        )

    SettingsRouteContent(
        viewModel = viewModel,
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        openSubscription = openSubscription,
        nav = navCallbacks,
        onSetDefaultModel = onSetDefaultModel,
        onDeleteVaultCredential = onDeleteVaultCredential,
        onConfirmDeletionWithReassignment = onConfirmDeletionWithReassignment,
    )
}

// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
private class SettingsNavCallbacks(
    val onCloseClick: () -> Unit,
    val onNavigateToProfileBuilder: () -> Unit,
    val onNavigateToModelConfigure: (ModelTypeUi) -> Unit,
    val onNavigateToByokConfigure: () -> Unit,
    val onNavigateToTtsConfigure: () -> Unit,
    val onNavigateToLiveVoiceConfigure: () -> Unit,
    val onNavigateToMediaConfigure: () -> Unit,
    val onNavigateToLocalModelConfigure: () -> Unit,
    val onNavigateToConnectors: () -> Unit,
)

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-943 (LongMethod, 96 lines): Compose route body: declarative layout in reading order; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongMethod", "LongParameterList")
@Composable
private fun SettingsRouteContent(
    viewModel: SettingsViewModel,
    uiState: SettingsUiState,
    snackbarHostState: androidx.compose.material3.SnackbarHostState,
    openSubscription: () -> Unit,
    nav: SettingsNavCallbacks,
    onSetDefaultModel: (
        ModelTypeUi,
        com.browntowndev.enclave.core.ui.component.assignment.AssignmentSelection,
    ) -> Unit,
    onDeleteVaultCredential: (VaultDeleteRequest, () -> Unit) -> Unit,
    onConfirmDeletionWithReassignment: (ReassignmentIds) -> Unit,
) {
    // ENC-1372: account-switch wipe confirmation after a settings sign-in changed uid.
    if (uiState.home.pendingAccountSwitchWipe) {
        VaultMismatchConfirmDialog(
            isWipeInProgress = uiState.home.isAccountSwitchWipeRunning,
            onConfirm = viewModel::onConfirmAccountSwitchWipe,
            onCancel = viewModel::onCancelAccountSwitchWipe,
            localDataMayBeDeleted = uiState.home.accountSwitchWipeLocalDataMayBeDeleted,
        )
    }
    SettingsScreen(
        onDeleteApiModelConfig = { id, onSuccess -> viewModel.onDeleteApiModelConfig(ApiModelConfigurationId(id), onSuccess) },
        onDeleteApiModelAsset = { id, onSuccess -> viewModel.onDeleteApiModelAsset(ApiCredentialsId(id), onSuccess) },
        uiState = uiState,
        onDeleteLocalModelConfig = { id -> viewModel.onDeleteLocalModelConfig(LocalModelConfigurationId(id), {}) },
        onDeleteLiveVoiceProviderAsset = { viewModel.onDeleteLiveVoiceProviderAsset(LiveVoiceProviderId(it)) },
        onDeleteMediaProviderAsset = { viewModel.onDeleteMediaProviderAsset(MediaProviderId(it)) },
        onEditMemory = viewModel::onEditMemory,
        onUpdateShowSearchProviderSwitchAlert = viewModel::onUpdateShowSearchProviderSwitchAlert,
        onThemeChange = viewModel::onThemeChange,
        onDeleteTtsProviderAsset = { viewModel.onDeleteTtsProviderAsset(TtsProviderId(it)) },
        onShowByokSheet = viewModel::onShowByokSheet,
        onStartCreateLiveVoiceProviderAsset = viewModel::onStartCreateLiveVoiceProviderAsset,
        onXApiKeyChange = viewModel::onXApiKeyChange,
        onDeleteLocalModelAsset = { viewModel.onDeleteLocalModelAsset(LocalModelId(it)) },
        onClearExaApiKey = viewModel::onClearExaApiKey,
        onDismissDataControlsConfirmation = viewModel::onDismissDataControlsConfirmation,
        onExaApiKeyChange = viewModel::onExaApiKeyChange,
        onStartCreateMediaProviderAsset = viewModel::onStartCreateMediaProviderAsset,
        onShowMemoriesSheet = viewModel::onShowMemoriesSheet,
        onAutomaticErrorTrackingChange = viewModel::onAutomaticErrorTrackingChange,
        onTavilyApiKeyChange = viewModel::onTavilyApiKeyChange,
        onSelectLiveVoiceProviderAsset = viewModel::onSelectLiveVoiceProviderAsset,
        onUpdateMemoryDraft = viewModel::onUpdateMemoryDraft,
        onStartCreateTtsProviderAsset = viewModel::onStartCreateTtsProviderAsset,
        onShowUsageSpendSheet = viewModel::onShowUsageSpendSheet,
        onShowLiveVoiceProvidersSheet = viewModel::onShowLiveVoiceProvidersSheet,
        onSearchEnabledChange = viewModel::onSearchEnabledChange,
        onNavigateToLocalModelConfigure = nav.onNavigateToLocalModelConfigure,
        onNavigateToProfileBuilder = nav.onNavigateToProfileBuilder,
        onConfirmDeletionWithReassignment = onConfirmDeletionWithReassignment,
        onNavigateToModelConfigure = nav.onNavigateToModelConfigure,
        onBackgroundInferenceChange = viewModel::onBackgroundInferenceChange,
        onShowDataControlsSheet = viewModel::onShowDataControlsSheet,
        onRequestDeleteAllArtifacts = viewModel::onRequestDeleteAllArtifacts,
        onRequestDeleteAllChats = viewModel::onRequestDeleteAllChats,
        onConfirmDeleteAllArtifacts = viewModel::onConfirmDeleteAllArtifacts,
        onConfirmDeleteAllChats = viewModel::onConfirmDeleteAllChats,
        onRequestDeleteAllMedia = viewModel::onRequestDeleteAllMedia,
        onNavigateToLiveVoiceConfigure = nav.onNavigateToLiveVoiceConfigure,
        onConfirmDeleteAllMedia = viewModel::onConfirmDeleteAllMedia,
        onRequestDeleteAllMemories = viewModel::onRequestDeleteAllMemories,
        onUsageSpendPeriodChange = viewModel::onUsageSpendPeriodChange,
        onConfirmDeleteAllMemories = viewModel::onConfirmDeleteAllMemories,
        onSelectTtsProviderAsset = viewModel::onSelectTtsProviderAsset,
        onStartCreateApiModelAsset = viewModel::onStartCreateApiModelAsset,
        onSelectLocalModelConfig = viewModel::onSelectLocalModelConfig,
        onSelectMediaProviderAsset = viewModel::onSelectMediaProviderAsset,
        onShowTtsProvidersSheet = viewModel::onShowTtsProvidersSheet,
        onTranscriptionModeChange = viewModel::onTranscriptionModeChange,
        onShowVisionSettingsSheet = viewModel::onShowVisionSettingsSheet,
        onSaveSearchSkillSettings = viewModel::onSaveSearchSkillSettings,
        onShowMediaProvidersSheet = viewModel::onShowMediaProvidersSheet,
        onSelectLocalModelAsset = viewModel::onSelectLocalModelAsset,
        onDismissDeletionSafety = viewModel::onDismissDeletionSafety,
        onNavigateToMediaConfigure = nav.onNavigateToMediaConfigure,
        onHapticResponseChange = viewModel::onHapticResponseChange,
        onDictationStyleChange = viewModel::onDictationStyleChange,
        onRequestDeleteAccount = viewModel::onRequestDeleteAccount,
        onConfirmDeleteAccount = viewModel::onConfirmDeleteAccount,
        onShowOssLicensesSheet = viewModel::onShowOssLicensesSheet,
        onShowLocalModelsSheet = viewModel::onShowModelConfigSheet,
        onShowSearchSkillSheet = viewModel::onShowSearchSkillSheet,
        onSearchSkillTabChange = viewModel::onSearchSkillTabChange,
        onSearchProviderChange = viewModel::onSearchProviderChange,
        onXSearchEnabledChange = viewModel::onXSearchEnabledChange,
        onSelectApiModelConfig = viewModel::onSelectApiModelConfig,
        onNavigateToByokConfigure = nav.onNavigateToByokConfigure,
        onSaveXSearchSettings = viewModel::onSaveXSearchSettings,
        onSelectApiModelAsset = viewModel::onSelectApiModelAsset,
        onNavigateToTtsConfigure = nav.onNavigateToTtsConfigure,
        onShowFeedbackSheet = viewModel::onShowFeedbackSheet,
        onClearTavilyApiKey = viewModel::onClearTavilyApiKey,
        onRetrySyncClick = viewModel::onRetrySyncAndIndexing,
        onNavigateToConnectors = nav.onNavigateToConnectors,
        onCancelMemoryEdit = viewModel::onCancelMemoryEdit,
        onDeleteVaultCredential = onDeleteVaultCredential,
        onDeleteModelPack = viewModel::onDeleteModelPack,
        onLoginClick = viewModel::onLoginWithGoogle,
        onDeleteMemory = viewModel::onDeleteMemory,
        onSaveMemory = viewModel::onSaveMemory,
        onShowTosSheet = viewModel::onShowTosSheet,
        onClearXApiKey = viewModel::onClearXApiKey,
        onSetDefaultModel = onSetDefaultModel,
        onOpenSubscription = openSubscription,
        snackbarHostState = snackbarHostState,
        onAddMemory = viewModel::onAddMemory,
        onLogoutClick = viewModel::onLogout,
        onCloseClick = nav.onCloseClick,
    )
}
