package com.browntowndev.enclave.feature.studio.coordinators

import com.browntowndev.enclave.core.ui.error.ViewModelErrorHandler
import com.browntowndev.enclave.domain.model.media.StudioModelOverride
import com.browntowndev.enclave.domain.model.media.studioCapability
import com.browntowndev.enclave.feature.studio.MultimodalActionCoordinators
import com.browntowndev.enclave.feature.studio.MultimodalMediaTypeUseCases
import com.browntowndev.enclave.feature.studio.StudioGenerationSettingsUi
import com.browntowndev.enclave.feature.studio.StudioMediaTypeUi
import com.browntowndev.enclave.feature.studio.StudioModelOptionUi
import com.browntowndev.enclave.feature.studio.StudioSessionInputs
import com.browntowndev.enclave.feature.studio.StudioTemplateUi
import com.browntowndev.enclave.feature.studio.handleStudioFailure
import com.browntowndev.enclave.feature.studio.studioResolvedModelType
import com.browntowndev.enclave.feature.studio.toDomain
import com.browntowndev.enclave.feature.studio.toDomainOverride
import com.browntowndev.enclave.feature.studio.toMaterializedAsset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Prompt, settings, and model-picker actions for MultimodalViewModel.
 * Owns the prompt/settings/template/media-type state changes and the
 * model-picker staging logic that revalidates overrides on model-type
 * changes and materializes preset-free Fal models on selection.
 */
internal class StudioPromptSettingsActions(
    private val actionCoordinators: MultimodalActionCoordinators,
    private val speechCoordinator: StudioSpeechCoordinator,
    private val mediaTypeUseCases: MultimodalMediaTypeUseCases,
    private val sessionInputs: StudioSessionInputs,
    private val errorHandler: ViewModelErrorHandler,
    private val scope: CoroutineScope,
) {
    private val promptCoordinator: StudioPromptCoordinator
        get() = actionCoordinators.promptCoordinator
    private val overrideCoordinator: StudioModelOverrideCoordinator
        get() = actionCoordinators.overrideCoordinator
    private val resolvedModelCoordinator: StudioResolvedModelCoordinator
        get() = actionCoordinators.resolvedModelCoordinator

    fun onMicClick() {
        speechCoordinator.onMicClick(scope, promptCoordinator.prompt.value)
    }

    fun onPromptChange(newPrompt: String) {
        promptCoordinator.onPromptChange(newPrompt)
    }

    fun onUpdateReferenceImage(uri: String?) {
        val previousModelType = studioResolvedModelType(resolvedModelCoordinator, promptCoordinator)
        promptCoordinator.onUpdateReferenceImage(uri)
        resolvedModelCoordinator.revalidateOverrideIfModelTypeChanged(
            overrideCoordinator = overrideCoordinator,
            previousModelType = previousModelType,
            mediaType = promptCoordinator.mediaType.value,
            settings = promptCoordinator.settings.value,
            scope = scope,
        )
    }

    fun onSettingsToggle() {
        promptCoordinator.onSettingsToggle()
    }

    fun onUpdateSettings(newSettings: StudioGenerationSettingsUi) {
        val previousModelType = studioResolvedModelType(resolvedModelCoordinator, promptCoordinator)
        promptCoordinator.onUpdateSettings(newSettings.toDomain())
        resolvedModelCoordinator.revalidateOverrideIfModelTypeChanged(
            overrideCoordinator = overrideCoordinator,
            previousModelType = previousModelType,
            mediaType = promptCoordinator.mediaType.value,
            settings = promptCoordinator.settings.value,
            scope = scope,
        )
    }

    fun onContinualModeToggle(enabled: Boolean) {
        promptCoordinator.onContinualModeToggle(enabled)
    }

    fun onMediaTypeChange(type: StudioMediaTypeUi) {
        overrideCoordinator.clearForCapabilityChange()
        val domainType = type.toDomain()
        promptCoordinator.onMediaTypeChange(domainType)
        scope.launch {
            mediaTypeUseCases.setSelectedStudioMediaType(domainType)
        }
    }

    fun onTemplateSelected(template: StudioTemplateUi) {
        promptCoordinator.onTemplateSelected(template.toDomain())
    }

    fun onOpenModelPicker() {
        val modelType = studioResolvedModelType(resolvedModelCoordinator, promptCoordinator)
        overrideCoordinator.openPicker(
            modelType = modelType,
            current = overrideCoordinator.state.value.committedOverride,
        )
    }

    fun onStageModelSelection(option: StudioModelOptionUi) {
        val capability = overrideCoordinator.state.value.picker.modelType?.studioCapability
        if (!option.requiresMaterialization || capability == null) {
            overrideCoordinator.stageSelection(option.toDomainOverride())
            return
        }
        // ENC-1315: a preset-free enabled Fal model has no provider row for the
        // generation path to resolve, so selecting it saves one first (stable
        // picker-derived id; re-selecting overwrites the same row). Blank
        // credential alias rows generate through the proxy branch downstream.
        scope.launch {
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
}
