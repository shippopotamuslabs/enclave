package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.byok.DeleteApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.byok.DeleteApiModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.modelconfig.DeleteLocalModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.DeleteLocalModelUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.DeleteModelPackUseCase
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.resolveDefaultModelTarget
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

open class ExecuteModelDeletionWithReassignmentUseCase
    @Inject
    constructor(
        private val deleteLocalModelUseCase: DeleteLocalModelUseCase,
        private val deleteLocalModelConfigurationUseCase: DeleteLocalModelConfigurationUseCase,
        private val deleteApiCredentialsUseCase: DeleteApiCredentialsUseCase,
        private val deleteApiModelConfigurationUseCase: DeleteApiModelConfigurationUseCase,
        private val setDefaultModelUseCase: SetDefaultModelUseCase,
        private val deleteModelPackUseCase: DeleteModelPackUseCase,
    ) {
        open suspend operator fun invoke(
            target: ModelDeletionTarget,
            modelTypesNeedingReassignment: List<ModelType>,
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
            replacementMediaProviderId: MediaProviderId? = null,
        ): Result<Unit> {
            val isReplacementMissing =
                replacementLocalConfigId == null &&
                    replacementApiConfigId == null &&
                    replacementMediaProviderId == null
            if (modelTypesNeedingReassignment.isNotEmpty() && isReplacementMissing) {
                return Result.failure(IllegalArgumentException("A replacement model is required"))
            }

            if (target is ModelDeletionTarget.LocalModelPreset) {
                val reassignmentFailure =
                    suspendRunCatching {
                        var failure: Throwable? = null
                        for (modelType in modelTypesNeedingReassignment) {
                            val slotFailure =
                                setDefaultModelUseCase(
                                    modelType,
                                    resolveDefaultModelTarget(
                                        localConfigId = replacementLocalConfigId,
                                        apiConfigId = replacementApiConfigId,
                                        mediaProviderId = replacementMediaProviderId,
                                    ),
                                )
                                    .failureOrNull()
                            if (slotFailure != null) {
                                failure = slotFailure
                                break
                            }
                        }
                        failure
                    }.getOrElse { return Result.failure(it) }
                if (reassignmentFailure != null) return Result.failure(reassignmentFailure)
                return suspendRunCatching {
                    deleteLocalModelConfigurationUseCase(target.id).getOrThrow()
                }
            }

            return suspendRunCatching {
                when (target) {
                    is ModelDeletionTarget.LocalModelAsset -> {
                        deleteLocalModelUseCase(
                            modelId = target.id,
                            replacementLocalConfigId = replacementLocalConfigId,
                            replacementApiConfigId = replacementApiConfigId,
                            replacementMediaProviderId = replacementMediaProviderId,
                        ).getOrThrow()
                    }

                    is ModelDeletionTarget.LocalModelPreset -> {
                        deleteLocalModelConfigurationUseCase(target.id).getOrThrow()
                    }

                    is ModelDeletionTarget.ApiProvider -> {
                        deleteApiCredentialsUseCase(
                            id = target.id,
                            replacementLocalConfigId = replacementLocalConfigId,
                            replacementApiConfigId = replacementApiConfigId,
                        ).getOrThrow()
                    }

                    is ModelDeletionTarget.ApiPreset -> {
                        deleteApiModelConfigurationUseCase(
                            configurationId = target.id,
                            replacementLocalConfigId = replacementLocalConfigId,
                            replacementApiConfigId = replacementApiConfigId,
                        ).getOrThrow()
                    }

                    is ModelDeletionTarget.ModelPack -> {
                        deleteModelPackUseCase(
                            packId = target.packId,
                            replacementLocalConfigId = replacementLocalConfigId,
                            replacementApiConfigId = replacementApiConfigId,
                            replacementMediaProviderId = replacementMediaProviderId,
                        ).getOrThrow()
                    }
                }
            }
        }
    }
