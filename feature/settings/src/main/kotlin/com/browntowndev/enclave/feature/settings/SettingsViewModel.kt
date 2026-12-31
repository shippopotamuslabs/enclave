package com.browntowndev.enclave.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.LiveVoiceProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.TtsProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

// ENC-943 (TooManyFunctions, 97 functions): SettingsViewModel is the pre-existing ENC-897 allowlisted settings screen facade over delegates; grouping rejected: splitting would scatter the settings screen lifecycle across delegates.
// ENC-943 (LargeClass, 392 lines): SettingsViewModel is the pre-existing ENC-897 allowlisted settings screen facade over delegates; grouping rejected: splitting would scatter the settings screen lifecycle across delegates.
// ENC-943 (LongParameterList, 24 params): SettingsViewModel is the pre-existing ENC-897 allowlisted settings screen facade over delegates; grouping rejected: splitting would scatter the settings screen lifecycle across delegates.
@Suppress("TooManyFunctions", "LargeClass", "LongParameterList")
@HiltViewModel
internal class SettingsViewModel
    @Inject
    constructor(
        private val generalDelegate: SettingsGeneralDelegate,
        private val memoriesDelegate: SettingsMemoriesDelegate,
        private val dataControlsDelegate: SettingsDataControlsDelegate,
        private val localModelsDelegate: SettingsLocalModelsDelegate,
        private val apiProvidersDelegate: SettingsApiProvidersDelegate,
        private val searchDelegate: SettingsSearchDelegate,
        private val assignmentsDelegate: SettingsAssignmentsDelegate,
        private val usageSpendDelegate: SettingsUsageSpendDelegate,
        private val deletionHelper: SettingsDeletionHelper,
        private val errorHandler: ViewModelErrorHandler,
        private val byokState: ByokConfigureStateHolder,
        private val ttsHolder: TtsConfigureStateHolder,
        private val liveVoiceHolder: LiveVoiceConfigureStateHolder,
        private val mediaHolder: MediaConfigureStateHolder,
        private val localModelHolder: LocalModelConfigureStateHolder,
        private val assignmentHolder: AssignmentStateHolder,
        private val transientState: SettingsTransientStateHolder,
        private val uiStateProvider: SettingsUiStateProvider,
    ) : ViewModel() {
        val snackbarMessages: Flow<String> = byokState.snackbarMessages

        val uiState: StateFlow<SettingsUiState> = uiStateProvider.uiState(viewModelScope)

        init {
            uiStateProvider.startRoster(viewModelScope)
        }

        // --- General / Auth ---
        fun onThemeChange(theme: AppThemeUi) = generalDelegate.onThemeChange(viewModelScope, theme.toDomain())

        fun onHapticResponseChange(enabled: Boolean) = generalDelegate.onHapticResponseChange(viewModelScope, enabled)

        fun onBackgroundInferenceChange(enabled: Boolean) = generalDelegate.onBackgroundInferenceChange(viewModelScope, enabled)

        fun onTranscriptionModeChange(mode: TranscriptionModeUi) =
            generalDelegate.onTranscriptionModeChange(viewModelScope, mode.toDomain())

        fun onDictationStyleChange(style: DictationStyleUi) = generalDelegate.onDictationStyleChange(viewModelScope, style.toDomain())

        fun onLoginWithGoogle() = generalDelegate.onLoginWithGoogle(viewModelScope, transientState.vaultReauthSheet)

        fun onLogout() = generalDelegate.onLogout(viewModelScope)

        /**
         * Settings re-auth sheet handlers — the post-Settings-sign-in flow that mirrors the
         * cold-start vault unlock + reconciliation in `MainViewModel`.
         */
        fun onSubmitVaultReauthPassword(password: String) =
            generalDelegate.onSubmitVaultReauthPassword(viewModelScope, transientState.vaultReauthSheet, password)

        fun onConfirmAdoptCloudFromSettings() = generalDelegate.onConfirmAdoptCloud(viewModelScope, transientState.vaultReauthSheet)

        fun onCancelVaultReauth() = generalDelegate.onCancelVaultReauth(transientState.vaultReauthSheet)

        fun onRetrySyncAndIndexing() = generalDelegate.onRetrySyncAndIndexing(viewModelScope)

        fun onShowCustomizationSheet(show: Boolean) = generalDelegate.onShowCustomizationSheet(transientState.sheetVisibility, show)

        fun onCustomizationEnabledChange(enabled: Boolean) = generalDelegate.onCustomizationEnabledChange(viewModelScope, enabled)

        fun onPromptOptionChange(option: SystemPromptOptionUi) = generalDelegate.onPromptOptionChange(viewModelScope, option)

        fun onCustomPromptTextChange(text: String) = generalDelegate.onCustomPromptTextChange(viewModelScope, text)

        fun onSaveCustomization() = generalDelegate.onSaveCustomization(transientState.sheetVisibility)

        fun onShowTosSheet(show: Boolean) = generalDelegate.onShowTosSheet(transientState.sheetVisibility, show)

        fun onShowFeedbackSheet(show: Boolean) = generalDelegate.onShowFeedbackSheet(transientState.sheetVisibility, show)

        fun onShowUsageSpendSheet(show: Boolean) =
            usageSpendDelegate.onShowUsageSpendSheet(transientState.sheetVisibility, transientState.providedUsageOpenRequests, show)

        fun onUsageSpendPeriodChange(period: UsagePeriodUi) = transientState.onUsageSpendPeriodChange(period)

        fun onShowOssLicensesSheet(show: Boolean) = generalDelegate.onShowOssLicensesSheet(transientState.sheetVisibility, show)

        fun onShowVisionSettingsSheet(show: Boolean) = generalDelegate.onShowVisionSettingsSheet(transientState.sheetVisibility, show)

        fun onFeedbackTextChange(text: String) = generalDelegate.onFeedbackTextChange(transientState.feedbackText, text)

        fun onSubmitFeedback() = generalDelegate.onSubmitFeedback(transientState.feedbackText, transientState.sheetVisibility)

        // --- Memories ---
        fun onShowDataControlsSheet(show: Boolean) =
            dataControlsDelegate.onShowDataControlsSheet(transientState.sheetVisibility, transientState.dataControlsState, show)

        fun onRequestDeleteAllChats() = dataControlsDelegate.onRequestDeleteAllChats(transientState.dataControlsState)

        fun onRequestDeleteAllMedia() = dataControlsDelegate.onRequestDeleteAllMedia(transientState.dataControlsState)

        fun onRequestDeleteAllMemories() = dataControlsDelegate.onRequestDeleteAllMemories(transientState.dataControlsState)

        fun onRequestDeleteAllArtifacts() = dataControlsDelegate.onRequestDeleteAllArtifacts(transientState.dataControlsState)

        fun onRequestDeleteAccount() = dataControlsDelegate.onRequestDeleteAccount(transientState.dataControlsState)

        fun onDismissDataControlsConfirmation() = dataControlsDelegate.onDismissDataControlsConfirmation(transientState.dataControlsState)

        fun onAutomaticErrorTrackingChange(enabled: Boolean) = dataControlsDelegate.onAutomaticErrorTrackingChange(viewModelScope, enabled)

        fun onConfirmDeleteAllChats() =
            dataControlsDelegate.onConfirmDeleteAllChats(viewModelScope, transientState.dataControlsState) {
                byokState.snackbarChannel.trySend(it)
            }

        fun onConfirmDeleteAllMedia() =
            dataControlsDelegate.onConfirmDeleteAllMedia(viewModelScope, transientState.dataControlsState) {
                byokState.snackbarChannel.trySend(it)
            }

        fun onConfirmDeleteAllMemories() =
            dataControlsDelegate.onConfirmDeleteAllMemories(viewModelScope, transientState.dataControlsState) {
                byokState.snackbarChannel.trySend(it)
            }

        fun onConfirmDeleteAllArtifacts() =
            dataControlsDelegate.onConfirmDeleteAllArtifacts(viewModelScope, transientState.dataControlsState) {
                byokState.snackbarChannel.trySend(it)
            }

        fun onConfirmDeleteAccount() = dataControlsDelegate.onConfirmDeleteAccount(viewModelScope, transientState.dataControlsState)

        fun onShowMemoriesSheet(show: Boolean) =
            memoriesDelegate.onShowMemoriesSheet(transientState.sheetVisibility, transientState.memoriesState, show)

        fun onAddMemory() = memoriesDelegate.onAddMemory(transientState.memoriesState)

        fun onEditMemory(memory: StoredMemory) = memoriesDelegate.onEditMemory(transientState.memoriesState, memory)

        fun onUpdateMemoryDraft(
            text: String,
            category: MemoryCategoryUi,
        ) = memoriesDelegate.onUpdateMemoryDraft(transientState.memoriesState, text, category)

        fun onSaveMemory() = memoriesDelegate.onSaveMemory(viewModelScope, transientState.memoriesState)

        fun onCancelMemoryEdit() = memoriesDelegate.onCancelMemoryEdit(transientState.memoriesState)

        fun onDeleteMemory(memoryId: String) = memoriesDelegate.onDeleteMemory(viewModelScope, memoryId)

        fun onAllowMemoriesChange(enabled: Boolean) = memoriesDelegate.onAllowMemoriesChange(viewModelScope, enabled)

        fun onDeleteAllMemories(memories: List<StoredMemory>) = memoriesDelegate.onDeleteAllMemories(viewModelScope, memories)

        // --- Local Models ---
        fun onShowModelConfigSheet(show: Boolean) =
            localModelsDelegate.onShowModelConfigSheet(localModelHolder.localModelsState, show)

        fun onSelectLocalModelAsset(asset: LocalModelAssetUi?) =
            localModelsDelegate.onSelectLocalModelAsset(localModelHolder.localModelsState, asset)

        fun onSelectLocalModelConfig(config: LocalModelConfigUi?) =
            localModelsDelegate.onSelectLocalModelConfig(localModelHolder.localModelsState, config)

        fun onDeleteLocalModelConfig(
            id: LocalModelConfigurationId,
            onSuccess: () -> Unit,
        ) = localModelsDelegate.onDeleteLocalModelConfig(viewModelScope, byokState.deletionState, id, onSuccess)

        fun onDeleteLocalModelAsset(id: com.browntowndev.enclave.domain.model.config.LocalModelId) =
            localModelsDelegate.onDeleteLocalModelAsset(viewModelScope, byokState.deletionState, id)

        fun onReDownloadLocalModel(id: com.browntowndev.enclave.domain.model.config.LocalModelId) =
            localModelsDelegate.onReDownloadLocalModel(viewModelScope, id)

        fun onDownloadModelPack(packId: String) = localModelsDelegate.onDownloadModelPack(viewModelScope, packId)

        fun onReDownloadModelPack(packId: String) = localModelsDelegate.onReDownloadModelPack(viewModelScope, packId)

        fun onDeleteModelPack(packId: String) = localModelsDelegate.onDeleteModelPack(viewModelScope, byokState.deletionState, packId)

        // --- API Providers (BYOK) ---
        fun onShowByokSheet(show: Boolean) = apiProvidersDelegate.onShowByokSheet(byokState.apiState, show)

        fun onSelectApiModelAsset(asset: ApiModelAssetUi?) =
            apiProvidersDelegate.onSelectApiProviderAsset(viewModelScope, byokState.apiState, byokState.currentApiKey, asset)

        fun onSelectApiModelConfig(config: ApiModelConfigUi?) = apiProvidersDelegate.onSelectApiModelConfig(byokState.apiState, config)

        fun onDeleteVaultedApiModelAsset(
            request: VaultDeleteRequest,
            onSuccess: () -> Unit = {},
        ) = apiProvidersDelegate.onDeleteVaultedApiModelAsset(
            viewModelScope,
            byokState.deletionState,
            request,
            { byokState.snackbarChannel.trySend(it) },
            onSuccess,
        )

        fun onStartCreateApiModelAsset() = apiProvidersDelegate.onStartCreateApiModelAsset(byokState.apiState)

        fun onShowTtsProvidersSheet(show: Boolean) = apiProvidersDelegate.onShowTtsProvidersSheet(ttsHolder.ttsState, show)

        fun onShowLiveVoiceProvidersSheet(show: Boolean) =
            apiProvidersDelegate.onShowLiveVoiceProvidersSheet(liveVoiceHolder.liveVoiceState, show)

        fun onStartCreateTtsProviderAsset() = apiProvidersDelegate.onStartCreateTtsProviderAsset(ttsHolder.ttsState)

        fun onStartCreateLiveVoiceProviderAsset() =
            apiProvidersDelegate.onStartCreateLiveVoiceProviderAsset(liveVoiceHolder.liveVoiceState)

        fun onSelectTtsProviderAsset(asset: TtsProviderAssetUi?) =
            apiProvidersDelegate.onSelectTtsProviderAsset(viewModelScope, ttsHolder.ttsState, byokState.currentApiKey, asset)

        fun onSelectLiveVoiceProviderAsset(asset: LiveVoiceProviderAssetUi?) =
            apiProvidersDelegate.onSelectLiveVoiceProviderAsset(
                viewModelScope,
                liveVoiceHolder.liveVoiceState,
                byokState.currentApiKey,
                asset,
            )

        fun onDeleteLiveVoiceProviderAsset(id: com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId) =
            apiProvidersDelegate.onDeleteLiveVoiceProviderAsset(viewModelScope, id, uiStateProvider.assignments)

        fun onShowMediaProvidersSheet(show: Boolean) =
            apiProvidersDelegate.onShowMediaProvidersSheet(mediaHolder.mediaState, show)

        fun onStartCreateMediaProviderAsset() =
            apiProvidersDelegate.onStartCreateMediaProviderAsset(mediaHolder.mediaState)

        fun onSelectMediaProviderAsset(asset: MediaProviderAssetUi?) =
            apiProvidersDelegate.onSelectMediaProviderAsset(
                viewModelScope,
                mediaHolder.mediaState,
                byokState.apiState,
                byokState.currentApiKey,
                asset,
            )

        fun onDeleteApiModelAsset(
            id: ApiCredentialsId,
            onSuccess: () -> Unit = {},
        ) = apiProvidersDelegate.onDeleteApiModelAsset(viewModelScope, byokState.deletionState, id, onSuccess)

        fun onDeleteApiModelConfig(
            id: ApiModelConfigurationId,
            onSuccess: () -> Unit,
        ) = apiProvidersDelegate.onDeleteApiModelConfig(viewModelScope, byokState.deletionState, id, onSuccess)

        fun onDeleteTtsProviderAsset(id: TtsProviderId) = apiProvidersDelegate.onDeleteTtsProviderAsset(viewModelScope, id)

        fun onDeleteMediaProviderAsset(id: MediaProviderId) = apiProvidersDelegate.onDeleteMediaProviderAsset(viewModelScope, id)

        fun onApiKeyChange(key: String) {
            apiProvidersDelegate.onApiKeyChange(byokState.apiState, byokState.currentApiKey, key)
        }

        // --- Search ---
        fun onShowSearchSkillSheet(show: Boolean) = generalDelegate.onShowSearchSkillSheet(transientState.sheetVisibility, show)

        fun onSearchSkillTabChange(index: Int) = generalDelegate.onSearchSkillTabChange(transientState.sheetVisibility, index)

        fun onSearchEnabledChange(enabled: Boolean) = searchDelegate.onSearchEnabledChange(byokState.searchSkillState, enabled)

        fun onTavilyApiKeyChange(key: String) =
            searchDelegate.onTavilyApiKeyChange(
                viewModelScope,
                byokState.currentTavilyApiKey,
                byokState.searchSkillState,
                uiStateProvider.persistedSettings,
                key,
            )

        fun onClearTavilyApiKey() = searchDelegate.onClearTavilyApiKey(viewModelScope, byokState.currentTavilyApiKey)

        fun onExaApiKeyChange(key: String) {
            byokState.currentExaApiKey.value = key
            if (key.isBlank()) {
                viewModelScope.launch(
                    errorHandler.settingsCoroutineExceptionHandler(
                        "settings.search.exaKey.change",
                        "Failed to update Exa API key",
                        "",
                    ),
                ) {
                    val persisted = uiStateProvider.persistedSettings.first()
                    val latestKey = byokState.currentExaApiKey.value
                    if (latestKey.isBlank()) {
                        searchDelegate.onExaApiKeyChange(
                            byokState.currentExaApiKey,
                            byokState.searchSkillState,
                            persisted.exaKeyPresent,
                            latestKey,
                        )
                    }
                }
            }
        }

        fun onClearExaApiKey() = searchDelegate.onClearExaApiKey(viewModelScope, byokState.currentExaApiKey)

        fun onSearchProviderChange(provider: SearchProviderUi) = searchDelegate.onSearchProviderChange(byokState.searchSkillState, provider)

        fun onUpdateShowSearchProviderSwitchAlert(show: Boolean) =
            searchDelegate.onUpdateShowSearchProviderSwitchAlert(viewModelScope, show)

        fun onSaveSearchSkillSettings(onSuccess: () -> Unit) =
            searchDelegate.onSaveSearchSkillSettings(
                viewModelScope,
                uiStateProvider.persistedSettings,
                byokState.searchSkillState,
                byokState.currentTavilyApiKey,
                byokState.currentExaApiKey,
                { uiStateProvider.isAuthenticated() },
                onSuccess,
            )

        fun onXSearchEnabledChange(enabled: Boolean) = searchDelegate.onXSearchEnabledChange(transientState.xSearchState, enabled)

        fun onXApiKeyChange(key: String) = searchDelegate.onXApiKeyChange(transientState.currentXApiKey, key)

        fun onClearXApiKey() = searchDelegate.onClearXApiKey(viewModelScope, transientState.currentXApiKey)

        fun onSaveXSearchSettings(onSuccess: () -> Unit) {
            viewModelScope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.search.x.save",
                    "Failed to save X search settings",
                    "Failed to save X settings",
                ),
            ) {
                val persisted = uiStateProvider.persistedSettings.first()
                searchDelegate.onSaveXSearchSettings(
                    viewModelScope,
                    buildXSearchEditorState(persisted),
                    transientState.xSearchState,
                    transientState.currentXApiKey,
                    uiStateProvider.isAuthenticated(),
                    onSuccess,
                )
            }
        }

        private fun buildXSearchEditorState(persisted: SettingsData): XSearchEditorUiState =
            XSearchEditorUiState(
                enabled = transientState.xSearchState.value.enabled ?: persisted.xSearchEnabled,
                apiKeyPresent = persisted.xApiKeyPresent,
                currentApiKey = transientState.currentXApiKey.value,
            )

        // --- Assignments ---
        fun onSelectModelType(modelType: ModelType) {
            assignmentsDelegate.onShowAssignmentDialog(assignmentHolder.assignmentsState, true, modelType)
            viewModelScope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.model.selection.resolve",
                    "Failed to resolve model selection",
                    "",
                ),
            ) {
                val selection = uiStateProvider.assignments.resolveAssignedModelSelection(modelType) ?: return@launch
                selection.apiAsset?.let {
                    apiProvidersDelegate.onSelectApiAsset(viewModelScope, byokState.apiState, byokState.currentApiKey, it)
                }
            }
        }

        fun onSetDefaultModel(
            modelType: ModelType,
            target: com.browntowndev.enclave.domain.model.config.DefaultModelTarget,
        ) = assignmentsDelegate.onSetDefaultModel(
            viewModelScope,
            assignmentHolder.assignmentsState,
            modelType,
            target,
        )

        // --- Deletion Safety ---
        fun onConfirmDeletionWithReassignment(
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
            replacementMediaProviderId: MediaProviderId? = null,
        ) = deletionHelper.onConfirmDeletionWithReassignment(
            viewModelScope,
            byokState.deletionState,
            replacementLocalConfigId,
            replacementApiConfigId,
            replacementMediaProviderId,
        )

        fun onDismissDeletionSafety() = deletionHelper.onDismissDeletionSafety(byokState.deletionState)

        // --- Navigation / Multi-State Resets ---
        fun onClearSelectedModel() {
            localModelsDelegate.onSelectLocalModelAsset(localModelHolder.localModelsState, null)
            apiProvidersDelegate.onSelectApiProviderAsset(viewModelScope, byokState.apiState, byokState.currentApiKey, null)
        }

        override fun onCleared() {
            // ENC-521: the shared BYOK, TTS, Live Voice, Media,
            // Local Model, Assignment, and settings-transient holders
            // outlive this graph-scoped ViewModel only until the
            // settings graph is popped; reset them so the next settings
            // entry starts clean, as the old graph-scoped flows did.
            byokState.reset()
            ttsHolder.reset()
            liveVoiceHolder.reset()
            mediaHolder.reset()
            localModelHolder.reset()
            assignmentHolder.reset()
            transientState.reset()
            super.onCleared()
        }
    }

