package com.browntowndev.enclave.feature.chat

import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.cac.GITHUB_INSTALLATIONS_URL
import com.browntowndev.enclave.core.ui.cac.GitHubRepoPickerActions
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCard
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardActions
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardCopy
import com.browntowndev.enclave.core.ui.cac.openGitHubUrl
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.download.InFeatureOptionalPackActions
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.artifactexport.ArtifactExportWizardContent
import com.browntowndev.enclave.feature.chat.stats.ChatStatsBottomSheet
import com.browntowndev.enclave.feature.chat.stats.ResponseStatsBottomSheet
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRoute(
    onNavigateToHistory: () -> Unit,
    onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
    onNewChat: () -> Unit,
    onNavigateToStudio: (ids: List<String>, uris: List<String>, types: List<String>, prompts: List<String>) -> Unit,
    onNavigateToSettings: () -> Unit = {},
    onNavigateToWorkbench: () -> Unit = {},
    onNavigateToWorkbenchReview: (String) -> Unit = {},
    onNavigateToWorkingDiff: (String) -> Unit = {},
    onNavigateToPullRequest: (String) -> Unit = {},
    navigationChatId: String? = null,
    onNavigateToImportedChat: (String) -> Unit = {},
    onSharedChatImportCancelled: () -> Unit = {},
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val shareChooserTitle = stringResource(R.string.chat_share_chooser_title)
    val chatIdFromNavigation = navigationChatId?.let { ChatId(it) } ?: viewModel.initialChatId

    LaunchedEffect(chatIdFromNavigation) {
        chatIdFromNavigation?.let(viewModel::onNavigationChatIdChanged)
    }

    ChatRouteEffects(
        viewModel = viewModel,
        shareChooserTitle = shareChooserTitle,
        onShowSnackbar = onShowSnackbar,
        onNavigateToImportedChat = onNavigateToImportedChat,
    )

    val exportSheet = uiState.artifactExportSheet

    uiState.cacSession.pendingStartConfirm?.let { confirm ->
        CacStartConfirmDialog(
            confirm = confirm,
            onConfirmed = { viewModel.onCacStartConfirmed() },
            onDismissed = { viewModel.onCacStartDismissed() },
        )
    }

    if (uiState.cacSession.pendingPaywall) {
        CacPaywallDialog(onDismiss = { viewModel.onCacPaywallDismissed() })
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val hasProviderAuthCard = uiState.cacSession.providerAuthCard != null
    DisposableEffect(lifecycleOwner, hasProviderAuthCard) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME && hasProviderAuthCard) {
                    viewModel.onProviderAuthResume()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ProviderAuthDialogIfPresent(
        authCard = uiState.cacSession.providerAuthCard,
        copy = providerAuthCopy(),
        actions =
            ProviderAuthCardActions(
                onConnect = {
                    viewModel.onProviderAuthConnectClick { url ->
                        openGitHubUrl(context, url, viewModel::onProviderAuthBrowserOpenFailed)
                    }
                },
                onRetry = viewModel::onProviderAuthRetry,
                onCancel = viewModel::onProviderAuthCancel,
                onContinue = viewModel::onProviderAuthContinue,
            ),
        onDismissRequest = viewModel::onProviderAuthDismiss,
    )

    uiState.pendingOutboundToolConfirmation?.let { pending ->
        OutboundToolConfirmationDialog(
            pending = pending,
            onApprove = { viewModel.onApproveOutboundToolConfirmation(it) },
            onDeny = { viewModel.onDenyOutboundToolConfirmation(it) },
        )
    }

    (uiState.shareState as? ShareState.PendingImportConfirmation)?.let { pendingImport ->
        SharedChatImportDialog(
            pendingImport = pendingImport,
            onConfirm = { viewModel.onConfirmSharedChatImport() },
            onCancel = {
                viewModel.onCancelSharedChatImport()
                onSharedChatImportCancelled()
            },
        )
    }

    ResponseStatsBottomSheet(
        state = uiState.responseStatsSheet,
        onDismiss = viewModel::dismissResponseStatsSheet,
    )

    ChatStatsBottomSheet(
        state = uiState.chatStatsSheet,
        onDismiss = viewModel::dismissChatStatsSheet,
    )

    ArtifactExportSheetIfVisible(
        sheet = exportSheet as? ArtifactExportSheetState.Visible,
        onDismiss = viewModel::dismissArtifactExportSheet,
        onSelectFormat = viewModel::onArtifactExportSelectFormat,
        onSelectDestination = viewModel::onArtifactExportSelectDestination,
        onBack = viewModel::onArtifactExportWizardBack,
        onNext = viewModel::onArtifactExportWizardNext,
        onConfirmExport = viewModel::onConfirmArtifactExport,
    )

    Box(modifier = Modifier.fillMaxSize()) {
        ChatScreen(
            uiState = uiState,
            onNavigateToHistory = onNavigateToHistory,
            onNewChat = {
                viewModel.createNewChat()
                onNewChat()
            },
            onSendMessage = { viewModel.onSendMessage() },
            onStopGenerating = viewModel::stopGeneration,
            onModeChange = viewModel::onModeChange,
            onOtherClick = viewModel::onOtherClick,
            onDismissModelOverrideSheet = viewModel::onDismissModelOverrideSheet,
            onModelOverrideSelected = viewModel::onModelOverrideSelected,
            onInputChange = viewModel::onInputChange,
            onUndoDictationCleanup = viewModel::onUndoDictationCleanup,
            onEditMessage = viewModel::onEditMessage,
            onPlayAudio = viewModel::onPlayTts,
            onPauseAudio = viewModel::onPauseTts,
            onImagesSelected = viewModel::onImagesSelected,
            onRemoveImage = viewModel::removeImage,
            onFileSelected = viewModel::onFileSelected,
            onClearFile = viewModel::clearSelectedFile,
            onShieldTap = {
                showShieldMessageIfBlocked(uiState.isGlobalInferenceBlocked) { message ->
                    onShowSnackbar(message, null, null)
                }
            },
            onMicClick = viewModel::onMicClick,
            onStartLiveVoice = viewModel::onStartLiveVoice,
            onEndLiveVoice = viewModel::onEndLiveVoice,
            onToggleLiveVoiceMute = viewModel::onToggleMute,
            onArtifactCardClick = { id, card -> viewModel.onArtifactCardClick(MessageId(id), card) },
            onNavigateToStudio = onNavigateToStudio,
            onShareClick = { viewModel.onShareClick(MessageId(it)) },
            onShareTurn = viewModel::onShareTurn,
            onShareFullChat = viewModel::onShareFullChat,
            onDismissShareSheet = viewModel::onDismissShareSheet,
            onStatsClick = { viewModel.onResponseStatsClick(MessageId(it)) },
            onViewChatStatsClick = viewModel::onChatStatsClick,
            onNavigateToSettings = onNavigateToSettings,
            onNavigateToWorkbench = { viewModel.onCacWorkbenchClick(onNavigateToWorkbench) },
            optionalPackActions =
                InFeatureOptionalPackActions(
                    onDownload = viewModel::onDownloadOptionalPack,
                    onDecline = viewModel::onDeclineOptionalPack,
                    onRepair = viewModel::onRepairOptionalPack,
                    onUnassign = viewModel::onUnassignBrokenOptionalPack,
                ),
            cacSessionActions =
                CacSessionActions(
                    onRemoteSessionClick = viewModel::onCacRemoteSessionClick,
                    onSessionStopClick = viewModel::onCacSessionStopClick,
                    onSessionBannerDismiss = viewModel::onCacSessionBannerDismiss,
                    onWorkingDiffClick = {
                        viewModel.onCacWorkingDiffClick(uiState.chatId, onNavigateToWorkingDiff)
                    },
                    onPullRequestClick = {
                        uiState.chatId?.let(onNavigateToPullRequest)
                    },
                    onChooserEnvironmentSelected = viewModel::onCacChooserEnvironmentSelected,
                    onChooserSearchQueryChange = viewModel::onCacChooserSearchQueryChange,
                    onFromGitHubClick = viewModel::onCacFromGitHubClick,
                    onRepoPickerBack = viewModel::onCacRepoPickerBack,
                    onRepoPickerContinueClick = viewModel::onCacRepoPickerContinueClick,
                    onManualEnvironmentClick = {
                        viewModel.onCacChooserDismiss()
                        viewModel.onCacWorkbenchClick(onNavigateToWorkbench)
                    },
                    repoPickerActions =
                        GitHubRepoPickerActions(
                            onRepositorySelected = viewModel::onCacChooserRepositorySelected,
                            onRetry = viewModel::onCacChooserRepoRetry,
                            onConnect = {
                                viewModel.onCacRepoConnectClick { url ->
                                    openGitHubUrl(context, url, viewModel::onCacRepoBrowserOpenFailed)
                                }
                            },
                            onOpenInstallations = { openGitHubUrl(context, GITHUB_INSTALLATIONS_URL) },
                        ),
                    onChooserStartClick = viewModel::onCacStartSessionClick,
                    onChooserDismiss = viewModel::onCacChooserDismiss,
                    onChooserResume = viewModel::onCacChooserResume,
                    onChooserRetryEnvironmentsLoad = viewModel::onCacChooserRetryEnvironmentsLoad,
                    onEnvironmentApprovalClick = { environmentName ->
                        viewModel.onCacEnvironmentApprovalHandled()
                        onNavigateToWorkbenchReview(environmentName)
                    },
                ),
        )
    }
}

private fun showShieldMessageIfBlocked(
    isBlocked: Boolean,
    onShowMessage: (String) -> Unit,
) {
    if (isBlocked) {
        onShowMessage("Procedural harm blocked – Inference is currently blocked")
    }
}

@Composable
private fun ChatRouteEffects(
    viewModel: ChatViewModel,
    shareChooserTitle: String,
    onShowSnackbar: (message: String, actionLabel: String?, onActionClick: (() -> Unit)?) -> Unit,
    onNavigateToImportedChat: (String) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(Unit) {
        launch {
            viewModel.shareUiEvents.collect { event ->
                handleShareUiEvent(event, context, shareChooserTitle, onNavigateToImportedChat)
            }
        }
        launch {
            viewModel.artifactExportMessages.collect { message ->
                onShowSnackbar(message, null, null)
            }
        }
        launch {
            viewModel.chatErrorMessages.collect { messageRes ->
                onShowSnackbar(resources.getString(messageRes), null, null)
            }
        }
    }
}

private fun handleShareUiEvent(
    event: ShareUiEvent,
    context: android.content.Context,
    shareChooserTitle: String,
    onNavigateToImportedChat: (String) -> Unit,
) {
    when (event) {
        is ShareUiEvent.OpenShareSheet -> {
            val intent =
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, event.shareUrl)
                }
            context.startActivity(
                Intent.createChooser(intent, shareChooserTitle),
            )
        }
        is ShareUiEvent.ImportedChat -> onNavigateToImportedChat(event.chatId)
    }
}

