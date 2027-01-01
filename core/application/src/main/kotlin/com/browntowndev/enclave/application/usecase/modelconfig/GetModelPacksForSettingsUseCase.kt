package com.browntowndev.enclave.application.usecase.modelconfig

import com.browntowndev.enclave.application.port.download.ModelPackVerifierPort
import com.browntowndev.enclave.application.port.download.OptionalPackDecisionPort
import com.browntowndev.enclave.application.port.media.LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.application.port.repository.UtilityModelPort
import com.browntowndev.enclave.application.usecase.download.ResolveModelCatalogUseCase
import com.browntowndev.enclave.application.usecase.download.VerifyModelPackCompletenessUseCase
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.ModelPack
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.OptionalPackSettingsInput
import com.browntowndev.enclave.domain.model.download.OptionalPackStatus
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.download.resolveOptionalPackSettingsState
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationBackendLabels
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationModelId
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
    val status: OptionalPackStatus = OptionalPackStatus.NOT_CHOSEN,
)

open class GetModelPacksForSettingsUseCase
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
    @Inject
    constructor(
        private val resolveModelCatalog: ResolveModelCatalogUseCase,
        private val verifyModelPackCompleteness: VerifyModelPackCompletenessUseCase,
        private val modelPackVerifier: ModelPackVerifierPort,
        private val localModelRepository: LocalModelPort,
        private val utilityModelRepository: UtilityModelPort,
        private val capabilityPort: LocalImageGenerationCapabilityPort,
        private val optionalPackDecisionPort: OptionalPackDecisionPort,
    ) {
        open suspend operator fun invoke(failedDownloadShas: Set<String> = emptySet()): List<ModelPackSettingsRow> {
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
            val failedShas = failedDownloadShas.mapTo(mutableSetOf()) { it.lowercase() }
            val presentUtilityTypes =
                utilityModelRepository.getAllActive().mapTo(mutableSetOf()) { it.utilityType }

            return packs.map { pack ->
                buildModelPackSettingsRow(
                    pack = pack,
                    catalog = catalog,
                    capabilities = capabilities,
                    decisions = decisions,
                    failedShas = failedShas,
                    presentUtilityTypes = presentUtilityTypes,
                    softDeletedDiffusionShas = softDeletedDiffusionShas,
                    sd15CpuFallbackActive = sd15CpuFallbackActive,
                )
            }
        }

        // ENC-943 (LongParameterList, 9 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
        @Suppress("LongParameterList")
        private suspend fun buildModelPackSettingsRow(
            pack: ModelPack,
            catalog: ParsedModelCatalog?,
            capabilities: LocalImageGenerationCapabilities,
            decisions: Map<String, OptionalPackDecision>,
            failedShas: Set<String>,
            presentUtilityTypes: Set<UtilityType>,
            softDeletedDiffusionShas: Set<String>,
            sd15CpuFallbackActive: Boolean,
        ): ModelPackSettingsRow {
            val completeness =
                if (catalog != null) {
                    verifyModelPackCompleteness(pack.packId).getOrNull()
                } else {
                    modelPackVerifier.verifyPack(pack, capabilities)
                } ?: incompleteCompleteness(pack)
            val diffusionSoftDeleted =
                pack.diffusionMemberSha256()?.let { it in softDeletedDiffusionShas } ?: false
            val areUtilityRegistryEntriesAbsent =
                pack.areUtilityRegistryEntriesAbsent { it in presentUtilityTypes }
            val (isEligible, disabledReason) = packEligibility(pack.packId, capabilities)
            val settingsState =
                resolveOptionalPackSettingsState(
                    OptionalPackSettingsInput(
                        decision = decisions[pack.packId] ?: OptionalPackDecision.NOT_CHOSEN,
                        isComplete = completeness.isComplete,
                        isDiffusionSoftDeleted = diffusionSoftDeleted,
                        areUtilityRegistryEntriesAbsent = areUtilityRegistryEntriesAbsent,
                        hasFailedDownload = pack.hasMemberShaIn(failedShas),
                        isEligible = isEligible,
                    ),
                )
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
            return ModelPackSettingsRow(
                pack = displayPack,
                completeness = completeness,
                isDiffusionSoftDeleted = diffusionSoftDeleted,
                areUtilityRegistryEntriesAbsent = areUtilityRegistryEntriesAbsent,
                showDownloadAction = settingsState.showDownloadAction,
                disabledReason = disabledReason,
                isEligible = isEligible,
                sd15CpuFallbackActive = sd15CpuFallbackActive,
                status = settingsState.status,
            )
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
