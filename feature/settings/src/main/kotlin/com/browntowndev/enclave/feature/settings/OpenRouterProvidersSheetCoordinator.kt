package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.SettingsApiProviderUseCases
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
import javax.inject.Inject

/**
 * OpenRouter endpoints sheet fetch for the BYOK editor, split out of
 * [ByokProvidersCoordinator] to keep it under the class-size gate.
 */
internal class OpenRouterProvidersSheetCoordinator
    @Inject
    constructor(
        private val apiProviderUseCases: SettingsApiProviderUseCases,
        private val loggingPort: LoggingPort,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) {
        fun onShowOpenRouterProvidersSheet(
            scope: CoroutineScope,
            apiState: MutableStateFlow<ApiProvidersTransientState>,
            show: Boolean,
            modelId: String = "",
            currentApiKey: String = "",
            credentialAlias: String? = null,
            baseUrl: String? = null,
            onShowSnackbar: (String) -> Unit = {},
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

            scope.launch {
                val startedMs = clock.currentTimeMillis()
                try {
                    val endpoints =
                        apiProviderUseCases.fetchOpenRouterModelEndpoints(
                            modelId = modelId,
                            currentApiKey = currentApiKey,
                            credentialAlias = credentialAlias,
                            baseUrl = baseUrl,
                        )
                    emitEndpointsFetchOutcome(startedMs, success = true)
                    apiState.update {
                        it.copy(
                            isLoadingEndpoints = false,
                            openRouterEndpoints = endpoints,
                            endpointFetchError = false,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emitEndpointsFetchOutcome(startedMs, success = false)
                    loggingPort.error("ByokProvidersCoordinator", "Failed to fetch OpenRouter model endpoints", e)
                    apiState.update {
                        it.copy(
                            isLoadingEndpoints = false,
                            endpointFetchError = true,
                        )
                    }
                    onShowSnackbar("Failed to fetch providers")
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
                    "ByokProvidersCoordinator",
                    "Failed to emit OpenRouter endpoints outcome: ${failure::class.simpleName}",
                )
            }
        }

        private companion object {
            const val OPERATION_NAME = "settings.provider.openrouter.endpoints"
        }
    }
