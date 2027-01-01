package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.ByokEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LegacyDefaultModelTargetIds
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.resolveDefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * Use case for soft-deleting a local model.
 *
 * Soft-delete strategy:
 * - Preserve LocalModelEntity (metadata for re-download)
 * - Hard-delete all LocalModelConfigurationEntity rows for this model
 * - If model has a config that is a default, require reassignment BEFORE deletion
 * - User can reassign to a config from a DIFFERENT local model OR an API model config
 */
open class DeleteLocalModelUseCase
    @Inject
    constructor(
        private val localModelRepository: LocalModelPort,
        private val defaultModelRepository: DefaultModelPort,
        private val modelFileScanner: ModelFileScannerPort,
        private val apiModelRepository: ApiModelPort,
        private val localEnabledModelsPort: LocalEnabledModelsPort,
        private val byokEnabledModelsPort: ByokEnabledModelsPort,
    ) {
        /**
         * Deletes a local model with optional reassignment of its default slot.
         *
         * @param modelId The LocalModelEntity ID to soft-delete
         * @param replacementLocalConfigId Replacement local config ID (from a different model), or null
         * @param replacementApiConfigId Replacement API config ID, or null
         * @param replacementMediaProviderId Replacement media provider for slots such as IMAGE_GENERATION, or null
         * @return Result.success(Unit) on success, Result.failure if it's the last model or error occurs
         */
        open suspend operator fun invoke(
            modelId: LocalModelId,
            replacementLocalConfigId: LocalModelConfigurationId? = null,
            replacementApiConfigId: ApiModelConfigurationId? = null,
            replacementMediaProviderId: MediaProviderId? = null,
        ): Result<Unit> {
            // Step 1: Block deletion if this is the last model
            val lastModel =
                suspendRunCatching { isLastModel(modelId) }.getOrElse { return Result.failure(it) }
            if (lastModel) {
                return Result.failure(
                    IllegalStateException("Cannot delete the last model. At least one local or API model must remain."),
                )
            }

            // Step 2: Check if reassignment is needed
            val needingReassignment =
                suspendRunCatching { getModelTypesNeedingReassignment(modelId) }
                    .getOrElse { return Result.failure(it) }

            if (needingReassignment.isNotEmpty()) {
                // Reassignment required but no replacement given - this is a precondition failure
                // The UI should have called getModelTypesNeedingReassignment first and shown dialog
                val reassignment =
                    reassignDefaults(
                        needingReassignment,
                        replacementLocalConfigId,
                        replacementApiConfigId,
                        replacementMediaProviderId,
                    )
                if (reassignment.isFailure) return reassignment
            }

            // Step 4: Soft-delete the model
            return suspendRunCatching {
                // Delete physical file
                modelFileScanner.deleteModelFile(modelId)

                // Hard delete ALL configs for this model
                localModelRepository.deleteAllConfigurationsForAsset(modelId)

                // LocalModelEntity is PRESERVED (soft-delete - metadata for re-download)
                // NOT calling localModelRepository.deleteLocalModelMetadata() which would hard-delete
            }
        }

        private suspend fun reassignDefaults(
            modelTypes: List<ModelType>,
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
            replacementMediaProviderId: MediaProviderId?,
        ): Result<Unit> {
            if (replacementLocalConfigId == null && replacementApiConfigId == null && replacementMediaProviderId == null) {
                return Result.failure(
                    IllegalArgumentException("Reassignment is required but no replacement was provided"),
                )
            }
            // ENC-1045 R1: a replacement disabled in its per-source set is
            // skipped — the deletion fails closed with no assignment and
            // no delete, instead of writing a disabled default directly.
            replacementLocalConfigId?.let { replacementId ->
                if (!localEnabledModelsPort.getState().admitsAssignment(replacementId.value)) {
                    return Result.failure(
                        IllegalArgumentException("Replacement model '$replacementId' is not enabled."),
                    )
                }
            }
            replacementApiConfigId?.let { replacementId ->
                val config = apiModelRepository.getConfigurationById(replacementId)
                val credentials =
                    config?.let { apiModelRepository.getCredentialsById(it.apiCredentialsId) }
                if (credentials?.provider == ApiProvider.OPENROUTER &&
                    !byokEnabledModelsPort.getState().admitsAssignment(replacementId.value)
                ) {
                    return Result.failure(
                        IllegalArgumentException("Replacement model '$replacementId' is not enabled."),
                    )
                }
            }
            // Step 3: Perform reassignment for ALL slots using this model
            return suspendRunCatching {
                modelTypes.forEach { modelType ->
                    defaultModelRepository.setDefault(
                        modelType = modelType,
                        target =
                            resolveDefaultModelTarget(
                                LegacyDefaultModelTargetIds(
                                    localConfigId = replacementLocalConfigId,
                                    apiConfigId = replacementApiConfigId,
                                    mediaProviderId = replacementMediaProviderId,
                                ),
                            ),
                    )
                }
            }
        }

        /**
         * Checks if a model has any config that is currently a default.
         * Returns the ModelType(s) that would need reassignment before deletion.
         *
         * A model needs reassignment if any of its configs are pointed to by a DefaultModelEntity.
         */
        suspend fun getModelTypesNeedingReassignment(modelId: LocalModelId): List<ModelType> {
            // Get all configs for this model
            val modelConfigs = localModelRepository.getAllConfigurationsForAsset(modelId)
            val modelConfigIds = modelConfigs.map { it.id }.toSet()

            if (modelConfigIds.isEmpty()) return emptyList()

            // For each default, check if it points to a config on this model
            // This requires synchronous collection of the flow
            return defaultModelRepository
                .observeDefaults()
                .first()
                .filter { default -> default.localConfigId != null && default.localConfigId in modelConfigIds }
                .map { it.modelType }
        }

        /**
         * Checks if the given model ID is the only remaining model (local or API).
         * If so, deletion should be blocked.
         *
         * Returns true when:
         * - There is exactly one local model registered AND it is the given modelId
         * - AND there are zero API models configured
         */
        suspend fun isLastModel(modelId: LocalModelId): Boolean {
            val registeredModels = localModelRepository.getAllLocalAssets()

            val hasApiModels = apiModelRepository.getAllCredentials().isNotEmpty()
            val hasOnlyOneLocalModel = registeredModels.size == 1
            val thisIsTheOnlyLocalModel = registeredModels.any { it.metadata.id == modelId }

            return hasOnlyOneLocalModel && thisIsTheOnlyLocalModel && !hasApiModels
        }
    }
