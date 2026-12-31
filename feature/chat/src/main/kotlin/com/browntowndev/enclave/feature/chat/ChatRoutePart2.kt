package com.browntowndev.enclave.feature.chat

import android.content.Intent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCard
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardActions
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardCopy
import com.browntowndev.enclave.core.ui.cac.openGitHubUrl
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import kotlinx.coroutines.launch

@Composable
internal fun ChatPendingDialogsHost(
    viewModel: ChatViewModel,
    uiState: ChatUiState,
    onSharedChatImportCancelled: () -> Unit,
) {
    uiState.pendingOutboundToolConfirmation?.let { pending ->
        OutboundToolConfirmationDialog(
            pending = pending,
            onApprove = { viewModel.chatGenerationActions.onApproveOutboundToolConfirmation(it) },
            onDeny = { viewModel.chatGenerationActions.onDenyOutboundToolConfirmation(it) },
        )
    }
    (uiState.shareState as? ShareState.PendingImportConfirmation)?.let { pendingImport ->
        SharedChatImportDialog(
            pendingImport = pendingImport,
            onConfirm = { viewModel.chatShareActions.onConfirmSharedChatImport() },
            onCancel = {
                viewModel.chatShareActions.onCancelSharedChatImport()
                onSharedChatImportCancelled()
            },
        )
    }
}

@Composable
internal fun ChatProviderAuthResumeEffect(
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    hasProviderAuthCard: Boolean,
    onResume: () -> Unit,
) {
    DisposableEffect(lifecycleOwner, hasProviderAuthCard) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME && hasProviderAuthCard) {
                    onResume()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

internal fun chatProviderAuthActions(
    viewModel: ChatViewModel,
    context: android.content.Context,
): ProviderAuthCardActions =
    ProviderAuthCardActions(
        onConnect = {
            viewModel.providerAuthActions.onProviderAuthConnectClick { url ->
                openGitHubUrl(context, url, viewModel.providerAuthActions::onProviderAuthBrowserOpenFailed)
            }
        },
        onRetry = viewModel.providerAuthActions::onProviderAuthRetry,
        onCancel = viewModel.providerAuthActions::onProviderAuthCancel,
        onContinue = viewModel.providerAuthActions::onProviderAuthContinue,
    )

internal fun showShieldMessageIfBlocked(
    isBlocked: Boolean,
    onShowMessage: (String) -> Unit,
) {
    if (isBlocked) {
        onShowMessage("Procedural harm blocked – Inference is currently blocked")
    }
}

@Composable
internal fun ChatRouteEffects(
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

internal fun handleShareUiEvent(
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
internal fun CacStartConfirmDialog(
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
internal fun providerAuthCopy(): ProviderAuthCardCopy {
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
internal fun ProviderAuthDialogIfPresent(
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
internal fun OutboundToolConfirmationDialog(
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
