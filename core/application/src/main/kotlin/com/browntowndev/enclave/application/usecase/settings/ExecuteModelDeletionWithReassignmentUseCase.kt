package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.byok.DeleteApiCredentialsUseCase
import com.browntowndev.enclave.application.usecase.byok.DeleteApiModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.byok.SetDefaultModelUseCase
import com.browntowndev.enclave.application.usecase.byok.failureOrNull
import com.browntowndev.enclave.application.usecase.modelconfig.DeleteLocalModelConfigurationUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.DeleteLocalModelUseCase
import com.browntowndev.enclave.application.usecase.modelconfig.DeleteModelPackUseCase
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LegacyDefaultModelTargetIds
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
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
            if (
                modelTypesNeedingReassignment.isNotEmpty() &&
                isReplacementMissing(
                    replacementLocalConfigId = replacementLocalConfigId,
                    replacementApiConfigId = replacementApiConfigId,
                    replacementMediaProviderId = replacementMediaProviderId,
                )
            ) {
                return Result.failure(IllegalArgumentException("A replacement model is required"))
            }

            if (target is ModelDeletionTarget.LocalModelPreset) {
                return deleteLocalModelPreset(
                    target = target,
                    modelTypesNeedingReassignment = modelTypesNeedingReassignment,
                    replacementLocalConfigId = replacementLocalConfigId,
                    replacementApiConfigId = replacementApiConfigId,
                    replacementMediaProviderId = replacementMediaProviderId,
                )
            }

            return deleteByTarget(
                target = target,
                replacementLocalConfigId = replacementLocalConfigId,
                replacementApiConfigId = replacementApiConfigId,
                replacementMediaProviderId = replacementMediaProviderId,
            )
        }

        /** Whether no replacement of any kind (local, API, or media) was supplied. */
        private fun isReplacementMissing(
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
            replacementMediaProviderId: MediaProviderId?,
        ): Boolean =
            replacementLocalConfigId == null &&
                replacementApiConfigId == null &&
                replacementMediaProviderId == null

        /**
         * Deletes a local preset after repointing every affected slot at the replacement:
         * reassignment runs first and aborts the delete on any failure.
         */
        private suspend fun deleteLocalModelPreset(
            target: ModelDeletionTarget.LocalModelPreset,
            modelTypesNeedingReassignment: List<ModelType>,
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
            replacementMediaProviderId: MediaProviderId?,
        ): Result<Unit> {
            val reassignmentFailure =
                suspendRunCatching {
                    firstReassignmentFailure(
                        modelTypesNeedingReassignment = modelTypesNeedingReassignment,
                        replacementLocalConfigId = replacementLocalConfigId,
                        replacementApiConfigId = replacementApiConfigId,
                        replacementMediaProviderId = replacementMediaProviderId,
                    )
                }.getOrElse { return Result.failure(it) }
            if (reassignmentFailure != null) return Result.failure(reassignmentFailure)
            return suspendRunCatching {
                deleteLocalModelConfigurationUseCase(target.id).getOrThrow()
            }
        }

        /**
         * Repoints each affected slot at the replacement, returning the first slot
         * failure (stopping there) or null when every slot was reassigned.
         */
        private suspend fun firstReassignmentFailure(
            modelTypesNeedingReassignment: List<ModelType>,
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
            replacementMediaProviderId: MediaProviderId?,
        ): Throwable? {
            for (modelType in modelTypesNeedingReassignment) {
                val slotFailure =
                    setDefaultModelUseCase(
                        modelType,
                        resolveDefaultModelTarget(
                            LegacyDefaultModelTargetIds(
                                localConfigId = replacementLocalConfigId,
                                apiConfigId = replacementApiConfigId,
                                mediaProviderId = replacementMediaProviderId,
                            ),
                        ),
                    ).failureOrNull()
                if (slotFailure != null) {
                    return slotFailure
                }
            }
            return null
        }

        /** Deletes [target] through its kind-specific use case, forwarding the replacements. */
        private suspend fun deleteByTarget(
            target: ModelDeletionTarget,
            replacementLocalConfigId: LocalModelConfigurationId?,
            replacementApiConfigId: ApiModelConfigurationId?,
            replacementMediaProviderId: MediaProviderId?,
        ): Result<Unit> =
            suspendRunCatching {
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
