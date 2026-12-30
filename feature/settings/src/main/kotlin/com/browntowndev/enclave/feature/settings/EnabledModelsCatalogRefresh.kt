package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Sets RefreshFailed unless a toggle block (or other reason) is already showing. */
internal fun markRefreshFailedIfUnblocked(
    enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
) {
    enabledModelsTransient.update { current ->
        if (
            current.blockedMessage == null || current.blockedMessage == EnabledModelsBlockedReason.RefreshFailed
        ) {
            current.copy(blockedMessage = EnabledModelsBlockedReason.RefreshFailed)
        } else {
            current
        }
    }
}

/** Clears RefreshFailed on success, leaving any toggle block untouched. */
internal fun clearRefreshFailedIfPresent(
    enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
) {
    enabledModelsTransient.update { current ->
        if (current.blockedMessage == EnabledModelsBlockedReason.RefreshFailed) {
            current.copy(blockedMessage = null)
        } else {
            current
        }
    }
}

internal enum class CatalogRefreshOutcome {
    Refreshed,
    Failed,
    Unchanged,
}

internal data class CatalogRefreshSpec(
    val tag: String,
    val failureTitle: String,
    val failureMessage: String,
)

internal fun runCatalogRefresh(
    scope: CoroutineScope,
    errorHandler: ViewModelErrorHandler,
    enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
    spec: CatalogRefreshSpec,
    refresh: suspend () -> CatalogRefreshOutcome,
) {
    scope.launch(
        errorHandler.settingsCoroutineExceptionHandler(
            operationName = spec.tag,
            devMessage = spec.failureTitle,
            userMessage = spec.failureMessage,
        ),
    ) {
        when (refresh()) {
            CatalogRefreshOutcome.Refreshed -> clearRefreshFailedIfPresent(enabledModelsTransient)
            CatalogRefreshOutcome.Failed -> markRefreshFailedIfUnblocked(enabledModelsTransient)
            CatalogRefreshOutcome.Unchanged -> Unit
        }
    }
}
