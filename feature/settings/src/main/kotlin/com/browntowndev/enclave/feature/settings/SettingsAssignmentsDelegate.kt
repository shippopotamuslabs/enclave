package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.SetByokModelEnabledOutcome
import com.browntowndev.enclave.domain.model.config.SetEnabledModelOutcome
import com.browntowndev.enclave.domain.model.config.SetLocalModelEnabledOutcome
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// ENC-943 (TooManyFunctions, 12 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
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

        fun onEnabledModelsAvailableOnlyChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            availableOnly: Boolean,
        ) {
            enabledModelsTransient.update { it.copy(availableOnly = availableOnly, blockedMessage = null) }
        }

        /**
         * Re-tapping the active sort field toggles its direction; tapping a
         * different field selects it at its default direction (ENC-1075).
         */
        fun onEnabledModelsSortChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            sort: EnabledModelsSortUi,
        ) {
            enabledModelsTransient.update { current ->
                if (current.sort == sort) {
                    val toggled =
                        if (current.sortDirection == EnabledModelsSortDirectionUi.ASCENDING) {
                            EnabledModelsSortDirectionUi.DESCENDING
                        } else {
                            EnabledModelsSortDirectionUi.ASCENDING
                        }
                    current.copy(sortDirection = toggled, blockedMessage = null)
                } else {
                    current.copy(sort = sort, sortDirection = sort.defaultDirection(), blockedMessage = null)
                }
            }
        }

        fun onRetryEnabledModelsCatalog(scope: CoroutineScope) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.enabledModels.retryCatalog",
                    "Failed to load models",
                    "Couldn't reload the model catalog.",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                assignmentUseCases.observeProvidedRoster.refresh()
            }
        }

        /** Force-refreshes the live catalog behind the Last fetched line (ENC-1075). */
        fun onRefreshEnabledModelsCatalog(scope: CoroutineScope) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.enabledModels.refreshCatalog",
                    "Failed to load models",
                    "Couldn't reload the model catalog.",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                assignmentUseCases.observeProvidedRoster.refresh(forceRefresh = true)
            }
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

        /**
         * Toggles one OpenRouter BYOK configuration through the BYOK allowlist
         * use case (ENC-1045). The use case seeds an unseeded store from the
         * visible OpenRouter configurations in the same atomic write.
         */
        fun onToggleByokModelEnabled(
            scope: CoroutineScope,
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            configId: String,
            enabled: Boolean,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.enabledModels.byokToggle",
                    "Failed to update enabled model",
                    "Failed to update enabled model",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val outcome =
                    assignmentUseCases.setByokModelEnabled(
                        configId = configId,
                        enabled = enabled,
                    )
                enabledModelsTransient.update { current ->
                    when (outcome) {
                        is SetByokModelEnabledOutcome.BlockedByActiveAssignments ->
                            current.copy(
                                blockedMessage =
                                    "Reassign this model from " +
                                        "${sortedAssignedSlotLabels(outcome.assignedSlots).joinToString()} " +
                                        "first, then disable it.",
                            )
                        SetByokModelEnabledOutcome.InvalidModelId ->
                            current.copy(
                                blockedMessage = "Could not update this model.",
                            )
                        SetByokModelEnabledOutcome.Updated ->
                            current.copy(blockedMessage = null)
                    }
                }
            }
        }

        /**
         * Toggles one local configuration through the local allowlist use case
         * (ENC-1045), mirroring [onToggleByokModelEnabled].
         */
        fun onToggleLocalModelEnabled(
            scope: CoroutineScope,
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            configId: String,
            enabled: Boolean,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.enabledModels.localToggle",
                    "Failed to update enabled model",
                    "Failed to update enabled model",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                val outcome =
                    assignmentUseCases.setLocalModelEnabled(
                        configId = configId,
                        enabled = enabled,
                    )
                enabledModelsTransient.update { current ->
                    when (outcome) {
                        is SetLocalModelEnabledOutcome.BlockedByActiveAssignments ->
                            current.copy(
                                blockedMessage =
                                    "Reassign this model from " +
                                        "${sortedAssignedSlotLabels(outcome.assignedSlots).joinToString()} " +
                                        "first, then disable it.",
                            )
                        SetLocalModelEnabledOutcome.InvalidModelId ->
                            current.copy(
                                blockedMessage = "Could not update this model.",
                            )
                        SetLocalModelEnabledOutcome.Updated ->
                            current.copy(blockedMessage = null)
                    }
                }
            }
        }
    }
