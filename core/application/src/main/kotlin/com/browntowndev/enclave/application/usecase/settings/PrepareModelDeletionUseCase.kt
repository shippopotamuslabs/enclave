package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.byok.DeleteApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.byok.DeleteApiModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.byok.GetApiModelAssetsUseCase
import com.browntowndev.enclave.application.usecase.byok.GetDefaultModelsUseCase
import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.media.GetMediaProvidersUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.DeleteLocalModelUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.GetLocalModelAssetsUseCase
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelAsset
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.inference.ModelSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.first
import javax.inject.Inject

open class PrepareModelDeletionUseCase
    // ENC-943 (LongParameterList, 8 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val getDefaultModelsUseCase: GetDefaultModelsUseCase,
        private val getLocalModelAssetsUseCase: GetLocalModelAssetsUseCase,
        private val getApiModelAssetsUseCase: GetApiModelAssetsUseCase,
        private val deleteLocalModelUseCase: DeleteLocalModelUseCase,
        private val deleteApiCredentialsUseCase: DeleteApiCredentialsUseCase,
        private val deleteApiModelConfigurationUseCase: DeleteApiModelConfigurationUseCase,
        private val resolveModelCatalog: ResolveModelCatalogUseCase,
        private val getMediaProvidersUseCase: GetMediaProvidersUseCase,
    ) {
        open suspend operator fun invoke(target: ModelDeletionTarget): PreparedModelDeletion =
            when (target) {
                is ModelDeletionTarget.LocalModelAsset -> prepareLocalModelAsset(target.id)
                is ModelDeletionTarget.LocalModelPreset -> prepareLocalModelPreset(target.id)
                is ModelDeletionTarget.ApiProvider -> prepareApiProvider(target.id)
                is ModelDeletionTarget.ApiPreset -> prepareApiPreset(target.id)
                is ModelDeletionTarget.ModelPack -> prepareModelPack(target.packId)
            }

        private suspend fun prepareModelPack(packId: String): PreparedModelDeletion {
            val catalog = resolveModelCatalog().getOrNull() ?: return PreparedModelDeletion.Ready(ModelDeletionTarget.ModelPack(packId))
            val pack = catalog.packById(packId) ?: return PreparedModelDeletion.Ready(ModelDeletionTarget.ModelPack(packId))
            val diffusionId =
                pack.diffusionMember()
                    ?.asset
                    ?.metadata
                    ?.id
                    ?: return PreparedModelDeletion.Ready(ModelDeletionTarget.ModelPack(packId))
            return when (val prepared = prepareLocalModelAsset(diffusionId)) {
                PreparedModelDeletion.BlockedLastModel -> prepared
                is PreparedModelDeletion.Ready ->
                    PreparedModelDeletion.Ready(
                        target = ModelDeletionTarget.ModelPack(packId),
                        modelTypesNeedingReassignment = prepared.modelTypesNeedingReassignment,
                        reassignmentCandidates = prepared.reassignmentCandidates,
                    )
            }
        }

        private suspend fun prepareLocalModelAsset(id: LocalModelId): PreparedModelDeletion {
            if (deleteLocalModelUseCase.isLastModel(id)) {
                return PreparedModelDeletion.BlockedLastModel
            }

            val localAssets = getLocalModelAssetsUseCase().first()
            val apiAssets = getApiModelAssetsUseCase().first()
            val needingReassignment = deleteLocalModelUseCase.getModelTypesNeedingReassignment(id)
            if (needingReassignment.isEmpty()) {
                return PreparedModelDeletion.Ready(target = ModelDeletionTarget.LocalModelAsset(id))
            }

            val deletedAsset = localAssets.find { it.metadata.id == id }
            val requiresApiVisionOnly = ModelType.VISION in needingReassignment
            val requiresVisionCompatibility =
                requiresApiVisionOnly || deletedAsset?.metadata?.isMultimodal == true
            return PreparedModelDeletion.Ready(
                target = ModelDeletionTarget.LocalModelAsset(id),
                modelTypesNeedingReassignment = needingReassignment,
                reassignmentCandidates =
                    buildReassignmentCandidates(
                        localAssets = localAssets,
                        apiAssets = apiAssets,
                        excludeLocalModelId = id,
                        requireVisionCompatibility = requiresVisionCompatibility,
                        requireApiVisionOnly = requiresApiVisionOnly,
                        modelTypesNeedingReassignment = needingReassignment,
                    ),
            )
        }

        private suspend fun prepareLocalModelPreset(id: LocalModelConfigurationId): PreparedModelDeletion {
            val defaults = getDefaultModelsUseCase().first()
            val needingReassignment = defaults.filter { it.localConfigId == id }.map { it.modelType }
            if (needingReassignment.isEmpty()) {
                return PreparedModelDeletion.Ready(target = ModelDeletionTarget.LocalModelPreset(id))
            }

            val localAssets = getLocalModelAssetsUseCase().first()
            val apiAssets = getApiModelAssetsUseCase().first()
            val deletedAsset = localAssets.find { asset -> asset.configurations.any { it.id == id } }
            val requiresApiVisionOnly = ModelType.VISION in needingReassignment
            val requiresVisionCompatibility =
                requiresApiVisionOnly || deletedAsset?.metadata?.isMultimodal == true
            return PreparedModelDeletion.Ready(
                target = ModelDeletionTarget.LocalModelPreset(id),
                modelTypesNeedingReassignment = needingReassignment,
                reassignmentCandidates =
                    buildReassignmentCandidates(
                        localAssets = localAssets,
                        apiAssets = apiAssets,
                        excludeLocalConfigId = id,
                        requireVisionCompatibility = requiresVisionCompatibility,
                        requireApiVisionOnly = requiresApiVisionOnly,
                        modelTypesNeedingReassignment = needingReassignment,
                    ),
            )
        }

        private suspend fun prepareApiProvider(id: ApiCredentialsId): PreparedModelDeletion {
            if (deleteApiCredentialsUseCase.isLastModel(id)) {
                return PreparedModelDeletion.BlockedLastModel
            }

            val needingReassignment = deleteApiCredentialsUseCase.getModelTypesNeedingReassignment(id)
            if (needingReassignment.isEmpty()) {
                return PreparedModelDeletion.Ready(target = ModelDeletionTarget.ApiProvider(id))
            }

            return PreparedModelDeletion.Ready(
                target = ModelDeletionTarget.ApiProvider(id),
                modelTypesNeedingReassignment = needingReassignment,
                reassignmentCandidates =
                    buildReassignmentCandidates(
                        localAssets = getLocalModelAssetsUseCase().first(),
                        apiAssets = getApiModelAssetsUseCase().first(),
                        excludeApiCredentialsId = id,
                        requireVisionCompatibility = false,
                        requireApiVisionOnly = false,
                    ),
            )
        }

        private suspend fun prepareApiPreset(id: ApiModelConfigurationId): PreparedModelDeletion {
            val needingReassignment = deleteApiModelConfigurationUseCase.getModelTypesNeedingReassignment(id)
            if (needingReassignment.isEmpty()) {
                return PreparedModelDeletion.Ready(target = ModelDeletionTarget.ApiPreset(id))
            }

            val apiAssets = getApiModelAssetsUseCase().first()
            val deletedPreset = apiAssets.flatMap { it.configurations }.find { it.id == id }
            val requiresApiVisionOnly = ModelType.VISION in needingReassignment
            val requiresVisionCompatibility =
                requiresApiVisionOnly || deletedPreset?.isMultimodal == true

            return PreparedModelDeletion.Ready(
                target = ModelDeletionTarget.ApiPreset(id),
                modelTypesNeedingReassignment = needingReassignment,
                reassignmentCandidates =
                    buildReassignmentCandidates(
                        localAssets = getLocalModelAssetsUseCase().first(),
                        apiAssets = apiAssets,
                        excludeApiConfigId = id,
                        requireVisionCompatibility = requiresVisionCompatibility,
                        requireApiVisionOnly = requiresApiVisionOnly,
                    ),
            )
        }

        // ENC-943 (LongParameterList, 9 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        private suspend fun buildReassignmentCandidates(
            localAssets: List<LocalModelAsset>,
            apiAssets: List<ApiModelAsset>,
            excludeLocalModelId: LocalModelId? = null,
            excludeLocalConfigId: LocalModelConfigurationId? = null,
            excludeApiCredentialsId: ApiCredentialsId? = null,
            excludeApiConfigId: ApiModelConfigurationId? = null,
            requireVisionCompatibility: Boolean,
            requireApiVisionOnly: Boolean,
            modelTypesNeedingReassignment: List<ModelType> = emptyList(),
        ): List<ReassignmentCandidate> {
            val candidates = mutableListOf<ReassignmentCandidate>()

            if (!requireApiVisionOnly) {
                candidates.addAll(
                    localCandidates(
                        localAssets = localAssets,
                        excludeLocalModelId = excludeLocalModelId,
                        excludeLocalConfigId = excludeLocalConfigId,
                        requireVisionCompatibility = requireVisionCompatibility,
                    ),
                )
            }

            candidates.addAll(
                apiCandidates(
                    apiAssets = apiAssets,
                    excludeApiCredentialsId = excludeApiCredentialsId,
                    excludeApiConfigId = excludeApiConfigId,
                    requireVisionCompatibility = requireVisionCompatibility,
                ),
            )

            if (ModelType.IMAGE_GENERATION in modelTypesNeedingReassignment) {
                candidates.addAll(mediaCandidates())
            }

            return candidates
        }

        /** On-device reassignment candidates, skipping the excluded model/config and non-vision assets when required. */
        private fun localCandidates(
            localAssets: List<LocalModelAsset>,
            excludeLocalModelId: LocalModelId?,
            excludeLocalConfigId: LocalModelConfigurationId?,
            requireVisionCompatibility: Boolean,
        ): List<ReassignmentCandidate> {
            val candidates = mutableListOf<ReassignmentCandidate>()

            localAssets.forEach { asset ->
                if (asset.metadata.id == excludeLocalModelId) return@forEach
                if (requireVisionCompatibility && !asset.metadata.isMultimodal) return@forEach

                asset.configurations.forEach { config ->
                    if (config.id == excludeLocalConfigId) return@forEach
                    candidates.add(
                        ReassignmentCandidate(
                            configId = config.id,
                            source = ModelSource.ON_DEVICE,
                            assetDisplayName = asset.metadata.displayName,
                            configDisplayName = config.displayName,
                            localModelId = asset.metadata.id,
                        ),
                    )
                }
            }

            return candidates
        }

        /** API reassignment candidates, skipping the excluded credentials/config and non-vision configs when required. */
        private fun apiCandidates(
            apiAssets: List<ApiModelAsset>,
            excludeApiCredentialsId: ApiCredentialsId?,
            excludeApiConfigId: ApiModelConfigurationId?,
            requireVisionCompatibility: Boolean,
        ): List<ReassignmentCandidate> {
            val candidates = mutableListOf<ReassignmentCandidate>()

            apiAssets.forEach { asset ->
                if (asset.credentials.id == excludeApiCredentialsId) return@forEach

                asset.configurations.forEach { config ->
                    if (config.id == excludeApiConfigId) return@forEach
                    if (requireVisionCompatibility && !config.isMultimodal) return@forEach
                    candidates.add(
                        ReassignmentCandidate(
                            configId = config.id,
                            source = ModelSource.API,
                            assetDisplayName = asset.credentials.displayName,
                            configDisplayName = config.displayName,
                            providerName = asset.credentials.provider.name,
                            apiCredentialsId = asset.credentials.id,
                        ),
                    )
                }
            }

            return candidates
        }

        /** Media-provider candidates for a reassigned IMAGE_GENERATION slot. */
        private suspend fun mediaCandidates(): List<ReassignmentCandidate> {
            val candidates = mutableListOf<ReassignmentCandidate>()
            val mediaProviders = getMediaProvidersUseCase().first()
            mediaProviders
                .filter { it.capability == MediaCapability.IMAGE }
                .forEach { provider ->
                    candidates.add(
                        ReassignmentCandidate(
                            mediaProviderId = provider.id,
                            source = ModelSource.API,
                            assetDisplayName = provider.displayName,
                            configDisplayName = provider.modelName ?: provider.capability.displayName,
                            providerName = provider.provider.name,
                        ),
                    )
                }
            return candidates
        }
    }