@Composable
private fun CacStartConfirmDialog(
    confirm: CacSessionStartConfirmUi,
    onConfirmed: () -> Unit,
    onDismissed: () -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = onDismissed,
        title = { Text(text = stringResource(R.string.cac_confirm_title)) },
        text = {
            Text(
                text =
                    if (confirm.project.isNotBlank()) {
                        stringResource(R.string.cac_confirm_body, confirm.environment, confirm.project)
                    } else {
                        stringResource(R.string.cac_confirm_body_no_project, confirm.environment)
                    },
            )
        },
        confirmButton = {
            EnclaveTextButton(
                text = stringResource(R.string.cac_confirm_action),
                onClick = onConfirmed,
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = stringResource(R.string.cac_confirm_cancel),
                onClick = onDismissed,
            )
        },
    )
}

@Composable
private fun providerAuthCopy(): ProviderAuthCardCopy {
    val resources = LocalResources.current
    return ProviderAuthCardCopy(
        title = stringResource(R.string.provider_auth_github_title),
        waitingBody = stringResource(R.string.provider_auth_github_waiting),
        waitingBrowserBody = stringResource(R.string.provider_auth_github_waiting_browser),
        failedBody = stringResource(R.string.provider_auth_github_failed),
        connectAction = stringResource(R.string.provider_auth_github_connect),
        retryAction = stringResource(R.string.provider_auth_github_retry),
        cancelAction = stringResource(R.string.provider_auth_github_cancel),
        continueAction = stringResource(R.string.provider_auth_github_continue),
        connectedSummary = { login, count ->
            resources.getString(R.string.provider_auth_github_connected, login, count)
        },
    )
}

