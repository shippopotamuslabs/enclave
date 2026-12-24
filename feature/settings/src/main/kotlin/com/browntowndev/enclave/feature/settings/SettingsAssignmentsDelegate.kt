package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.SetEnabledModelOutcome
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal class SettingsAssignmentsDelegate
    @Inject
    constructor(
        private val assignmentUseCases: SettingsAssignmentUseCases,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        fun onShowAssignmentDialog(
            assignmentState: MutableStateFlow<AssignmentDialogTransientState>,
            show: Boolean,
            modelType: ModelType?,
        ) {
            assignmentState.update { it.copy(isOpen = show, editingSlot = modelType) }
        }

        fun onSetDefaultModel(
            scope: CoroutineScope,
            assignmentState: MutableStateFlow<AssignmentDialogTransientState>,
            modelType: ModelType,
            target: DefaultModelTarget,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.model.default.set",
                    "Failed to set default model",
                    "Failed to update default model",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                assignmentUseCases
                    .setDefaultModel(
                        modelType = modelType,
                        target = target,
                    ).failureOrNull()
                    ?.let { throw it }
                onShowAssignmentDialog(assignmentState, false, null)
            }
        }

        fun onModelConfigurationTabChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            tab: ModelConfigurationTabUi,
        ) {
            enabledModelsTransient.update { it.copy(tab = tab, blockedMessage = null) }
        }

        fun onEnabledModelsSearchQueryChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            query: String,
        ) {
            enabledModelsTransient.update { it.copy(searchQuery = query, blockedMessage = null) }
        }

        fun onEnabledModelsLabChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            lab: String?,
        ) {
            enabledModelsTransient.update { it.copy(selectedLab = lab, blockedMessage = null) }
        }

        fun onEnabledModelsSortChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            sort: EnabledModelsSortUi,
        ) {
            enabledModelsTransient.update { it.copy(sort = sort, blockedMessage = null) }
        }

        /**
         * Toggles one catalog model through the allowlist use case (ENC-644).
         * The roster default-enabled ids seed an unseeded store as the
         * baseline (ENC-1042), so the first toggle never wipes other
         * models. A disable blocked by an active slot assignment surfaces
         * as [EnabledModelsTransientState.blockedMessage].
         */
        fun onToggleEnabledModel(
            scope: CoroutineScope,
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            modelId: String,
            enabled: Boolean,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.enabledModels.toggle",
                    "Failed to update enabled model",
                    "Failed to update enabled model",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val outcome =
                    assignmentUseCases.setModelEnabled(
                        modelId = modelId,
                        enabled = enabled,
                        baselineModelIds =
                            assignmentUseCases.observeProvidedRoster.current().defaultEnabledModelIds,
                    )
                enabledModelsTransient.update { current ->
                    when (outcome) {
                        is SetEnabledModelOutcome.BlockedByActiveAssignments ->
                            current.copy(
                                blockedMessage =
                                    "Reassign this model from " +
                                        "${sortedAssignedSlotLabels(outcome.assignedSlots).joinToString()} " +
                                        "first, then disable it.",
                            )
                        SetEnabledModelOutcome.InvalidModelId ->
                            current.copy(
                                blockedMessage = "Could not update this model.",
                            )
                        SetEnabledModelOutcome.Updated ->
                            current.copy(blockedMessage = null)
                    }
                }
            }
        }
    }
