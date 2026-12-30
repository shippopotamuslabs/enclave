package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.media.ObserveEnabledMediaPickerModelsUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val ASSIGNMENT_STATE_SHARING_TIMEOUT_MS = 5_000L

/**
 * Destination-scoped ViewModel for the Model Configuration destination
 * (ENC-525): `ModelConfigurationRoute`. The destination binds its own
 * instance over the shared [AssignmentStateHolder], so the dialog
 * state the main screen opened on [SettingsViewModel] survives
 * navigation exactly as it did under the graph-scoped
 * [SettingsViewModel]. Transient dialog state lives in
 * [AssignmentStateHolder], shared with [SettingsViewModel] for the
 * main-screen dialog handoff; the settings-wide snackbar channel and
 * the current API key stay in [ByokConfigureStateHolder] (slice-1
 * design). Repository-backed slices are collected from the same use
 * cases and assembled through the same [SettingsUiStateFactory]
 * pipeline, so the screen renders the identical [SettingsUiState] as
 * before. The Enabled Models page owns its handlers here (ENC-644);
 * its transient flow lives in [AssignmentStateHolder], shared with
 * [SettingsViewModel] for the assembled enabled-models slice.
 */
/**
 * Observe-style use cases for this destination, bundled so the Hilt
 * constructor stays under the parameter limit (ENC-897).
 */
internal class ModelConfigurationObservables
    @Inject
    constructor(
        val downloadWork: ObserveDownloadWorkUseCase,
        val mediaPicker: ObserveEnabledMediaPickerModelsUseCase,
    )

