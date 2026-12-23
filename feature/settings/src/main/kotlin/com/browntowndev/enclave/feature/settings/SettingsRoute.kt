package com.browntowndev.enclave.feature.settings

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.assignment.toDefaultModelTarget
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId

internal const val ENCLAVE_SUBSCRIBE_URL = "https://shippopotamuslabs.com/enclave/subscribe"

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

    SettingsScreen(
        uiState = uiState,
        onCloseClick = onCloseClick,
        onNavigateToProfileBuilder = onNavigateToProfileBuilder,
        onLoginClick = viewModel::onLoginWithGoogle,
        onLogoutClick = viewModel::onLogout,
        onThemeChange = viewModel::onThemeChange,
        onThemeFamilyChange = viewModel::onThemeFamilyChange,
        onHapticResponseChange = viewModel::onHapticResponseChange,
        onBackgroundInferenceChange = viewModel::onBackgroundInferenceChange,
        onTranscriptionModeChange = viewModel::onTranscriptionModeChange,
        onDictationStyleChange = viewModel::onDictationStyleChange,
        onShowDataControlsSheet = viewModel::onShowDataControlsSheet,
        onAutomaticErrorTrackingChange = viewModel::onAutomaticErrorTrackingChange,
        onRequestDeleteAllChats = viewModel::onRequestDeleteAllChats,
        onConfirmDeleteAllChats = viewModel::onConfirmDeleteAllChats,
        onRequestDeleteAllMedia = viewModel::onRequestDeleteAllMedia,
        onConfirmDeleteAllMedia = viewModel::onConfirmDeleteAllMedia,
        onRequestDeleteAllMemories = viewModel::onRequestDeleteAllMemories,
        onConfirmDeleteAllMemories = viewModel::onConfirmDeleteAllMemories,
        onRequestDeleteAllArtifacts = viewModel::onRequestDeleteAllArtifacts,
        onConfirmDeleteAllArtifacts = viewModel::onConfirmDeleteAllArtifacts,
        onRequestDeleteAccount = viewModel::onRequestDeleteAccount,
        onConfirmDeleteAccount = viewModel::onConfirmDeleteAccount,
        onDismissDataControlsConfirmation = viewModel::onDismissDataControlsConfirmation,
        onShowMemoriesSheet = viewModel::onShowMemoriesSheet,
        onAddMemory = viewModel::onAddMemory,
        onEditMemory = viewModel::onEditMemory,
        onUpdateMemoryDraft = viewModel::onUpdateMemoryDraft,
        onSaveMemory = viewModel::onSaveMemory,
        onCancelMemoryEdit = viewModel::onCancelMemoryEdit,
        onDeleteMemory = viewModel::onDeleteMemory,
        onShowTosSheet = viewModel::onShowTosSheet,
        onShowFeedbackSheet = viewModel::onShowFeedbackSheet,
        onShowUsageSpendSheet = viewModel::onShowUsageSpendSheet,
        onUsageSpendPeriodChange = viewModel::onUsageSpendPeriodChange,
        onShowOssLicensesSheet = viewModel::onShowOssLicensesSheet,
        onShowVisionSettingsSheet = viewModel::onShowVisionSettingsSheet,
        onNavigateToModelConfigure = onNavigateToModelConfigure,
        onSetDefaultModel = { modelType, selection ->
            viewModel.onSetDefaultModel(
                modelType.toDomain(),
                selection.toDefaultModelTarget(),
            )
        },
        onShowLocalModelsSheet = viewModel::onShowModelConfigSheet,
        onShowByokSheet = viewModel::onShowByokSheet,
        onNavigateToByokConfigure = onNavigateToByokConfigure,
        onStartCreateApiModelAsset = viewModel::onStartCreateApiModelAsset,
        onShowSearchSkillSheet = viewModel::onShowSearchSkillSheet,
        onSearchSkillTabChange = viewModel::onSearchSkillTabChange,
        onSearchEnabledChange = viewModel::onSearchEnabledChange,
        onSearchProviderChange = viewModel::onSearchProviderChange,
        onTavilyApiKeyChange = viewModel::onTavilyApiKeyChange,
        onClearTavilyApiKey = viewModel::onClearTavilyApiKey,
        onExaApiKeyChange = viewModel::onExaApiKeyChange,
        onClearExaApiKey = viewModel::onClearExaApiKey,
        onUpdateShowSearchProviderSwitchAlert = viewModel::onUpdateShowSearchProviderSwitchAlert,
        onSaveSearchSkillSettings = viewModel::onSaveSearchSkillSettings,
        onXSearchEnabledChange = viewModel::onXSearchEnabledChange,
        onXApiKeyChange = viewModel::onXApiKeyChange,
        onClearXApiKey = viewModel::onClearXApiKey,
        onSaveXSearchSettings = viewModel::onSaveXSearchSettings,
        onSelectApiModelAsset = viewModel::onSelectApiModelAsset,
        onSelectApiModelConfig = viewModel::onSelectApiModelConfig,
        onDeleteApiModelAsset = { id, onSuccess -> viewModel.onDeleteApiModelAsset(ApiCredentialsId(id), onSuccess) },
        onDeleteApiModelConfig = { id, onSuccess -> viewModel.onDeleteApiModelConfig(ApiModelConfigurationId(id), onSuccess) },
        onDeleteVaultCredential = { credentialsId, vaultId, onSuccess ->
            viewModel.onDeleteVaultedApiModelAsset(ApiCredentialsId(credentialsId), vaultId, onSuccess)
        },
        onShowTtsProvidersSheet = viewModel::onShowTtsProvidersSheet,
        onNavigateToTtsConfigure = onNavigateToTtsConfigure,
        onStartCreateTtsProviderAsset = viewModel::onStartCreateTtsProviderAsset,
        onSelectTtsProviderAsset = viewModel::onSelectTtsProviderAsset,
        onDeleteTtsProviderAsset = { viewModel.onDeleteTtsProviderAsset(TtsProviderId(it)) },
        onShowLiveVoiceProvidersSheet = viewModel::onShowLiveVoiceProvidersSheet,
        onNavigateToLiveVoiceConfigure = onNavigateToLiveVoiceConfigure,
        onStartCreateLiveVoiceProviderAsset = viewModel::onStartCreateLiveVoiceProviderAsset,
        onSelectLiveVoiceProviderAsset = viewModel::onSelectLiveVoiceProviderAsset,
        onDeleteLiveVoiceProviderAsset = { viewModel.onDeleteLiveVoiceProviderAsset(LiveVoiceProviderId(it)) },
        onShowMediaProvidersSheet = viewModel::onShowMediaProvidersSheet,
        onNavigateToMediaConfigure = onNavigateToMediaConfigure,
        onStartCreateMediaProviderAsset = viewModel::onStartCreateMediaProviderAsset,
        onSelectMediaProviderAsset = viewModel::onSelectMediaProviderAsset,
        onDeleteMediaProviderAsset = { viewModel.onDeleteMediaProviderAsset(MediaProviderId(it)) },
        onNavigateToLocalModelConfigure = onNavigateToLocalModelConfigure,
        onSelectLocalModelAsset = viewModel::onSelectLocalModelAsset,
        onSelectLocalModelConfig = viewModel::onSelectLocalModelConfig,
        onDeleteLocalModelAsset = { viewModel.onDeleteLocalModelAsset(LocalModelId(it)) },
        onDeleteLocalModelConfig = { id -> viewModel.onDeleteLocalModelConfig(LocalModelConfigurationId(id), {}) },
        onConfirmDeletionWithReassignment = { ids ->
            viewModel.onConfirmDeletionWithReassignment(
                ids.localConfigId?.let { LocalModelConfigurationId(it) },
                ids.apiConfigId?.let { ApiModelConfigurationId(it) },
                ids.mediaProviderId?.let { MediaProviderId(it) },
            )
        },
        onDismissDeletionSafety = viewModel::onDismissDeletionSafety,
        onDeleteModelPack = viewModel::onDeleteModelPack,
        onSubmitVaultReauthPassword = viewModel::onSubmitVaultReauthPassword,
        onConfirmAdoptCloudFromSettings = viewModel::onConfirmAdoptCloudFromSettings,
        onCancelVaultReauth = viewModel::onCancelVaultReauth,
        onRetrySyncClick = viewModel::onRetrySyncAndIndexing,
        onNavigateToConnectors = onNavigateToConnectors,
        onOpenSubscription = openSubscription,
        snackbarHostState = snackbarHostState,
    )
}
