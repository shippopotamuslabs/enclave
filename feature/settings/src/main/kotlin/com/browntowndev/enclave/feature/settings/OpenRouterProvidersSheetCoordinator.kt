package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.error.OperationOutcomeEmitter
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// ByokProvidersCoordinator is the composition root that constructs this
// sub-coordinator manually, so it declares no @Inject constructor.
internal class OpenRouterProvidersSheetCoordinator(
    private val operationOutcomeEmitter: OperationOutcomeEmitter,
    private val clock: Clock,
) {
    fun onShowOpenRouterProvidersSheet(
        scope: CoroutineScope,
        apiState: MutableStateFlow<ApiProvidersTransientState>,
        show: Boolean,
        modelId: String = "",
    ) {
        if (!show) {
            apiState.update { it.copy(isOpenRouterProvidersSheetOpen = false) }
            return
        }

        if (modelId.isBlank()) {
            return
        }

        apiState.update {
            it.copy(
                isOpenRouterProvidersSheetOpen = true,
                isLoadingEndpoints = true,
                endpointFetchError = false,
            )
        }

        // ENC-1168 (F7): the OpenRouter endpoints leg was deleted with
        // the direct catalog fetches; the sheet now always shows the
        // empty state. Telemetry outcome emission is retained.
        scope.launch {
            val startedMs = clock.currentTimeMillis()
            operationOutcomeEmitter.emitSuccess(
                tag = TAG,
                warningPrefix = "Failed to emit OpenRouter endpoints outcome",
                operationName = OPERATION_NAME,
                startedMs = startedMs,
            )
            apiState.update {
                it.copy(
                    isLoadingEndpoints = false,
                    openRouterEndpoints = emptyList(),
                    endpointFetchError = false,
                )
            }
        }
    }

    private companion object {
        const val TAG = "OpenRouterProvidersSheetCoordinator"
        const val OPERATION_NAME = "settings.provider.openrouter.endpoints"
    }
}
