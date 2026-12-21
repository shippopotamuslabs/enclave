package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.settings.SettingsAssignmentUseCases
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
            localConfigId: LocalModelConfigurationId?,
            apiConfigId: ApiModelConfigurationId?,
            ttsProviderId: TtsProviderId? = null,
            mediaProviderId: MediaProviderId? = null,
            liveVoiceProviderId: LiveVoiceProviderId? = null,
            providedModelId: String? = null,
        ) {
            scope.launch(
                errorHandler.coroutineExceptionHandler(
                    "settings.model.default.set",
                    "Failed to set default model",
                    "Failed to update default model",
                    classification = FailureClassification.EXPECTED,
                ),
            ) {
                assignmentUseCases.setDefaultModel(
                    modelType = modelType,
                    localConfigId = localConfigId,
                    apiConfigId = apiConfigId,
                    ttsProviderId = ttsProviderId,
                    mediaProviderId = mediaProviderId,
                    liveVoiceProviderId = liveVoiceProviderId,
                    providedModelId = providedModelId,
                ).failureOrNull()?.let { throw it }
                onShowAssignmentDialog(assignmentState, false, null)
            }
        }
    }
