package com.browntowndev.enclave.feature.studio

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
    overrideCoordinator.stageSelection(option.toDomainOverride())
}
