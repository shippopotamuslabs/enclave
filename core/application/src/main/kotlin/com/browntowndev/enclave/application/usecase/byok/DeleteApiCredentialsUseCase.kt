package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.repository.TransactionProvider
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
        private val transactionProvider: TransactionProvider,
    ) : DeleteApiCredentialsUseCase {
        override suspend fun invoke(
            id: ApiCredentialsId,
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
        ): Result<Unit> =
            suspendRunCatching {
                if (isLastModel(id)) {
                    throw IllegalStateException("Cannot delete the last model. At least one local or API model must remain.")
                }

                val needingReassignment = getModelTypesNeedingReassignment(id)

                if (needingReassignment.isNotEmpty()) {
                    require(replacementLocalConfigId != null || replacementApiConfigId != null) {
                        "Reassignment is required but no replacement was provided"
                    }

                    needingReassignment.forEach { modelType ->
                        defaultModelRepository.setDefault(
                            modelType = modelType,
                            localConfigId = replacementLocalConfigId,
                            apiConfigId = replacementApiConfigId,
                        )
                    }
                }

                transactionProvider.runInTransaction {
                    apiModelRepository.deleteCredentials(id)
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
