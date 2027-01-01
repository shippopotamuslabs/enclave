package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LegacyDefaultModelTargetIds
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.resolveDefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.flow.first
import javax.inject.Inject

interface DeleteApiCredentialsUseCase {
    suspend operator fun invoke(
        id: ApiCredentialsId,
        replacementLocalConfigId: LocalModelConfigurationId? = null,
        replacementApiConfigId: ApiModelConfigurationId? = null,
    ): Result<Unit>

    suspend fun getModelTypesNeedingReassignment(id: ApiCredentialsId): List<ModelType>

    suspend fun isLastModel(id: ApiCredentialsId): Boolean
}

class DeleteApiCredentialsUseCaseImpl
    @Inject
    constructor(
        private val apiModelRepository: ApiModelPort,
        private val localModelRepository: LocalModelPort,
        private val defaultModelRepository: DefaultModelPort,
        private val transactionProvider: TransactionProviderPort,
    ) : DeleteApiCredentialsUseCase {
        override suspend fun invoke(
            id: ApiCredentialsId,
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
        ): Result<Unit> {
            val lastModel =
                suspendRunCatching { isLastModel(id) }.getOrElse { return Result.failure(it) }
            if (lastModel) {
                return Result.failure(
                    IllegalStateException("Cannot delete the last model. At least one local or API model must remain."),
                )
            }

            val needingReassignment =
                suspendRunCatching { getModelTypesNeedingReassignment(id) }.getOrElse { return Result.failure(it) }

            if (needingReassignment.isNotEmpty()) {
                val reassignment =
                    reassignDefaults(needingReassignment, replacementLocalConfigId, replacementApiConfigId)
                if (reassignment.isFailure) return reassignment
            }

            return suspendRunCatching {
                transactionProvider.runInTransaction {
                    apiModelRepository.deleteCredentials(id)
                }
            }
        }

        private suspend fun reassignDefaults(
            modelTypes: List<ModelType>,
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
        ): Result<Unit> {
            if (replacementLocalConfigId == null && replacementApiConfigId == null) {
                return Result.failure(
                    IllegalArgumentException("Reassignment is required but no replacement was provided"),
                )
            }
            return suspendRunCatching {
                modelTypes.forEach { modelType ->
                    defaultModelRepository.setDefault(
                        modelType = modelType,
                        target =
                            resolveDefaultModelTarget(
                                LegacyDefaultModelTargetIds(
                                    localConfigId = replacementLocalConfigId,
                                    apiConfigId = replacementApiConfigId,
                                ),
                            ),
                    )
                }
            }
        }

        override suspend fun getModelTypesNeedingReassignment(id: ApiCredentialsId): List<ModelType> {
            val modelConfigs = apiModelRepository.getConfigurationsForCredentials(id)
            val modelConfigIds = modelConfigs.map { it.id }.toSet()

            if (modelConfigIds.isEmpty()) return emptyList()

            return defaultModelRepository
                .observeDefaults()
                .first()
                .filter { default -> default.apiConfigId != null && default.apiConfigId in modelConfigIds }
                .map { it.modelType }
        }

        override suspend fun isLastModel(id: ApiCredentialsId): Boolean {
            val registeredModels = localModelRepository.getAllLocalAssets()
            val allApiCredentials = apiModelRepository.getAllCredentials()

            val hasLocalModels = registeredModels.isNotEmpty()
            val hasOnlyOneApiModel = allApiCredentials.size == 1
            val thisIsTheOnlyApiModel = allApiCredentials.any { it.id == id }

            return hasOnlyOneApiModel && thisIsTheOnlyApiModel && !hasLocalModels
        }
    }
