package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.domain.model.media.StudioModelOverride
import com.browntowndev.enclave.domain.model.media.studioCapability
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Prompt/settings/model-picker events split out of [MultimodalViewModel] so the class stays under the TooManyFunctions threshold (ENC-943).
 */

fun MultimodalViewModel.onMicClick() {
    speechCoordinator.onMicClick(vmScope, promptCoordinator.prompt.value)
}

fun MultimodalViewModel.onPromptChange(newPrompt: String) {
    promptCoordinator.onPromptChange(newPrompt)
}

fun MultimodalViewModel.onUpdateReferenceImage(uri: String?) {
    val previousModelType = studioResolvedModelType(resolvedModelCoordinator, promptCoordinator)
    promptCoordinator.onUpdateReferenceImage(uri)
    resolvedModelCoordinator.revalidateOverrideIfModelTypeChanged(
        overrideCoordinator = overrideCoordinator,
        previousModelType = previousModelType,
        mediaType = promptCoordinator.mediaType.value,
        settings = promptCoordinator.settings.value,
        scope = vmScope,
    )
}

fun MultimodalViewModel.onSettingsToggle() {
    promptCoordinator.onSettingsToggle()
}

fun MultimodalViewModel.onUpdateSettings(newSettings: StudioGenerationSettingsUi) {
    val previousModelType = studioResolvedModelType(resolvedModelCoordinator, promptCoordinator)
    promptCoordinator.onUpdateSettings(newSettings.toDomain())
    resolvedModelCoordinator.revalidateOverrideIfModelTypeChanged(
        overrideCoordinator = overrideCoordinator,
        previousModelType = previousModelType,
        mediaType = promptCoordinator.mediaType.value,
        settings = promptCoordinator.settings.value,
        scope = vmScope,
    )
}

fun MultimodalViewModel.onContinualModeToggle(enabled: Boolean) {
    promptCoordinator.onContinualModeToggle(enabled)
}

fun MultimodalViewModel.onMediaTypeChange(type: StudioMediaTypeUi) {
    overrideCoordinator.clearForCapabilityChange()
    val domainType = type.toDomain()
    promptCoordinator.onMediaTypeChange(domainType)
    vmScope.launch {
        setSelectedStudioMediaType(domainType)
    }
}

fun MultimodalViewModel.onTemplateSelected(template: StudioTemplateUi) {
    promptCoordinator.onTemplateSelected(template.toDomain())
}

fun MultimodalViewModel.onOpenModelPicker() {
    val modelType = studioResolvedModelType(resolvedModelCoordinator, promptCoordinator)
    overrideCoordinator.openPicker(
        modelType = modelType,
        current = overrideCoordinator.state.value.committedOverride,
    )
}

fun MultimodalViewModel.onStageModelSelection(option: StudioModelOptionUi) {
    val capability = overrideCoordinator.state.value.picker.modelType?.studioCapability
    if (!option.requiresMaterialization || capability == null) {
        overrideCoordinator.stageSelection(option.toDomainOverride())
        return
    }
    // ENC-1315: a preset-free enabled Fal model has no provider row for the
    // generation path to resolve, so selecting it saves one first (stable
    // picker-derived id; re-selecting overwrites the same row). Blank
    // credential alias rows generate through the proxy branch downstream.
    vmScope.launch {
        try {
            val savedId = sessionInputs.saveMediaProviderUseCase(option.toMaterializedAsset(capability), null)
            overrideCoordinator.stageSelection(
                StudioModelOverride.MediaProvider(providerId = savedId, displayName = option.displayName),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorHandler.handleStudioFailure(
                operationName = "studio.model_picker.materialize",
                userMessage = "Could not select that model. Please try again.",
                cause = e,
                devMessage = "studio_model_picker_materialize_failed",
            )
        }
    }
}
