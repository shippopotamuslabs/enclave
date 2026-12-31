package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.LocalModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ProvidedModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toUi
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.EnabledModelsState
import com.browntowndev.enclave.domain.model.config.ProvidedRosterModel
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType

internal fun isMultimodalAssignment(
    assignment: DefaultModelAssignment,
    localModels: List<LocalModelAssetUi>,
    apiModels: List<ApiModelAssetUi>,
): Boolean =
    when {
        assignment.apiConfigId != null -> {
            apiModels.any { asset ->
                asset.configurations.any { it.id == assignment.apiConfigId?.value && it.isMultimodal }
            }
        }
        assignment.localConfigId != null -> {
            localModels.any { asset ->
                asset.isMultimodal && asset.configurations.any { it.id == assignment.localConfigId?.value }
            }
        }
        else -> false
    }

internal fun emptyAssignment(modelType: ModelType): DefaultModelAssignmentUi =
    DefaultModelAssignmentUi(
        modelType = modelType.toUi(),
        source = ModelSourceUi.API,
        currentModelName = "None Assigned",
        displayLabel = modelType.displayLabel,
    )

internal fun parentCredentialsIdFor(
    draft: ApiModelConfigUi,
    activeApiAsset: ApiModelAssetUi?,
): String =
    when {
        draft.credentialsId.isNotEmpty() -> draft.credentialsId
        activeApiAsset != null -> activeApiAsset.credentialsId
        else -> ""
    }

internal fun providedAssetsForEditingSlot(
    assignmentsState: AssignmentDialogTransientState,
    authState: AuthState,
    enabledModelsState: EnabledModelsState,
    catalog: List<ProvidedRosterModel>,
    defaultEnabledIds: Set<String>,
): List<ProvidedModelAssetUi> =
    assignmentsState.editingSlot?.let { slot ->
        selectableProvidedAssetsForSlot(
            modelType = slot,
            isSignedIn = authState is AuthState.Authenticated,
            enabledModelsState = enabledModelsState,
            catalog = catalog,
            defaultEnabledIds = defaultEnabledIds,
        )
    } ?: emptyList()

internal fun selectedProvidedModelIdForEditingSlot(
    assignmentsState: AssignmentDialogTransientState,
    defaultModels: List<DefaultModelAssignment>,
    providedAssets: List<ProvidedModelAssetUi>,
): String? =
    assignmentsState.editingSlot?.let { slot ->
        defaultModels
            .firstOrNull { it.modelType == slot && it.source == ModelSource.PROVIDED }
            ?.providedModelId
            ?.takeIf { id -> providedAssets.any { it.modelId == id } }
    }
