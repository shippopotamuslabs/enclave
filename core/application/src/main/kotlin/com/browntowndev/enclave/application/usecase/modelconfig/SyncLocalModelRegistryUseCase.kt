package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.LocalModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.SlotResolvedLocalModel
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import javax.inject.Inject

open class SyncLocalModelRegistryUseCase
    @Inject
    constructor(
        private val localModelRepository: LocalModelPort,
        private val defaultModelRepository: DefaultModelPort,
        private val transactionProvider: TransactionProviderPort,
        private val localEnabledModelsPort: LocalEnabledModelsPort,
    ) {
        /**
         * Syncs a local model asset to the registry.
         *
         * Uses the configId from the LocalModelConfiguration as the authoritative ID.
         * If a config with the same configId exists, it will be updated; otherwise a new config is created.
         *
         * @param modelType The model type slot (VISION, DRAFT_ONE, etc.)
         * @param asset The local model asset to sync
         * @return SlotResolvedLocalModel containing the synced asset and configuration
         */
        open suspend operator fun invoke(
            modelType: ModelType,
            asset: LocalModelAsset,
            assignAsDefault: Boolean = true,
        ): SlotResolvedLocalModel =
            transactionProvider.runInTransaction {
                val assetId = localModelRepository.upsertLocalAsset(asset)

                if (asset.isSoftDeleted) {
                    require(false) { "Asset must contain at least one configuration" }
                }

                // Find the specific config that is assigned to this modelType
                val primaryConfig =
                    primaryConfigFor(
                        asset = asset,
                        modelType = modelType,
                    )

                // Check if there is an existing assignment for this model type
                val existingAssignment = defaultModelRepository.getDefault(modelType)

                val persistedConfigId =
                    upsertAllConfigurations(
                        asset = asset,
                        assetId = assetId,
                        primaryConfig = primaryConfig,
                        existingAssignment = existingAssignment,
                        modelType = modelType,
                    )

                // ENC-1045 R1: a config disabled in the local set is
                // synced but never assigned as a default; the slot keeps
                // its existing (empty) assignment until the user enables
                // the config and assigns it.
                if (assignAsDefault &&
                    existingAssignment == null &&
                    localEnabledModelsPort.getState().admitsAssignment(persistedConfigId.value)
                ) {
                    defaultModelRepository.setDefault(modelType, target = DefaultModelTarget.Local(persistedConfigId))
                }

                loadPersisted(
                    modelType = modelType,
                    assetId = assetId,
                    persistedConfigId = persistedConfigId,
                )
            }

        /** The config assigned to [modelType], falling back to the asset's first configuration. */
        private fun primaryConfigFor(
            asset: LocalModelAsset,
            modelType: ModelType,
        ): LocalModelConfiguration =
            asset.configurations.find { modelType in it.defaultAssignments }
                ?: asset.configurations.first()

        /**
         * Upserts every configuration of [asset] and returns the persisted primary config id.
         * The primary config reuses the existing assignment's id when it already references
         * the same config; an empty (user-created) id is left for the repository to generate.
         */
        private suspend fun upsertAllConfigurations(
            asset: LocalModelAsset,
            assetId: com.browntowndev.enclave.domain.model.config.LocalModelId,
            primaryConfig: LocalModelConfiguration,
            existingAssignment: DefaultModelAssignment?,
            modelType: ModelType,
        ): LocalModelConfigurationId {
            // Use the configId from the config as the authoritative ID
            // If configId is empty (user-created config), let the repository generate one
            val configId = primaryConfig.id.takeIf { it.value.isNotEmpty() }

            // Determine the config ID to use:
            // 1. If existing assignment references the same config, reuse it
            // 2. Otherwise use the configId from the primary config (or null to generate new)
            val finalConfigId =
                when {
                    existingAssignment?.localConfigId != null && configId == null -> {
                        // Existing assignment but new user config - generate new ID
                        null
                    }
                    existingAssignment?.localConfigId == configId -> {
                        // Same config ID as existing assignment - reuse it
                        existingAssignment?.localConfigId
                    }
                    else -> {
                        // Use the configId from the primary config (may be null to generate new)
                        configId
                    }
                }

            var persistedPrimaryConfigId: LocalModelConfigurationId? = null

            // Upsert all configurations for the asset
            asset.configurations.forEach { config ->
                val isPrimary = (config == primaryConfig)
                val idToUse =
                    when {
                        isPrimary -> finalConfigId ?: LocalModelConfigurationId("")
                        config.id.value.isNotEmpty() -> config.id
                        else -> LocalModelConfigurationId("")
                    }

                val configToPersist =
                    config.copy(
                        id = idToUse,
                        localModelId = assetId,
                    )

                val returnedId = localModelRepository.upsertLocalConfiguration(configToPersist)
                if (isPrimary) {
                    persistedPrimaryConfigId = returnedId
                }
            }

            return requireNotNull(persistedPrimaryConfigId) {
                "Primary configuration for $modelType was not persisted"
            }
        }

        /** Reloads the synced asset and primary config after activation. */
        private suspend fun loadPersisted(
            modelType: ModelType,
            assetId: com.browntowndev.enclave.domain.model.config.LocalModelId,
            persistedConfigId: LocalModelConfigurationId,
        ): SlotResolvedLocalModel {
            val finalAsset =
                localModelRepository.getAssetById(assetId)
                    ?: throw IllegalStateException("Failed to load asset after activation")
            val finalConfig =
                finalAsset.configurations.find { it.id == persistedConfigId }
                    ?: throw IllegalStateException("Failed to load config after activation")

            return SlotResolvedLocalModel(modelType, finalAsset, finalConfig)
        }
    }
