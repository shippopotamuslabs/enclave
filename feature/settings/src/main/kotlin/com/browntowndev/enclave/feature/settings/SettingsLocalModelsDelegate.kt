package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ModelDeletionTarget
import com.browntowndev.enclave.application.usecase.settings.SettingsLocalModelUseCases
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelConfigUi
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class SettingsLocalModelsDelegate
    @Inject
    constructor(
        private val localModelUseCases: SettingsLocalModelUseCases,
        private val deletionHelper: SettingsDeletionHelper,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        fun observeActiveLocalModels(
            scope: CoroutineScope,
            localModelAssetsFlow: kotlinx.coroutines.flow.Flow<List<com.browntowndev.enclave.domain.model.config.LocalModelAsset>>,
            localModelsState: MutableStateFlow<LocalModelsTransientState>,
        ) {
            scope.launch {
                localModelAssetsFlow.collect { assets ->
                    localModelsState.update { it.copy(availableToDownloadModels = assets) }
                }
            }
        }

        fun onShowModelConfigSheet(
            localModelsState: MutableStateFlow<LocalModelsTransientState>,
            show: Boolean,
        ) {
            localModelsState.update { it.copy(isSheetOpen = show) }
            if (!show) {
                // Clear sheet navigation state but preserve configDraft so the configure
                // screen retains its state after the sheet hides during navigation.
                // onClearSelectedLocalModel handles final cleanup after the configure screen exits.
                localModelsState.update { it.copy(selectedAsset = null, selectedConfig = null) }
            }
        }

        fun onSelectLocalModelAsset(
            localModelsState: MutableStateFlow<LocalModelsTransientState>,
            asset: LocalModelAssetUi?,
        ) {
            localModelsState.update { it.copy(selectedAsset = asset, configDraft = null) }
        }

        fun onSelectLocalModelConfig(
            localModelsState: MutableStateFlow<LocalModelsTransientState>,
            config: LocalModelConfigUi?,
        ) {
            localModelsState.update {
                it.copy(
                    selectedConfig = config,
                    configDraft = config ?: LocalModelConfigUi(),
                )
            }
        }

        fun onModelConfigFieldChange(
            localModelsState: MutableStateFlow<LocalModelsTransientState>,
            config: LocalModelConfigUi,
        ) {
            localModelsState.update { it.copy(configDraft = config) }
        }

        fun onSaveLocalModelConfig(
            scope: CoroutineScope,
            localModelsState: MutableStateFlow<LocalModelsTransientState>,
            onSuccess: () -> Unit,
        ) {
            val configDraft = localModelsState.value.configDraft ?: return
            val assetId =
                (
                    localModelsState.value.selectedAsset?.metadataId
                        ?: configDraft.localModelId.takeIf { it.isNotEmpty() }
                )?.let { LocalModelId(it) }
                    ?: return
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.localModels.config.save",
                    "Failed to save local model configuration",
                    "Failed to save configuration",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                localModelUseCases.saveLocalModelPreset(assetId, configDraft.toDomain()).getOrThrow()
                onSuccess()
            }
        }

        fun onDeleteLocalModelConfig(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            id: LocalModelConfigurationId,
            onSuccess: () -> Unit,
        ) {
            deletionHelper.prepareDeletion(
                scope = scope,
                deletionState = deletionState,
                target = ModelDeletionTarget.LocalModelPreset(id),
                failureMessage = "Failed to delete local model configuration",
                userMessage = "Failed to delete configuration",
                onImmediateSuccess = onSuccess,
            )
        }

        fun onDeleteLocalModelAsset(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            id: com.browntowndev.enclave.domain.model.config.LocalModelId,
        ) {
            deletionHelper.prepareDeletion(
                scope = scope,
                deletionState = deletionState,
                target = ModelDeletionTarget.LocalModelAsset(id),
                failureMessage = "Failed to delete local model",
                userMessage = "Failed to delete model",
            )
        }

        fun onReDownloadLocalModel(
            scope: CoroutineScope,
            id: com.browntowndev.enclave.domain.model.config.LocalModelId,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.localModels.redownload",
                    "Failed to initiate re-download",
                    "Failed to start download",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                localModelUseCases.reDownloadModel(id)
            }
        }

        fun onDownloadModelPack(
            scope: CoroutineScope,
            packId: String,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.localModels.pack.download",
                    "Failed to download model pack",
                    "Failed to download pack",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                localModelUseCases.reDownloadModelPack(packId)
            }
        }

        fun onReDownloadModelPack(
            scope: CoroutineScope,
            packId: String,
        ) = onDownloadModelPack(scope, packId)

        fun onDeleteModelPack(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            packId: String,
        ) {
            deletionHelper.prepareDeletion(
                scope = scope,
                deletionState = deletionState,
                target = ModelDeletionTarget.ModelPack(packId),
                failureMessage = "Failed to delete model pack",
                userMessage = "Failed to delete pack",
            )
        }

        private fun LocalModelConfigUi.toDomain(): com.browntowndev.enclave.application.usecase.settings.LocalModelPresetDraft =
            com.browntowndev.enclave.application.usecase.settings.LocalModelPresetDraft(
                id = LocalModelConfigurationId(id),
                displayName = displayName,
                maxTokens = maxTokens,
                contextWindow = contextWindow,
                temperature = temperature,
                topP = topP,
                topK = topK,
                minP = minP,
                repetitionPenalty = repetitionPenalty,
                thinkingEnabled = thinkingEnabled,
                reasoningBudget = reasoningBudget,
                systemPrompt = systemPrompt,
                isSystemPreset = isSystemPreset,
            )
    }
