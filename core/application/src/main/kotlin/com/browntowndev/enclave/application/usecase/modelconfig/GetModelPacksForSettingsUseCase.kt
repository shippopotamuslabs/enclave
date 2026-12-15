package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.domain.model.download.FileStatus
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.ModelPack
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelPackRole
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.OptionalPackStatus
import com.browntowndev.enclave.domain.model.download.resolveOptionalPackStatus
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendLabels
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
import com.browntowndev.enclave.application.port.download.ModelDownloadOrchestratorPort
import com.browntowndev.enclave.application.port.download.ModelPackVerifierPort
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.media.LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.repository.UtilityModelPort
import javax.inject.Inject

data class ModelPackSettingsRow(
    val pack: ModelPack,
    val completeness: ModelPackCompleteness,
    /** Diffusion member has zero configs (user soft-deleted the slot model). */
    val isDiffusionSoftDeleted: Boolean,
    /** Pack utility types have no registry row (never installed or already soft-deleted). */
    val areUtilityRegistryEntriesAbsent: Boolean,
    val showDownloadAction: Boolean,
    val disabledReason: String? = null,
    val isEligible: Boolean = true,
    /** SD 1.5 routes to the MNN CPU backend on this device (labels show "(CPU)"). */
    val sd15CpuFallbackActive: Boolean = false,
    val decision: OptionalPackDecision = OptionalPackDecision.NOT_CHOSEN,
    val status: OptionalPackStatus = OptionalPackStatus.NOT_CHOSEN,
)