@HiltViewModel
internal class ModelConfigurationViewModel
    @Inject
    constructor(
        private val assignmentsDelegate: SettingsAssignmentsDelegate,
        private val settingsUseCases: SettingsUseCases,
        private val settingsUiStateFactory: SettingsUiStateFactory,
        private val observables: ModelConfigurationObservables,
        internal val assignmentHolder: AssignmentStateHolder,
        internal val byokState: ByokConfigureStateHolder,
    ) : ViewModel() {
        private val persistedSettingsFlow = settingsUseCases.preferences.getSettings()
        private val apiModelAssetsFlow = settingsUseCases.apiProviders.getApiModelAssets()
        private val ttsProviderAssetsFlow = settingsUseCases.tts.getTtsProviders()
        private val liveVoiceProviderAssetsFlow = settingsUseCases.liveVoice.getLiveVoiceProviders()
        private val mediaProviderAssetsFlow = settingsUseCases.media.getMediaProviders()

        val uiState: StateFlow<SettingsUiState> =
            combine(
                settingsUiStateFactory.observeDestinationUiState(
                    persistedSettings = persistedSettingsFlow,
                    apiAssets = apiModelAssetsFlow,
                    ttsAssets = ttsProviderAssetsFlow,
                    liveVoiceAssets = liveVoiceProviderAssetsFlow,
                    mediaAssets = mediaProviderAssetsFlow,
                    defaultModels = settingsUseCases.assignments.getDefaultModels(),
                    authState = settingsUseCases.auth.getAuthState(),
                    apiState = byokState.apiState,
                    assignmentsState = assignmentHolder.assignmentsState,
                    localAssets = settingsUseCases.localModels.getLocalModelAssets(),
                    modelPackRows = localModelPackRowsFlow(settingsUseCases.localModels, observables.downloadWork),
                    localModelPresence = localModelPresenceFlow(settingsUseCases.localModels, observables.downloadWork),
                    enabledModelsState = settingsUseCases.assignments.observeEnabledModels(),
                    byokEnabledModelsState = settingsUseCases.assignments.observeByokEnabledModels(),
                    localEnabledModelsState = settingsUseCases.assignments.observeLocalEnabledModels(),
                    providedMediaEnabledModelsState = settingsUseCases.assignments.observeProvidedMediaEnabledModels(),
                    providedMediaCatalogState = settingsUseCases.assignments.observeProvidedMediaCatalog.loadState,
                    providedRosterData = settingsUseCases.assignments.observeProvidedRoster(),
                    enabledModelsTransient = assignmentHolder.enabledModelsTransient,
                    searchSkillState = byokState.searchSkillState,
                    deletionState = byokState.deletionState,
                    currentTavilyApiKey = byokState.currentTavilyApiKey,
                    currentExaApiKey = byokState.currentExaApiKey,
                ),
                byokState.currentApiKey,
                mediaPickerAssetsFlow(settingsUseCases),
            ) { state, apiKey, mediaPickerAssets ->
                state.copy(
                    currentApiKey = apiKey,
                    assignments = state.assignments.copy(mediaPickerAssets = mediaPickerAssets),
                )
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(ASSIGNMENT_STATE_SHARING_TIMEOUT_MS),
                initialValue = SettingsUiState(),
            )

        init {
            // Kick the live Fal catalog fetch for the Media tab (ENC-1158);
            // failures surface as a Failed load state for the tab retry.
            viewModelScope.launch {
                settingsUseCases.assignments.observeProvidedMediaCatalog.refreshIfNotLoaded()
            }
        }

        /**
         * Enabled Fal models for the open media role sheet (ENC-1315):
         * refetched when the editing slot, assignments, or preset rows
         * change. Non-picker slots and a closed dialog emit no rows.
         */
        @OptIn(ExperimentalCoroutinesApi::class)
        private fun mediaPickerAssetsFlow(
            useCases: SettingsUseCases,
        ): Flow<List<MediaProviderAssetUi>> =
            combine(
                assignmentHolder.assignmentsState,
                useCases.assignments.getDefaultModels(),
                mediaProviderAssetsFlow,
            ) { state, defaults, assets -> Triple(state, defaults, assets) }
                .flatMapLatest { (state, defaults, assets) ->
                    flow {
                        val spec = if (state.isOpen) state.editingSlot?.let { mediaRoleSpec(it) } else null
                        if (spec == null || state.editingSlot == null) {
                            emit(emptyList())
                        } else {
                            val rows =
                                observables.mediaPicker(
                                    capability = spec.capability,
                                    requiredTask = spec.task,
                                    currentAssignmentKeys =
                                        currentMediaAssignmentKeys(state.editingSlot, defaults, assets),
                                )
                            emit(rows.toMediaPickerAssets(assets))
                        }
                    }
                }

        /**
         * A synthetic picker selection materializes its preset row first
         * (ENC-1315), then assigns through the same delegate path preset
         * rows use. Preset selections pass straight through.
         */
        fun onSetDefaultModel(
            modelType: ModelType,
            target: DefaultModelTarget,
        ) {
            val mediaTarget = target as? DefaultModelTarget.Media
            val slotTask = mediaRoleSpec(modelType)?.task
            if (mediaTarget == null || slotTask == null || decodeMediaPickerRowId(mediaTarget.providerId.value) == null) {
                assignmentsDelegate.onSetDefaultModel(
                    viewModelScope,
                    assignmentHolder.assignmentsState,
                    modelType,
                    target,
                )
                return
            }
            viewModelScope.launch {
                try {
                    val resolved =
                        materializeMediaPickerTarget(mediaTarget, slotTask, mediaProviderAssetsFlow.first()) { asset ->
                            settingsUseCases.media.saveMediaProvider(asset, null)
                        }
                    assignmentsDelegate.onSetDefaultModel(
                        viewModelScope,
                        assignmentHolder.assignmentsState,
                        modelType,
                        resolved,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    assignmentHolder.assignmentsState.update {
                        it.copy(errorMessage = "Failed to update ${modelType.displayName()} model")
                    }
                }
            }
        }

        fun onShowAssignmentDialog(
            show: Boolean,
            modelType: ModelType?,
        ) = assignmentsDelegate.onShowAssignmentDialog(assignmentHolder.assignmentsState, show, modelType)

        // Enabled Models handlers (ENC-644) live on [EnabledModelsHandlers]
        // so this ViewModel keeps only the assignment-dialog handlers.
        val enabledModelsHandlers =
            EnabledModelsHandlers(
                scope = viewModelScope,
                enabledModelsTransient = assignmentHolder.enabledModelsTransient,
                assignmentsDelegate = assignmentsDelegate,
            )
    }

/**
 * Enabled Models page handlers (ENC-644, ENC-1075): thin forwards to
 * [SettingsAssignmentsDelegate] over the shared transient flow, kept
 * off [ModelConfigurationViewModel] so the ViewModel stays under the
 * TooManyFunctions threshold with plain functions only.
 */
// ENC-943 (TooManyFunctions, 15 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
internal class EnabledModelsHandlers(
    private val scope: CoroutineScope,
    private val enabledModelsTransient: MutableStateFlow<EnabledModelsTransientState>,
    private val assignmentsDelegate: SettingsAssignmentsDelegate,
) {
    private val mediaSearchCoordinator =
        MediaCatalogSearchCoordinator(
            assignmentsDelegate.providedMediaCatalog,
            assignmentsDelegate.mediaSearchErrorHandler,
            enabledModelsTransient,
        )
    fun onEnabledModelsEntered() =
        assignmentsDelegate.onEnabledModelsEntered(enabledModelsTransient)

    fun onEnabledModelsSourceTabChange(sourceTab: EnabledModelsSourceTabUi) =
        assignmentsDelegate.onEnabledModelsSourceTabChange(enabledModelsTransient, sourceTab)

    fun onEnabledModelsSearchQueryChange(query: String) =
        assignmentsDelegate.onEnabledModelsSearchQueryChange(enabledModelsTransient, query)

    fun onEnabledModelsLabToggle(
        labs: List<String>,
        lab: String,
    ) = assignmentsDelegate.onEnabledModelsLabToggle(enabledModelsTransient, labs, lab)

    fun onEnabledModelsSelectAllLabs(
        labs: List<String>,
        selectAll: Boolean,
    ) = assignmentsDelegate.onEnabledModelsSelectAllLabs(enabledModelsTransient, labs, selectAll)

    fun onEnabledModelsSortSelection(option: EnabledModelsSortOptionUi) =
        assignmentsDelegate.onEnabledModelsSortSelection(enabledModelsTransient, option)

    fun onEnabledModelsAvailableOnlyChange(availableOnly: Boolean) =
        assignmentsDelegate.onEnabledModelsAvailableOnlyChange(enabledModelsTransient, availableOnly)

    fun onEnabledModelsEnabledOnlyChange(enabledOnly: Boolean) =
        assignmentsDelegate.onEnabledModelsEnabledOnlyChange(enabledModelsTransient, enabledOnly)

    fun onToggleEnabledModel(
        modelId: String,
        enabled: Boolean,
    ) = assignmentsDelegate.onToggleEnabledModel(
        scope,
        enabledModelsTransient,
        modelId,
        enabled,
    )

    fun onToggleByokModelEnabled(
        configId: String,
        enabled: Boolean,
    ) = assignmentsDelegate.onToggleByokModelEnabled(
        scope,
        enabledModelsTransient,
        configId,
        enabled,
    )

    fun onToggleLocalModelEnabled(
        configId: String,
        enabled: Boolean,
    ) = assignmentsDelegate.onToggleLocalModelEnabled(
        scope,
        enabledModelsTransient,
        configId,
        enabled,
    )

    fun onToggleProvidedMediaModelEnabled(
        modelId: String,
        enabled: Boolean,
    ) = assignmentsDelegate.onToggleProvidedMediaModelEnabled(
        scope,
        enabledModelsTransient,
        modelId,
        enabled,
    )

    fun onRetryProvidedMediaCatalog() =
        assignmentsDelegate.onRetryProvidedMediaCatalog(scope, enabledModelsTransient)

    fun onMediaSearchQueryChange(query: String) =
        assignmentsDelegate.onMediaSearchQueryChange(enabledModelsTransient, query)

    fun onMediaSearchCategoryChange(category: String?) =
        assignmentsDelegate.onMediaSearchCategoryChange(enabledModelsTransient, category)

    fun onMediaSearchStatusFilterChange(statusFilter: String) =
        assignmentsDelegate.onMediaSearchStatusFilterChange(enabledModelsTransient, statusFilter)

    fun onMediaSearchSubmit() = mediaSearchCoordinator.submit(scope)

    fun onRetryEnabledModelsCatalog() =
        assignmentsDelegate.onRetryEnabledModelsCatalog(scope, enabledModelsTransient)

    fun onRefreshEnabledModelsCatalog() =
        assignmentsDelegate.onRefreshEnabledModelsCatalog(scope, enabledModelsTransient)
}
