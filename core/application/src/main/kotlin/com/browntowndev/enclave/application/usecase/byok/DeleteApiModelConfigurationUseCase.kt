package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.repository.ByokEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.DefaultModelPort
import com.browntowndev.enclave.application.port.repository.LocalEnabledModelsPort
import com.browntowndev.enclave.application.port.repository.TransactionProviderPort
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LegacyDefaultModelTargetIds
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.resolveDefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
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
        private val byokEnabledModelsPort: ByokEnabledModelsPort,
        private val localEnabledModelsPort: LocalEnabledModelsPort,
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
                // ENC-1045 R1: a replacement disabled in its per-source
                // set is skipped — the deletion fails closed with no
                // assignment and no delete, instead of writing a disabled
                // default directly.
                disabledReplacementError(replacementLocalConfigId, replacementApiConfigId)?.let { message ->
                    return Result.failure(IllegalArgumentException(message))
                }

                suspendRunCatching {
                    needingReassignment.forEach { modelType ->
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
                }.getOrElse { return Result.failure(it) }
            }

            return suspendRunCatching {
                transactionProvider.runInTransaction {
                    apiModelRepository.deleteConfiguration(configurationId)
                }
            }
        }

        /**
         * Rejection message when a replacement is disabled in its per-source
         * set (ENC-1045 R1), or null when every replacement may be assigned.
         * OpenRouter API replacements resolve their provider through the
         * configuration's credentials; other providers are not BYOK-gated.
         */
        private suspend fun disabledReplacementError(
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
        ): String? {
            if (replacementLocalConfigId != null &&
                !localEnabledModelsPort.getState().admitsAssignment(replacementLocalConfigId.value)
            ) {
                return "Replacement model '$replacementLocalConfigId' is not enabled."
            }
            if (replacementApiConfigId != null) {
                val config = apiModelRepository.getConfigurationById(replacementApiConfigId)
                val credentials =
                    config?.let { apiModelRepository.getCredentialsById(it.apiCredentialsId) }
                if (credentials?.provider == ApiProvider.OPENROUTER &&
                    !byokEnabledModelsPort.getState().admitsAssignment(replacementApiConfigId.value)
                ) {
                    return "Replacement model '$replacementApiConfigId' is not enabled."
                }
            }
            return null
        }

        override suspend fun getModelTypesNeedingReassignment(configurationId: ApiModelConfigurationId): List<ModelType> =
            defaultModelRepository
                .observeDefaults()
                .first()
                .filter { it.apiConfigId == configurationId }
                .map { it.modelType }
    }
