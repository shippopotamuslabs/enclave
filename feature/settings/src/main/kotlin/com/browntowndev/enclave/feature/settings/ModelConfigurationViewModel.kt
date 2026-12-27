package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.usecase.download.ObserveDownloadWorkUseCase
import com.browntowndev.enclave.application.usecase.settings.SettingsUseCases
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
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
 * before. The Enabled Models tab owns its handlers here (ENC-644);
 * its transient flow lives in [AssignmentStateHolder], shared with
 * [SettingsViewModel] for the assembled enabled-models slice.
 */
@HiltViewModel
internal class ModelConfigurationViewModel
    @Inject
    constructor(
        private val assignmentsDelegate: SettingsAssignmentsDelegate,
        settingsUseCases: SettingsUseCases,
        private val settingsUiStateFactory: SettingsUiStateFactory,
        observeDownloadWorkUseCase: ObserveDownloadWorkUseCase,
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
                    modelPackRows = localModelPackRowsFlow(settingsUseCases.localModels, observeDownloadWorkUseCase),
                    localModelPresence = localModelPresenceFlow(settingsUseCases.localModels, observeDownloadWorkUseCase),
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
            ) { state, apiKey ->
                state.copy(currentApiKey = apiKey)
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(ASSIGNMENT_STATE_SHARING_TIMEOUT_MS),
                initialValue = SettingsUiState(),
            )

        init {
            // Kick the live Fal catalog fetch for the Media tab (ENC-1158);
            // failures surface as a Failed load state for the tab retry.
            viewModelScope.launch {
                settingsUseCases.assignments.observeProvidedMediaCatalog.refresh()
            }
        }

        fun onSetDefaultModel(
            modelType: ModelType,
            target: DefaultModelTarget,
        ) = assignmentsDelegate.onSetDefaultModel(
            viewModelScope,
            assignmentHolder.assignmentsState,
            modelType,
            target,
        )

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
 * Enabled Models tab handlers (ENC-644, ENC-1075): thin forwards to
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
    fun onModelConfigurationTabChange(tab: ModelConfigurationTabUi) =
        assignmentsDelegate.onModelConfigurationTabChange(enabledModelsTransient, tab)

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
        assignmentsDelegate.onRetryProvidedMediaCatalog(scope)

    fun onRetryEnabledModelsCatalog() =
        assignmentsDelegate.onRetryEnabledModelsCatalog(scope, enabledModelsTransient)

    fun onRefreshEnabledModelsCatalog() =
        assignmentsDelegate.onRefreshEnabledModelsCatalog(scope, enabledModelsTransient)
}