@Composable
private fun ProviderAuthDialogIfPresent(
    authCard: com.browntowndev.enclave.core.ui.cac.ProviderAuthCardUiState?,
    copy: ProviderAuthCardCopy,
    actions: ProviderAuthCardActions,
    onDismissRequest: () -> Unit,
) {
    if (authCard == null) return
    Dialog(onDismissRequest = onDismissRequest) {
        ProviderAuthCard(
            state = authCard,
            copy = copy,
            actions = actions,
        )
    }
}

@Composable
private fun OutboundToolConfirmationDialog(
    pending: OutboundToolConfirmationUi,
    onApprove: (String) -> Unit,
    onDeny: (String) -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = { onDeny(pending.requestId) },
        title = { Text(text = stringResource(R.string.outbound_tool_confirm_title)) },
        text = {
            Text(
                text = stringResource(R.string.outbound_tool_confirm_body, pending.toolName),
            )
        },
        confirmButton = {
            EnclaveTextButton(
                text = stringResource(R.string.outbound_tool_confirm_allow),
                onClick = { onApprove(pending.requestId) },
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = stringResource(R.string.outbound_tool_confirm_block),
                onClick = { onDeny(pending.requestId) },
            )
        },
    )
}

@Composable
private fun SharedChatImportDialog(
    pendingImport: ShareState.PendingImportConfirmation,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    EnclaveAlertDialog(
        onDismissRequest = { if (!pendingImport.isImporting) onCancel() },
        title = { Text(text = stringResource(R.string.shared_chat_import_confirm_title)) },
        text = {
            Text(
                text = stringResource(R.string.shared_chat_import_confirm_body, pendingImport.messageCount),
            )
        },
        confirmButton = {
            EnclaveTextButton(
                text = stringResource(R.string.shared_chat_import_confirm_action),
                onClick = onConfirm,
                enabled = !pendingImport.isImporting,
            )
        },
        dismissButton = {
            EnclaveTextButton(
                text = stringResource(R.string.shared_chat_import_cancel_action),
                onClick = onCancel,
                enabled = !pendingImport.isImporting,
            )
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtifactExportSheetIfVisible(
    sheet: ArtifactExportSheetState.Visible?,
    onDismiss: () -> Unit,
    onSelectFormat: (WizardExportFormat) -> Unit,
    onSelectDestination: (WizardExportDestination) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onConfirmExport: () -> Unit,
) {
    if (sheet == null) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        ArtifactExportWizardContent(
            state = sheet,
            onDismiss = onDismiss,
            onSelectFormat = onSelectFormat,
            onSelectDestination = onSelectDestination,
            onBack = onBack,
            onNext = onNext,
            onConfirmExport = onConfirmExport,
        )
    }
}
