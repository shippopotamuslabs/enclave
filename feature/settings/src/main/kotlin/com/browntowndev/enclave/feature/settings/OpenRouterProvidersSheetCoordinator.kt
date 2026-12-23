package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

// ByokProvidersCoordinator is the composition root that constructs this
// sub-coordinator manually, so it declares no @Inject constructor.
internal class OpenRouterProvidersSheetCoordinator(
        private val loggingPort: LoggingPort,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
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
                emitEndpointsFetchOutcome(startedMs, success = true)
                apiState.update {
                    it.copy(
                        isLoadingEndpoints = false,
                        openRouterEndpoints = emptyList(),
                        endpointFetchError = false,
                    )
                }
            }
        }

        private suspend fun emitEndpointsFetchOutcome(
            startedMs: Long,
            success: Boolean,
        ) {
            val nowMs = clock.currentTimeMillis()
            val outcome =
                if (success) {
                    OperationOutcome(
                        eventId = UUID.randomUUID().toString(),
                        timestampMs = nowMs,
                        operationName = OPERATION_NAME,
                        outcome = OperationOutcomeKind.SUCCESS,
                        latencyMs = (nowMs - startedMs).coerceAtLeast(0L),
                    )
                } else {
                    OperationOutcome(
                        eventId = UUID.randomUUID().toString(),
                        timestampMs = nowMs,
                        operationName = OPERATION_NAME,
                        outcome = OperationOutcomeKind.FAILURE,
                        failureClass = FailureClassification.EXPECTED,
                        errorType = OperationErrorType.UNKNOWN,
                        errorMessage = "openrouter_endpoints_failed",
                        latencyMs = (nowMs - startedMs).coerceAtLeast(0L),
                    )
                }
            suspendRunCatching {
                emitOperationOutcomeUseCase(outcome)
            }.exceptionOrNull()?.let { failure ->
                loggingPort.warning(
                    TAG,
                    "Failed to emit OpenRouter endpoints outcome: ${failure::class.simpleName}",
                )
            }
        }

        private companion object {
            const val TAG = "OpenRouterProvidersSheetCoordinator"
            const val OPERATION_NAME = "settings.provider.openrouter.endpoints"
        }
    }
