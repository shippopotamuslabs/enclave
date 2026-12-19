package com.browntowndev.enclave.feature.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
    onNavigateToCacConfigure: () -> Unit,
    onOpenSubscription: (() -> Unit)? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
    gitHubViewModel: GitHubConnectionViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val gitHubUiState by gitHubViewModel.uiState.collectAsStateWithLifecycle()
    // ENC-1024/ENC-1017: GitHub section only when signed in (null state renders no item).
    // Refresh keys on user id and on resume (reload after the browser flow); VM dedupes.
    val gitHubUserId = (uiState.home.auth as? AuthStateUi.Authenticated)?.user?.uid
    LaunchedEffect(gitHubUserId) {
        if (gitHubUserId != null) gitHubViewModel.refresh()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, gitHubUserId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && gitHubUserId != null) gitHubViewModel.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val openSubscription =
        onOpenSubscription ?: {
            context.startActivity(Intent(Intent.ACTION_VIEW, ENCLAVE_SUBSCRIBE_URL.toUri()))
        }

    LaunchedEffect(viewModel) {
        viewModel.snackbarMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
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
        onSetDefaultModel = { modelType, localId, apiId, ttsId, mediaId, liveVoiceId ->
            viewModel.onSetDefaultModel(
                modelType.toDomain(),
                localId?.let { LocalModelConfigurationId(it) },
                apiId?.let { ApiModelConfigurationId(it) },
                ttsId?.let { TtsProviderId(it) },
                mediaId?.let { MediaProviderId(it) },
                liveVoiceId?.let { LiveVoiceProviderId(it) },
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
        onNavigateToCacConfigure = onNavigateToCacConfigure,
        onSelectLocalModelAsset = viewModel::onSelectLocalModelAsset,
        onSelectLocalModelConfig = viewModel::onSelectLocalModelConfig,
        onDeleteLocalModelAsset = { viewModel.onDeleteLocalModelAsset(LocalModelId(it)) },
        onDeleteLocalModelConfig = { id -> viewModel.onDeleteLocalModelConfig(LocalModelConfigurationId(id), {}) },
        onConfirmDeletionWithReassignment = { localId, apiId, mediaId ->
            viewModel.onConfirmDeletionWithReassignment(
                localId?.let { LocalModelConfigurationId(it) },
                apiId?.let { ApiModelConfigurationId(it) },
                mediaId?.let { MediaProviderId(it) },
            )
        },
        onDismissDeletionSafety = viewModel::onDismissDeletionSafety,
        onDeleteModelPack = viewModel::onDeleteModelPack,
        onSubmitVaultReauthPassword = viewModel::onSubmitVaultReauthPassword,
        onConfirmAdoptCloudFromSettings = viewModel::onConfirmAdoptCloudFromSettings,
        onCancelVaultReauth = viewModel::onCancelVaultReauth,
        onRetrySyncClick = viewModel::onRetrySyncAndIndexing,
        gitHubSectionState = if (gitHubUserId != null) gitHubUiState else null,
        gitHubActions =
            GitHubSectionActions(
                onConnect = {
                    gitHubViewModel.onConnectClick { url ->
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                        } catch (error: ActivityNotFoundException) {
                            gitHubViewModel.onBrowserOpenFailed(error)
                        }
                    }
                },
                onDisconnect = gitHubViewModel::onDisconnectClick,
                onRetry = gitHubViewModel::refresh,
                onOpenInstallations = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, GITHUB_INSTALLATIONS_URL.toUri()))
                    } catch (@Suppress("SwallowedException") error: ActivityNotFoundException) {
                        // No browser available; the section stays on screen with its current state.
                    }
                },
            ),
        onOpenSubscription = openSubscription,
        snackbarHostState = snackbarHostState,
    )
}
