package com.browntowndev.enclave.feature.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedModelRoutingUseCase
import com.browntowndev.enclave.application.usecase.provided.ObserveProvidedRosterUseCase
import com.browntowndev.enclave.application.usecase.provided.SaveProvidedModelRoutingUseCase
import com.browntowndev.enclave.core.ui.component.assignment.OpenRouterRoutingConfigurationUi
import com.browntowndev.enclave.core.ui.component.assignment.toAssignmentUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.core.ui.component.byok.OpenRouterModelEndpointUi
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.config.enforcePinningInvariant
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

internal const val PROVIDED_MODEL_SAVE_OPERATION = "settings.provided-model.save"
internal const val PROVIDED_MODEL_SAVE_FAILED_COPY = "Could not save provider settings. Try again."

private const val PROVIDED_MODEL_STATE_SHARING_TIMEOUT_MS = 5_000L

/** Presentation state for one Provided model detail screen (ENC-1077). */
@Immutable
data class ProvidedModelConfigureUiState(
    val modelId: String = "",
    val displayName: String = "",
    val priceLabel: String = "",
    val contextLabel: String = "",
    val capabilityLabel: String = "",
    val isFound: Boolean = false,
    val allProvidersDown: Boolean = false,
    val requiresDataCollection: Boolean = false,
    val endpoints: List<OpenRouterModelEndpointUi> = emptyList(),
    val routing: OpenRouterRoutingConfigurationUi = OpenRouterRoutingConfigurationUi(),
    val showProvidersSheet: Boolean = false,
)

/**
 * Destination-scoped ViewModel for the Provided model configure route
 * (ENC-1077). Resolves [modelId] from the merged catalog snapshot the
 * Enabled Models list already loaded; it never triggers a fetch on open.
 */
@HiltViewModel
internal class ProvidedModelConfigureViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        observeProvidedRoster: ObserveProvidedRosterUseCase,
        observeProvidedModelRouting: ObserveProvidedModelRoutingUseCase,
        private val saveProvidedModelRouting: SaveProvidedModelRoutingUseCase,
        private val errorHandler: ViewModelErrorHandler,
    ) : ViewModel() {
        // Trimmed once at read so the lookup key matches the stored key the
        // port implementations normalize to (see ProvidedModelRoutingPort).
        private val modelId: String = savedStateHandle.get<String>("modelId").orEmpty().trim()

        private val draftRouting = MutableStateFlow<OpenRouterRoutingConfigurationUi?>(null)
        private val showProvidersSheet = MutableStateFlow(false)

        val uiState: StateFlow<ProvidedModelConfigureUiState> =
            combine(
                observeProvidedRoster.observeCurrent(),
                observeProvidedModelRouting(),
                draftRouting,
                showProvidersSheet,
            ) { snapshot, routingByModelId, draft, showSheet ->
                val model = snapshot.roster.firstOrNull { it.modelId == modelId }
                val routing =
                    draft
                        ?: normalized(
                            (routingByModelId[modelId] ?: OpenRouterRoutingConfiguration())
                                .toAssignmentUi(),
                        )
                if (model == null) {
                    ProvidedModelConfigureUiState(
                        modelId = modelId,
                        routing = routing,
                        showProvidersSheet = showSheet,
                    )
                } else {
                    ProvidedModelConfigureUiState(
                        modelId = modelId,
                        displayName = model.displayName,
                        priceLabel =
                            formatPriceLabel(
                                model.promptUsdPerMillion,
                                model.completionUsdPerMillion,
                            ),
                        contextLabel = formatContextLabel(model.contextLength),
                        capabilityLabel =
                            capabilityLabelFor(model.isMultimodal, model.supportsReasoning),
                        isFound = true,
                        allProvidersDown = model.allProvidersDown,
                        requiresDataCollection = model.requiresDataCollection,
                        endpoints = model.endpoints.map { it.toUi() },
                        routing = routing,
                        showProvidersSheet = showSheet,
                    )
                }
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(PROVIDED_MODEL_STATE_SHARING_TIMEOUT_MS),
                initialValue = ProvidedModelConfigureUiState(modelId = modelId),
            )

        fun onRoutingChange(routing: OpenRouterRoutingConfigurationUi) {
            draftRouting.value = normalized(routing)
        }

        fun onShowProvidersSheet(show: Boolean) {
            showProvidersSheet.value = show
        }

        fun onSelectPreferredProvider(providerSlug: String?) {
            // Mirrors the BYOK sheet's updatedRouting: clearing the pin
            // restores fallbacks; selecting a slug pins with fallbacks off.
            val current = uiState.value.routing
            val updated =
                if (providerSlug.isNullOrBlank()) {
                    current.copy(preferredProvider = null, allowFallbacks = true)
                } else {
                    current.copy(preferredProvider = providerSlug, allowFallbacks = false)
                }
            onRoutingChange(updated)
        }

        fun save(onSuccess: () -> Unit = {}) {
            val routing = uiState.value.routing.toDomain()
            viewModelScope.launch {
                try {
                    saveProvidedModelRouting(modelId, routing)
                    onSuccess()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    errorHandler.handleSettingsFailure(
                        operationName = PROVIDED_MODEL_SAVE_OPERATION,
                        userMessage = PROVIDED_MODEL_SAVE_FAILED_COPY,
                        cause = error,
                        devMessage = "provided_model_save_failed",
                    )
                }
            }
        }

        private fun normalized(routing: OpenRouterRoutingConfigurationUi): OpenRouterRoutingConfigurationUi =
            routing.toDomain().enforcePinningInvariant().toAssignmentUi()
    }