open class GetModelPacksForSettingsUseCase
    @Inject
    constructor(
        private val resolveModelCatalog: ResolveModelCatalogUseCase,
        private val verifyModelPackCompleteness: VerifyModelPackCompletenessUseCase,
        private val modelPackVerifier: ModelPackVerifierPort,
        private val localModelRepository: LocalModelPort,
        private val utilityModelRepository: UtilityModelPort,
        private val capabilityPort: LocalImageGenerationCapabilityPort,
        private val optionalPackDecisionPort: OptionalPackDecisionPort,
        private val modelDownloadOrchestrator: ModelDownloadOrchestratorPort,
    ) {
        open suspend operator fun invoke(): List<ModelPackSettingsRow> {
            if (!LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED) {
                return emptyList()
            }

            val catalog = resolveModelCatalog().getOrNull()
            val packs = catalog?.packs.orEmpty().filterNot { it.isEssential }
            if (packs.isEmpty()) {
                return emptyList()
            }

            val softDeletedDiffusionShas =
                localModelRepository
                    .getSoftDeletedModels()
                    .map { it.metadata.sha256 }
                    .toSet()

            val capabilities = capabilityPort.getCapabilities()
            val sd15CpuFallbackActive = LocalImageGenerationBackendLabels.sd15CpuFallbackActive(capabilities)
            val decisions = optionalPackDecisionPort.getDecisions()
            val failedShas =
                modelDownloadOrchestrator.downloadState.value.currentDownloads
                    .filter { it.status == FileStatus.FAILED }
                    .mapTo(mutableSetOf()) { it.sha256.lowercase() }

            return packs.map { pack ->
                val completeness =
                    if (catalog != null) {
                        verifyModelPackCompleteness(pack.packId).getOrNull()
                    } else {
                        modelPackVerifier.verifyPack(pack)
                    } ?: incompleteCompleteness(pack)
                val diffusionSha =
                    pack.members
                        .firstOrNull { it.role == ModelPackRole.DIFFUSION }
                        ?.asset
                        ?.metadata
                        ?.sha256
                val diffusionSoftDeleted = diffusionSha != null && diffusionSha in softDeletedDiffusionShas
                val nonDiffusionMembers = pack.members.filter { it.role != ModelPackRole.DIFFUSION }
                val areUtilityRegistryEntriesAbsent =
                    nonDiffusionMembers.isNotEmpty() &&
                        nonDiffusionMembers.all { member ->
                            val utilityType = member.asset.metadata.utilityType ?: return@all true
                            utilityModelRepository.getByUtilityType(utilityType) == null
                        }
                val (isEligible, disabledReason) = packEligibility(pack.packId, capabilities)
                val needsDownloadAction =
                    diffusionSoftDeleted ||
                        areUtilityRegistryEntriesAbsent ||
                        !completeness.isComplete
                val decision = decisions[pack.packId] ?: OptionalPackDecision.NOT_CHOSEN
                val hasFailedDownload =
                    pack.members.any { it.asset.metadata.sha256.lowercase() in failedShas }
                val isRegistered = !diffusionSoftDeleted && !areUtilityRegistryEntriesAbsent
                val status =
                    resolveOptionalPackStatus(
                        decision = decision,
                        isComplete = completeness.isComplete,
                        isRegistered = isRegistered,
                        hasFailedDownload = hasFailedDownload,
                    )
                val showDownloadAction =
                    isEligible &&
                        (decision == OptionalPackDecision.DECLINED || hasFailedDownload || needsDownloadAction)
                val displayPack =
                    if (pack.packId == LocalImagePackIds.SD15) {
                        pack.copy(
                            displayName =
                                LocalImageGenerationBackendLabels.sd15DeviceAware(
                                    pack.displayName,
                                    sd15CpuFallbackActive,
                                ),
                        )
                    } else {
                        pack
                    }
                ModelPackSettingsRow(
                    pack = displayPack,
                    completeness = completeness,
                    isDiffusionSoftDeleted = diffusionSoftDeleted,
                    areUtilityRegistryEntriesAbsent = areUtilityRegistryEntriesAbsent,
                    showDownloadAction = showDownloadAction,
                    disabledReason = disabledReason,
                    isEligible = isEligible,
                    sd15CpuFallbackActive = sd15CpuFallbackActive,
                    decision = decision,
                    status = status,
                )
            }
        }

        private fun packEligibility(
            packId: String,
            capabilities: LocalImageGenerationCapabilities,
        ): Pair<Boolean, String?> =
            when (packId) {
                LocalImagePackIds.SDXL -> {
                    val isEligible = capabilities.sdxlNpuSupported == LocalImageGenTriState.YES
                    val disabledReason =
                        if (isEligible) {
                            null
                        } else {
                            capabilities.disabledReasonsByModelId[LocalImageGenerationModelId.SDXL_QNN]
                                ?: packBlockedReason(capabilities)
                        }
                    isEligible to disabledReason
                }
                LocalImagePackIds.SD15 -> {
                    val isEligible =
                        capabilities.sd15NpuSupported == LocalImageGenTriState.YES ||
                            capabilities.sd15CpuSupported == LocalImageGenTriState.YES
                    val disabledReason = if (isEligible) null else packBlockedReason(capabilities)
                    isEligible to disabledReason
                }
                LocalImagePackIds.JUGGERNAUT -> {
                    val isEligible = capabilities.juggernautXlNpuSupported == LocalImageGenTriState.YES
                    val disabledReason =
                        if (isEligible) {
                            null
                        } else {
                            capabilities.disabledReasonsByModelId[LocalImageGenerationModelId.JUGGERNAUT_XL_QNN]
                                ?: packBlockedReason(capabilities)
                        }
                    isEligible to disabledReason
                }
                else -> true to null
            }

        private fun packBlockedReason(capabilities: LocalImageGenerationCapabilities): String? =
            capabilities.disabledReasonsByModelId.values.firstOrNull()
                ?: capabilities.diagnostics.firstOrNull { diagnostic ->
                    diagnostic.contains("Insufficient RAM") || diagnostic.contains("Requires arm64")
                }

        private fun incompleteCompleteness(pack: ModelPack): ModelPackCompleteness =
            ModelPackCompleteness(
                packId = pack.packId,
                installedCount = 0,
                totalCount = pack.members.size,
                isComplete = false,
                members = emptyList(),
            )
    }
