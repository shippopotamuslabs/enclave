package com.browntowndev.enclave.feature.chat

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.browntowndev.enclave.core.ui.cac.ProviderAuthCardActions
import com.browntowndev.enclave.core.ui.cac.openGitHubUrl
import kotlinx.coroutines.launch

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
