package com.browntowndev.enclave.feature.download

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Route host for the model download destination (ENC-891): the only
 * composable in this feature that binds [DownloadViewModel]. It owns the
 * ViewModel lifecycle forwarding and state collection, and renders the
 * pure [ModelDownloadScreen] with state + callbacks.
 */
@Composable
fun ModelDownloadRoute(
    modelsResult: DownloadModelsResultUi?,
    errorMessage: String? = null,
    onReady: () -> Unit = {},
    refreshDownloadPlan: DownloadPlanRefresher? = null,
    viewModel: DownloadViewModel =
        hiltViewModel<DownloadViewModel, DownloadViewModel.Factory>(
            key = modelsResult?.viewModelKey() ?: "no-models-result",
            creationCallback = { factory ->
                val safeModelsResult = modelsResult.toDomainOrFallback()
                factory.create(
                    safeModelsResult,
                    errorMessage,
                    autoStartDownloads = true,
                    refreshDownloadPlan = refreshDownloadPlan,
                )
            },
        ),
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // Track lifecycle for foreground state to prevent race condition with WorkManager foreground service
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> viewModel.onAppForegrounded()
                    Lifecycle.Event.ON_PAUSE -> viewModel.onAppBackgrounded()
                    else -> {}
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState == Lifecycle.State.RESUMED) {
            viewModel.onAppForegrounded()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    ModelDownloadScreen(
        uiState = uiState,
        actions =
            DownloadActions(
                onReady = onReady,
                onSchedulePendingDownloadCheck = viewModel::schedulePendingDownloadCheck,
                onPauseDownloads = viewModel.transportActions::pauseDownloads,
                onResumeDownloads = viewModel.transportActions::resumeDownloads,
                onCancelDownloads = viewModel.transportActions::cancelDownloads,
                onRetryFailed = viewModel::retryFailed,
                onWifiOnlyChange = viewModel::setWifiOnly,
                onDownloadOnMobileData = viewModel::downloadOnMobileData,
                onDownloadOptionalPack = viewModel.optionalPackActions::downloadOptionalPack,
                onRetryOptionalPack = viewModel.optionalPackActions::retryOptionalPack,
                onSkipOptionalPack = viewModel.optionalPackActions::requestSkipOptionalPack,
                onSetRememberSkipDecision = viewModel.optionalPackActions::setRememberSkipDecision,
                onConfirmSkipOptionalPack = viewModel.optionalPackActions::confirmSkipOptionalPack,
                onDismissSkipOptionalPackSheet = viewModel.optionalPackActions::dismissSkipOptionalPackSheet,
            ),
    )
}
