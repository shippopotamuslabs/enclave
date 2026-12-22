package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.resolveDefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.flow.first
import javax.inject.Inject

interface DeleteApiModelConfigurationUseCase {
    suspend operator fun invoke(
        configurationId: ApiModelConfigurationId,
        replacementLocalConfigId: LocalModelConfigurationId? = null,
        replacementApiConfigId: ApiModelConfigurationId? = null,
    ): Result<Unit>

    suspend fun getModelTypesNeedingReassignment(configurationId: ApiModelConfigurationId): List<ModelType>
}

class DeleteApiModelConfigurationUseCaseImpl
    @Inject
    constructor(
        private val apiModelRepository: ApiModelPort,
        private val defaultModelRepository: DefaultModelPort,
        private val transactionProvider: TransactionProviderPort,
    ) : DeleteApiModelConfigurationUseCase {
        override suspend fun invoke(
            configurationId: ApiModelConfigurationId,
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
        ): Result<Unit> {
            val needingReassignment =
                suspendRunCatching { getModelTypesNeedingReassignment(configurationId) }
                    .getOrElse { return Result.failure(it) }

            if (needingReassignment.isNotEmpty()) {
                if (replacementLocalConfigId == null && replacementApiConfigId == null) {
                    return Result.failure(
                        IllegalArgumentException("Reassignment is required but no replacement was provided"),
                    )
                }

                suspendRunCatching {
                    needingReassignment.forEach { modelType ->
                        defaultModelRepository.setDefault(
                            modelType = modelType,
                            target =
                                resolveDefaultModelTarget(
                                    localConfigId = replacementLocalConfigId,
                                    apiConfigId = replacementApiConfigId,
                                ),
                        )
                    }
                }.getOrElse { return Result.failure(it) }
            }

            return suspendRunCatching {
                transactionProvider.runInTransaction {
                    apiModelRepository.deleteConfiguration(configurationId)
                }
            }
        }

        override suspend fun getModelTypesNeedingReassignment(configurationId: ApiModelConfigurationId): List<ModelType> =
            defaultModelRepository
                .observeDefaults()
                .first()
                .filter { it.apiConfigId == configurationId }
                .map { it.modelType }
    }
