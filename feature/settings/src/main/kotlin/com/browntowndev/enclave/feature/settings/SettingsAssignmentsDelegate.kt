package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.SetByokModelEnabledOutcome
import com.browntowndev.enclave.domain.model.config.SetEnabledModelOutcome
import com.browntowndev.enclave.domain.model.config.SetLocalModelEnabledOutcome
import com.browntowndev.enclave.domain.model.config.SetProvidedMediaModelEnabledOutcome
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

// ENC-943 (TooManyFunctions, LargeClass): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions", "LargeClass")
internal class SettingsAssignmentsDelegate
    @Inject
    constructor(
        private val assignmentUseCases: SettingsAssignmentUseCases,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        private val mediaSearchCoordinator = MediaCatalogSearchCoordinator()
        fun onShowAssignmentDialog(
            assignmentState: MutableStateFlow<AssignmentDialogTransientState>,
            show: Boolean,
            modelType: ModelType?,
        ) {
            assignmentState.update { it.copy(isOpen = show, editingSlot = modelType, errorMessage = null) }
        }

        /**
         * Persists [target] for [modelType] through the shared assignment
         * use case (ENC-1311). A failure keeps the sheet open, leaves the
         * previous assignment in place, records the failure at this
         * boundary, and shows a role-named message inside the sheet — the
         * app snackbar renders under the modal sheet window, so a
         * sheet-action failure must surface in the sheet itself.
         */
        fun onSetDefaultModel(
            scope: CoroutineScope,
            assignmentState: MutableStateFlow<AssignmentDialogTransientState>,
            modelType: ModelType,
            target: DefaultModelTarget,
        ) {
            scope.launch {
                val failure =
                    try {
                        assignmentUseCases
                            .setDefaultModel(
                                modelType = modelType,
                                target = target,
                            ).failureOrNull()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        e
                    }
                if (failure == null) {
                    onShowAssignmentDialog(assignmentState, false, null)
                } else {
                    val message = "Failed to update ${modelType.displayName()} model"
                    errorHandler.handleSettingsFailure(
                        operationName = "settings.model.default.set",
                        userMessage = message,
                        cause = failure,
                        devMessage = "Failed to set ${modelType.displayName()} model",
                    )
                    assignmentState.update { it.copy(errorMessage = message) }
                }
            }
        }

        /** Applies [transform] and clears any blocked message in one atomic update (ENC-1075 R2-6). */
        private fun updateEnabledModelsTransient(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            transform: (EnabledModelsTransientState) -> EnabledModelsTransientState,
        ) {
            enabledModelsTransient.update { transform(it).copy(blockedMessage = null) }
        }

        /** Clears a stale blocked message on Enabled Models page entry (ENC-1162). */
        fun onEnabledModelsEntered(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
        ) = updateEnabledModelsTransient(enabledModelsTransient) { it }

        fun onEnabledModelsSourceTabChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            sourceTab: EnabledModelsSourceTabUi,
        ) = updateEnabledModelsTransient(enabledModelsTransient) { withSourceTabClampedSort(it, sourceTab) }

        fun onEnabledModelsSearchQueryChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            query: String,
        ) = updateEnabledModelsTransient(enabledModelsTransient) { it.copy(searchQuery = query) }

        fun onEnabledModelsLabToggle(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            labs: List<String>,
            lab: String,
        ) = updateEnabledModelsTransient(enabledModelsTransient) { transient ->
            val base = (transient.selectedLabs ?: labs.toSet()).intersect(labs.toSet())
            val toggled = if (lab in base) base - lab else base + lab
            transient.copy(selectedLabs = toggled)
        }

        fun onEnabledModelsSelectAllLabs(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            labs: List<String>,
            selectAll: Boolean,
        ) = updateEnabledModelsTransient(enabledModelsTransient) { transient ->
            transient.copy(selectedLabs = if (selectAll) labs.toSet() else emptySet())
        }

        fun onEnabledModelsAvailableOnlyChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            availableOnly: Boolean,
        ) = updateEnabledModelsTransient(enabledModelsTransient) { it.copy(availableOnly = availableOnly) }

        fun onEnabledModelsEnabledOnlyChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            enabledOnly: Boolean,
        ) = updateEnabledModelsTransient(enabledModelsTransient) { it.copy(enabledOnly = enabledOnly) }

        /** Sets the Enabled Models sort option from the sort sheet (ENC-1075). */
        fun onEnabledModelsSortSelection(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            option: EnabledModelsSortOptionUi,
        ) = updateEnabledModelsTransient(enabledModelsTransient) { it.copy(sortOption = option) }

        fun onMediaSearchQueryChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>, query: String,
        ) = updateEnabledModelsTransient(enabledModelsTransient) { it.copy(mediaSearch = it.mediaSearch.copy(query = query)) }

        fun onMediaSearchCategoryChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>, category: String?,
        ) = updateEnabledModelsTransient(enabledModelsTransient) { it.copy(mediaSearch = it.mediaSearch.copy(category = category)) }

        fun onMediaSearchStatusFilterChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>, statusFilter: String,
        ) = updateEnabledModelsTransient(enabledModelsTransient) { it.copy(mediaSearch = it.mediaSearch.copy(statusFilter = statusFilter)) }

        fun onRetryEnabledModelsCatalog(
            scope: CoroutineScope,
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
        ) {
            refreshEnabledModelsCatalog(
                scope,
                enabledModelsTransient,
                forceRefresh = false,
                handlerTag = "settings.enabledModels.retryCatalog",
            )
        }

        /** Force-refreshes the live catalog behind the Last fetched line (ENC-1075). */
        fun onRefreshEnabledModelsCatalog(
            scope: CoroutineScope,
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
        ) {
            refreshEnabledModelsCatalog(
                scope,
                enabledModelsTransient,
                forceRefresh = true,
                handlerTag = "settings.enabledModels.refreshCatalog",
            )
        }

        private fun refreshEnabledModelsCatalog(
            scope: CoroutineScope,
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            forceRefresh: Boolean,
            handlerTag: String,
        ) {
            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    handlerTag,
                    "Failed to load models",
                    "Couldn't reload the model catalog.",
                ),
            ) {
                val refreshed =
                    assignmentUseCases.observeProvidedRoster.refresh(forceRefresh = forceRefresh)
                // The port never throws on a transport failure and keeps the
                // Loaded catalog, so a forced refresh must surface its
                // outcome here (ENC-1075 R2-7). Retry from Failed keeps its
                // existing behavior: the failed card already explains it.
                if (forceRefresh && !refreshed) {
                    enabledModelsTransient.update {
                        it.copy(blockedMessage = EnabledModelsBlockedReason.RefreshFailed)
                    }
                }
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
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.enabledModels.toggle",
                    "Failed to update enabled model",
                    "Failed to update enabled model",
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
                                    EnabledModelsBlockedReason.ToggleBlocked(
                                        "Reassign this model from " +
                                            "${sortedAssignedSlotLabels(outcome.assignedSlots).joinToString()} " +
                                            "first, then disable it.",
                                    ),
                            )
                        SetEnabledModelOutcome.InvalidModelId ->
                            current.copy(
                                blockedMessage = EnabledModelsBlockedReason.ToggleBlocked("Could not update this model."),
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
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.enabledModels.byokToggle",
                    "Failed to update enabled model",
                    "Failed to update enabled model",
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
                                    EnabledModelsBlockedReason.ToggleBlocked(
                                        "Reassign this model from " +
                                            "${sortedAssignedSlotLabels(outcome.assignedSlots).joinToString()} " +
                                            "first, then disable it.",
                                    ),
                            )
                        SetByokModelEnabledOutcome.InvalidModelId ->
                            current.copy(
                                blockedMessage = EnabledModelsBlockedReason.ToggleBlocked("Could not update this model."),
                            )
                        SetByokModelEnabledOutcome.Updated ->
                            current.copy(blockedMessage = null)
                    }
                }
            }
        }

        /** Re-fetches the live Fal catalog for the Media tab (ENC-1158). */
        fun onRetryProvidedMediaCatalog(
            scope: CoroutineScope,
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
        ) = refreshProvidedMediaCatalog(
            scope,
            assignmentUseCases.observeProvidedMediaCatalog,
            errorHandler,
            enabledModelsTransient,
        )

        fun onMediaSearchSubmit(
            scope: CoroutineScope,
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
        ) = mediaSearchCoordinator.submit(scope, assignmentUseCases.observeProvidedMediaCatalog, errorHandler, enabledModelsTransient)

        /**
         * Toggles one provided media model through its allowlist use case
         * (ENC-1158). The currently visible Fal catalog ids seed an unseeded
         * store as the baseline in the same atomic write.
         */
        fun onToggleProvidedMediaModelEnabled(
            scope: CoroutineScope,
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            modelId: String,
            enabled: Boolean,
        ) {
            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.enabledModels.mediaToggle",
                    "Failed to update enabled model",
                    "Failed to update enabled model",
                ),
            ) {
                val outcome =
                    assignmentUseCases.setProvidedMediaModelEnabled.setOverride(
                        modelId = modelId,
                        enabled = enabled,
                    )
                enabledModelsTransient.update { current ->
                    when (outcome) {
                        SetProvidedMediaModelEnabledOutcome.InvalidModelId ->
                            current.copy(blockedMessage = EnabledModelsBlockedReason.ToggleBlocked("Could not update this model."))
                        SetProvidedMediaModelEnabledOutcome.Updated ->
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
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.enabledModels.localToggle",
                    "Failed to update enabled model",
                    "Failed to update enabled model",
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
                                    EnabledModelsBlockedReason.ToggleBlocked(
                                        "Reassign this model from " +
                                            "${sortedAssignedSlotLabels(outcome.assignedSlots).joinToString()} " +
                                            "first, then disable it.",
                                    ),
                            )
                        SetLocalModelEnabledOutcome.InvalidModelId ->
                            current.copy(
                                blockedMessage = EnabledModelsBlockedReason.ToggleBlocked("Could not update this model."),
                            )
                        SetLocalModelEnabledOutcome.Updated ->
                            current.copy(blockedMessage = null)
                    }
                }
            }
        }
    }
