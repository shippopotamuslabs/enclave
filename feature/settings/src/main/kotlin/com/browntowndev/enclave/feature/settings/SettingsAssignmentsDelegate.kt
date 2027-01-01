package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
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

// ENC-1438 (TooManyFunctions): assignments facade (default-model set/show dialog, enabled-models toggles/search/lab/sort, media picker materialization) called as one surface by SettingsViewModel and ModelConfigurationViewModel; extraction would scatter the assignment lifecycle across delegates
// ENC-1060 (LargeClass): Large cohesive component surface over delegated logic.; grouping rejected: splitting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("LargeClass", "TooManyFunctions")
internal class SettingsAssignmentsDelegate
    @Inject
    constructor(
        private val assignmentUseCases: SettingsAssignmentUseCases,
        private val errorHandler: ViewModelErrorHandler,
        private val assignmentHolder: AssignmentStateHolder,
    ) {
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
                    onShowAssignmentDialog(assignmentState = assignmentState, show = false, modelType = null)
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
        fun onEnabledModelsEntered(enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>) =
            updateEnabledModelsTransient(enabledModelsTransient) { it }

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

        /** Media-search query edit (ENC-1158); clears any blocked message like every Enabled Models edit. */
        fun onMediaSearchQueryChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            query: String,
        ) = updateEnabledModelsTransient(enabledModelsTransient) {
            it.copy(mediaSearch = it.mediaSearch.copy(query = query))
        }

        /** Media-search category edit (ENC-1158); clears any blocked message like every Enabled Models edit. */
        fun onMediaSearchCategoryChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            category: String?,
        ) = updateEnabledModelsTransient(enabledModelsTransient) {
            it.copy(mediaSearch = it.mediaSearch.copy(category = category))
        }

        /** Media-search status-filter edit (ENC-1158); clears any blocked message like every Enabled Models edit. */
        fun onMediaSearchStatusFilterChange(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            statusFilter: String,
        ) = updateEnabledModelsTransient(enabledModelsTransient) {
            it.copy(mediaSearch = it.mediaSearch.copy(statusFilter = statusFilter))
        }

        /** Submits the explicit Fal search through the holder-owned coordinator (ENC-1158). */
        fun onMediaSearchSubmit(
            scope: CoroutineScope,
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
        ) {
            require(enabledModelsTransient === assignmentHolder.enabledModelsTransient) {
                "Media search must target the holder-owned transient flow."
            }
            assignmentHolder.submitMediaSearch(scope)
        }

        /** Sets the Enabled Models sort option from the sort sheet (ENC-1075). */
        fun onEnabledModelsSortSelection(
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            option: EnabledModelsSortOptionUi,
        ) = updateEnabledModelsTransient(enabledModelsTransient) { it.copy(sortOption = option) }

        fun onRetryEnabledModelsCatalog(
            scope: CoroutineScope,
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
        ) {
            refreshEnabledModelsCatalog(
                scope = scope,
                enabledModelsTransient = enabledModelsTransient,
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
                scope = scope,
                enabledModelsTransient = enabledModelsTransient,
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
            runCatalogRefresh(
                scope = scope,
                errorHandler = errorHandler,
                enabledModelsTransient = enabledModelsTransient,
                spec =
                    CatalogRefreshSpec(
                        tag = handlerTag,
                        failureTitle = "Failed to load models",
                        failureMessage = "Couldn't reload the model catalog.",
                    ),
            ) {
                // The port never throws on a transport failure and keeps the
                // Loaded catalog, so a forced refresh must surface its
                // outcome here (ENC-1075 R2-7). Retry from Failed keeps its
                // existing behavior: the failed card already explains it.
                val refreshed =
                    assignmentUseCases.observeProvidedRoster.refresh(forceRefresh = forceRefresh)
                when {
                    refreshed -> CatalogRefreshOutcome.Refreshed
                    forceRefresh -> CatalogRefreshOutcome.Failed
                    else -> CatalogRefreshOutcome.Unchanged
                }
            }
        }

        /** Shared blocked message for a disable refused by active slot assignments. */
        private fun blockedByAssignmentsMessage(slots: Collection<ModelType>): EnabledModelsBlockedReason.ToggleBlocked =
            EnabledModelsBlockedReason.ToggleBlocked(
                "Reassign this model from ${sortedAssignedSlotLabels(slots).joinToString()} first, then disable it.",
            )

        /** Shared blocked message for an invalid model or config id. */
        private val invalidModelBlockedMessage: EnabledModelsBlockedReason.ToggleBlocked =
            EnabledModelsBlockedReason.ToggleBlocked("Could not update this model.")

        /**
         * Launches one toggle [call] and records its blocked outcome: the
         * returned reason, or null on success (which clears any block).
         */
        private fun launchToggle(
            scope: CoroutineScope,
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
            handlerTag: String,
            call: suspend () -> EnabledModelsBlockedReason?,
        ) {
            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    operationName = handlerTag,
                    devMessage = "Failed to update enabled model",
                    userMessage = "Failed to update enabled model",
                ),
            ) {
                val blockedMessage = call()
                enabledModelsTransient.update { it.copy(blockedMessage = blockedMessage) }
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
        ) = launchToggle(
            scope = scope,
            enabledModelsTransient = enabledModelsTransient,
            handlerTag = "settings.enabledModels.toggle",
        ) {
            when (
                val outcome =
                    assignmentUseCases.setModelEnabled(
                        modelId = modelId,
                        enabled = enabled,
                        baselineModelIds =
                            assignmentUseCases.observeProvidedRoster.current().defaultEnabledModelIds,
                    )
            ) {
                is SetEnabledModelOutcome.BlockedByActiveAssignments ->
                    blockedByAssignmentsMessage(outcome.assignedSlots)
                SetEnabledModelOutcome.InvalidModelId -> invalidModelBlockedMessage
                SetEnabledModelOutcome.Updated -> null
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
        ) = launchToggle(
            scope = scope,
            enabledModelsTransient = enabledModelsTransient,
            handlerTag = "settings.enabledModels.byokToggle",
        ) {
            when (
                val outcome =
                    assignmentUseCases.setByokModelEnabled(
                        configId = configId,
                        enabled = enabled,
                    )
            ) {
                is SetByokModelEnabledOutcome.BlockedByActiveAssignments ->
                    blockedByAssignmentsMessage(outcome.assignedSlots)
                SetByokModelEnabledOutcome.InvalidModelId -> invalidModelBlockedMessage
                SetByokModelEnabledOutcome.Updated -> null
            }
        }

        /** Re-fetches the live Fal catalog for the Media tab (ENC-1158). */
        fun onRetryProvidedMediaCatalog(
            scope: CoroutineScope,
            enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
        ) = refreshProvidedMediaCatalog(
            scope = scope,
            observeProvidedMediaCatalog = assignmentUseCases.observeProvidedMediaCatalog,
            errorHandler = errorHandler,
            enabledModelsTransient = enabledModelsTransient,
        )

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
        ) = launchToggle(
            scope = scope,
            enabledModelsTransient = enabledModelsTransient,
            handlerTag = "settings.enabledModels.mediaToggle",
        ) {
            when (
                assignmentUseCases.setProvidedMediaModelEnabled.setOverride(
                    modelId = modelId,
                    enabled = enabled,
                )
            ) {
                SetProvidedMediaModelEnabledOutcome.InvalidModelId -> invalidModelBlockedMessage
                SetProvidedMediaModelEnabledOutcome.Updated -> null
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
        ) = launchToggle(
            scope = scope,
            enabledModelsTransient = enabledModelsTransient,
            handlerTag = "settings.enabledModels.localToggle",
        ) {
            when (
                val outcome =
                    assignmentUseCases.setLocalModelEnabled(
                        configId = configId,
                        enabled = enabled,
                    )
            ) {
                is SetLocalModelEnabledOutcome.BlockedByActiveAssignments ->
                    blockedByAssignmentsMessage(outcome.assignedSlots)
                SetLocalModelEnabledOutcome.InvalidModelId -> invalidModelBlockedMessage
                SetLocalModelEnabledOutcome.Updated -> null
            }
        }

        fun onSelectModelType(
            scope: CoroutineScope,
            modelType: ModelType,
            onApiAssetSelected: (ApiModelAsset) -> Unit,
        ) {
            onShowAssignmentDialog(assignmentHolder.assignmentsState, true, modelType)
            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.model.selection.resolve",
                    "Failed to resolve model selection",
                    "",
                ),
            ) {
                val selection = assignmentUseCases.resolveAssignedModelSelection(modelType) ?: return@launch
                selection.apiAsset?.let(onApiAssetSelected)
            }
        }
    }
