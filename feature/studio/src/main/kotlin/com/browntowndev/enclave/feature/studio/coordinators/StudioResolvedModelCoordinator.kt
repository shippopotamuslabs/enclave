package com.browntowndev.enclave.feature.studio.coordinators

import com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase
import com.browntowndev.enclave.application.usecase.media.ResolveMediaModelTypeUseCase
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import com.browntowndev.enclave.domain.model.media.StudioModelOverride
import com.browntowndev.enclave.domain.model.media.hasStudioModelPicker
import com.browntowndev.enclave.domain.model.media.isEligibleFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ResolvedStudioModel(
    val displayName: String?,
    val modelType: ModelType,
    val mediaProviderId: MediaProviderId?,
    val localConfigId: LocalModelConfigurationId?,
) {
    val hasModelPicker: Boolean get() = modelType.hasStudioModelPicker
    fun isImageGenerationConfigured(): Boolean =
        when (modelType) {
            ModelType.IMAGE_GENERATION,
            ModelType.IMAGE_EDIT,
            -> mediaProviderId != null || localConfigId != null
            else -> true
        }
}

class StudioResolvedModelCoordinator
    @Inject
    constructor(
        private val resolveMediaModelTypeUseCase: ResolveMediaModelTypeUseCase,
        private val getMediaProvidersUseCase: GetMediaProvidersUseCase,
    ) {
        private var cachedMediaProviders: List<com.browntowndev.enclave.domain.model.config.MediaProviderAsset> =
            emptyList()

        fun attachProviderCache(scope: CoroutineScope) {
            getMediaProvidersUseCase()
                .onEach { providers -> cachedMediaProviders = providers }
                .launchIn(scope)
        }

        fun observeResolvedModel(
            overrideState: Flow<StudioOverrideCoordinatorState>,
            mediaType: Flow<MediaCapability>,
            settings: Flow<GenerationSettings>,
            defaults: Flow<List<DefaultModelAssignment>>,
        ): Flow<ResolvedStudioModel> =
            combine(overrideState, mediaType, settings, defaults) { state, type, generationSettings, assignments ->
                val modelType = resolveMediaModelTypeUseCase(type, generationSettings)
                val assignment = assignments.find { it.modelType == modelType }
                when (val override = state.committedOverride) {
                    is StudioModelOverride.MediaProvider ->
                        ResolvedStudioModel(
                            displayName = override.displayName,
                            modelType = modelType,
                            mediaProviderId = override.providerId,
                            localConfigId = null,
                        )
                    is StudioModelOverride.Local ->
                        ResolvedStudioModel(
                            displayName = override.displayName,
                            modelType = modelType,
                            mediaProviderId = null,
                            localConfigId = override.configId,
                        )
                    is StudioModelOverride.Api ->
                        ResolvedStudioModel(
                            displayName = override.displayName,
                            modelType = modelType,
                            mediaProviderId = null,
                            localConfigId = null,
                        )
                    null ->
                        ResolvedStudioModel(
                            // ENC-1316: a media assignment can name its model only
                            // via presetName (the provider modelName) or its catalog
                            // id when displayName is absent; fall through those
                            // assignment fields before giving up on a name.
                            displayName =
                                assignment?.displayName?.takeIf { it.isNotBlank() }
                                    ?: assignment?.presetName?.takeIf { it.isNotBlank() }
                                    ?: assignment?.effectiveModelId,
                            modelType = modelType,
                            mediaProviderId = assignment?.mediaProviderId,
                            localConfigId = assignment?.localConfigId,
                        )
                }
            }.distinctUntilChanged()

        fun resolveModelType(
            mediaType: MediaCapability,
            settings: GenerationSettings,
        ): ModelType = resolveMediaModelTypeUseCase(mediaType, settings)

        fun revalidateOverrideIfModelTypeChanged(
            overrideCoordinator: StudioModelOverrideCoordinator,
            previousModelType: ModelType,
            mediaType: MediaCapability,
            settings: GenerationSettings,
            scope: CoroutineScope,
        ) {
            val newModelType = resolveModelType(mediaType, settings)
            if (previousModelType == newModelType) return
            val override = overrideCoordinator.state.value.committedOverride ?: return
            if (cachedMediaProviders.isNotEmpty()) {
                if (!override.isEligibleFor(newModelType, cachedMediaProviders)) {
                    overrideCoordinator.clearCommittedOverride()
                }
                return
            }
            scope.launch {
                val providers = getMediaProvidersUseCase().first()
                cachedMediaProviders = providers
                if (!override.isEligibleFor(newModelType, providers)) {
                    overrideCoordinator.clearCommittedOverride()
                }
            }
        }
    }
