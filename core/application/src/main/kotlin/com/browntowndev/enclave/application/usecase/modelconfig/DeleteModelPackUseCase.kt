package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.MediaProviderId
import com.browntowndev.enclave.domain.model.download.ModelFileName
import com.browntowndev.enclave.domain.model.download.ModelPackRole
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.application.port.download.ModelFileScannerPort
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.repository.UtilityModelPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

open class DeleteModelPackUseCase
    @Inject
    constructor(
        private val deleteLocalModel: DeleteLocalModelUseCase,
        private val utilityModelRepository: UtilityModelPort,
        private val modelFileScanner: ModelFileScannerPort,
        private val resolveModelCatalog: ResolveModelCatalogUseCase,
        private val optionalPackDecisionPort: OptionalPackDecisionPort,
    ) {
        open suspend operator fun invoke(
            packId: String,
            replacementLocalConfigId: LocalModelConfigurationId? = null,
            replacementApiConfigId: ApiModelConfigurationId? = null,
            replacementMediaProviderId: MediaProviderId? = null,
        ): Result<Unit> {
            val catalog = resolveModelCatalog().getOrElse { return Result.failure(it) }
            val pack =
                catalog.packById(packId)
                    ?: return Result.failure(IllegalArgumentException("Unknown model pack: $packId"))

            val diffusion =
                pack.diffusionMember()
                    ?: return Result.failure(IllegalStateException("Pack $packId is missing diffusion member"))

            return suspendRunCatching {
                deleteLocalModel(
                    modelId = diffusion.asset.metadata.id,
                    replacementLocalConfigId = replacementLocalConfigId,
                    replacementApiConfigId = replacementApiConfigId,
                    replacementMediaProviderId = replacementMediaProviderId,
                )

                pack.members
                    .filter { it.role != ModelPackRole.DIFFUSION }
                    .forEach { member ->
                        val utilityType =
                            member.asset.metadata.utilityType
                                ?: return@forEach
                        utilityModelRepository.getByUtilityType(utilityType)?.let { metadata ->
                            utilityModelRepository.softDelete(metadata.id)
                        }
                    }

                pack.members.forEach { member ->
                    modelFileScanner.deleteModelFileByLocalFileName(ModelFileName(member.asset.metadata.localFileName))
                }
                optionalPackDecisionPort.setDecision(packId, OptionalPackDecision.NOT_CHOSEN)
            }
        }
    }
