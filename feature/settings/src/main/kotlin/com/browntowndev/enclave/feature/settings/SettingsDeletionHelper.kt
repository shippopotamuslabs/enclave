package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.usecase.settings.ModelDeletionTarget
import com.browntowndev.enclave.application.usecase.settings.PreparedModelDeletion
import com.browntowndev.enclave.application.usecase.settings.SettingsDeletionUseCases
import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Failure/user copy pair for one deletion launch error (ENC-1438 grouping). */
internal data class DeletionErrorContext(
    val failureMessage: String,
    val userMessage: String,
)

/** Success hooks for one deletion: immediate callback plus post-execute step (ENC-1438 grouping). */
internal data class DeletionSuccessCallbacks(
    val onImmediateSuccess: (() -> Unit)? = null,
    val afterExecute: (suspend () -> Boolean)? = null,
)

internal class SettingsDeletionHelper
    @Inject
    constructor(
        private val deletionUseCases: SettingsDeletionUseCases,
        private val reassignmentOptionUiMapper: ReassignmentOptionUiMapper,
        private val errorHandler: ViewModelErrorHandler,
    ) {
        // Runs after a successful execute step (immediate or confirmed) for
        // the pending reassignment target; false suppresses the immediate
        // success callback. Cleared on dismiss/confirm.
        private var pendingAfterExecute: (suspend () -> Boolean)? = null

        fun prepareDeletion(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            target: ModelDeletionTarget,
            errorContext: DeletionErrorContext,
            successCallbacks: DeletionSuccessCallbacks = DeletionSuccessCallbacks(),
        ) {
            // The prepare step itself is handler-covered (ENC-843): a failure
            // here never reaches the handled execute launches below, so the
            // outer launch carries the same handler as the inner delete.
            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.model.delete",
                    errorContext.failureMessage,
                    errorContext.userMessage,
                ),
            ) {
                when (val preparedDeletion = deletionUseCases.prepareModelDeletion(target)) {
                    PreparedModelDeletion.BlockedLastModel -> {
                        deletionState.update { it.copy(showLastModelAlert = true) }
                    }

                    is PreparedModelDeletion.Ready -> {
                        if (preparedDeletion.modelTypesNeedingReassignment.isEmpty()) {
                            scope.launch(
                                errorHandler.settingsCoroutineExceptionHandler(
                                    "settings.model.delete",
                                    errorContext.failureMessage,
                                    errorContext.userMessage,
                                ),
                            ) {
                                deletionUseCases
                                    .executeModelDeletionWithReassignment(
                                        target = preparedDeletion.target,
                                        modelTypesNeedingReassignment = emptyList(),
                                        replacementLocalConfigId = null,
                                        replacementApiConfigId = null,
                                        replacementMediaProviderId = null,
                                    ).getOrThrow()
                                if (successCallbacks.afterExecute?.invoke() ?: true) {
                                    successCallbacks.onImmediateSuccess?.invoke()
                                }
                            }
                        } else {
                            pendingAfterExecute = successCallbacks.afterExecute
                            deletionState.value =
                                DeletionTransientState(
                                    pendingTarget = preparedDeletion.target.toUi(),
                                    modelTypesNeedingReassignment = preparedDeletion.modelTypesNeedingReassignment,
                                    reassignmentOptions = reassignmentOptionUiMapper.map(preparedDeletion.reassignmentCandidates),
                                )
                        }
                    }
                }
            }
        }

        fun onConfirmDeletionWithReassignment(
            scope: CoroutineScope,
            deletionState: MutableStateFlow<DeletionTransientState>,
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
            replacementMediaProviderId: MediaProviderId? = null,
        ) {
            val currentState = deletionState.value
            val pendingTarget = currentState.pendingTarget ?: return
            scope.launch(
                errorHandler.settingsCoroutineExceptionHandler(
                    "settings.model.delete.reassign",
                    "Failed to complete deletion with reassignment",
                    "Failed to delete",
                ),
            ) {
                deletionUseCases
                    .executeModelDeletionWithReassignment(
                        target = pendingTarget.toDomain(),
                        modelTypesNeedingReassignment = currentState.modelTypesNeedingReassignment,
                        replacementLocalConfigId = replacementLocalConfigId,
                        replacementApiConfigId = replacementApiConfigId,
                        replacementMediaProviderId = replacementMediaProviderId,
                    ).getOrThrow()
                pendingAfterExecute?.invoke()
                onDismissDeletionSafety(deletionState)
            }
        }

        fun onDismissDeletionSafety(deletionState: MutableStateFlow<DeletionTransientState>) {
            pendingAfterExecute = null
            deletionState.value = DeletionTransientState()
        }

        private fun PendingDeletionTarget.toDomain(): ModelDeletionTarget =
            when (this) {
                is PendingDeletionTarget.LocalModelAsset -> ModelDeletionTarget.LocalModelAsset(LocalModelId(id))
                is PendingDeletionTarget.LocalModelPreset -> ModelDeletionTarget.LocalModelPreset(LocalModelConfigurationId(id))
                is PendingDeletionTarget.ApiProvider -> ModelDeletionTarget.ApiProvider(ApiCredentialsId(id))
                is PendingDeletionTarget.ApiPreset -> ModelDeletionTarget.ApiPreset(ApiModelConfigurationId(id))
                is PendingDeletionTarget.ModelPack -> ModelDeletionTarget.ModelPack(packId)
            }
    }
