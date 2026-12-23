package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.application.port.media.LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED
import com.browntowndev.enclave.application.port.media.LocalImageGenerationCapabilityPort
import com.browntowndev.enclave.application.port.repository.LocalModelPort
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.download.AssignedLocalPackHealth
import com.browntowndev.enclave.domain.model.download.InFeatureOptionalPackPrompt
import com.browntowndev.enclave.domain.model.download.InFeaturePackOfferPolicy
import com.browntowndev.enclave.domain.model.download.LocalImagePackIds
import com.browntowndev.enclave.domain.model.download.ModelPack
import com.browntowndev.enclave.domain.model.download.OfferCandidatePack
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.download.resolveCatalogPackId
import com.browntowndev.enclave.domain.model.download.toDownloadFileSpec
import com.browntowndev.enclave.domain.model.download.totalArtifactSizeInBytes
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.flow.map

internal class ObserveStudioPackPromptEvaluator(
    private val resolveModelCatalog: ResolveModelCatalogUseCase,
    private val localModelPort: LocalModelPort,
    private val verifyModelPackCompleteness: VerifyModelPackCompletenessUseCase,
    private val capabilityPort: LocalImageGenerationCapabilityPort,
) {
    internal suspend fun evaluateStudioPrompt(inputs: ObservationInputs): InFeatureOptionalPackPrompt? {
        if (!LOCAL_ON_DEVICE_IMAGE_GENERATION_ENABLED) {
            return null
        }
        val catalog = suspendRunCatching { resolveModelCatalog() }.getOrNull()?.getOrNull()
        val context =
            HealthContext(
                catalog = catalog,
                failedShas = inputs.failedShas.mapTo(mutableSetOf()) { it.lowercase() },
                errorMessage = inputs.signal.errorMessage,
            )
        val imageAssignments =
            inputs.assignments.filter {
                it.modelType == ModelType.IMAGE_GENERATION || it.modelType == ModelType.IMAGE_EDIT
            }
        val isStudioConfigured =
            imageAssignments.any { it.mediaProviderId != null || it.localConfigId != null }

        val assignedHealth = resolveStudioAssignedHealth(imageAssignments = imageAssignments, context = context)

        val offerCandidate =
            if (!isStudioConfigured && assignedHealth == null && catalog != null) {
                resolveStudioOfferCandidate(
                    catalog = catalog,
                    decisions = inputs.decisions,
                    failedShas = context.failedShas,
                    errorMessage = context.errorMessage,
                )
            } else {
                null
            }

        return InFeaturePackOfferPolicy.selectPrompt(
            isFeatureConfigured = isStudioConfigured,
            assignedLocalHealth = assignedHealth,
            offerCandidate = offerCandidate,
            decisions = inputs.decisions,
            activeDownloadShas = inputs.signal.activeShas,
        )
    }

    internal suspend fun resolveStudioAssignedHealth(
        imageAssignments: List<DefaultModelAssignment>,
        context: HealthContext,
    ): AssignedLocalPackHealth? {
        val resolvedSlots =
            imageAssignments.mapNotNull { assignment ->
                val configId = assignment.localConfigId ?: return@mapNotNull null
                val asset = localModelPort.getAssetByConfigId(configId) ?: return@mapNotNull null
                val packId = resolveCatalogPackId(asset, context.catalog) ?: return@mapNotNull null
                Triple(assignment.modelType, asset, packId)
            }
        return resolvedSlots.firstNotNullOfOrNull { (_, asset, packId) ->
            val affectedSlots =
                resolvedSlots
                    .filter { it.third == packId }
                    .map { it.first }
                    .distinct()
            studioAssignmentHealthOrNull(
                asset = asset,
                packId = packId,
                affectedSlots = affectedSlots,
                context = context,
            )
        }
    }

    internal suspend fun studioAssignmentHealthOrNull(
        asset: LocalModelAsset,
        packId: String,
        affectedSlots: List<ModelType>,
        context: HealthContext,
    ): AssignedLocalPackHealth? {
        val pack = context.catalog?.packById(packId)
        val completeness = verifyModelPackCompleteness(packId).getOrNull()
        val memberAssets =
            pack?.members?.map { it.asset }?.distinctBy { it.metadata.sha256.lowercase() }
                ?: listOf(asset)
        val memberShas =
            memberAssets
                .flatMap { it.metadata.requiredArtifacts() }
                .mapTo(mutableSetOf()) { it.sha256.lowercase() }
        val hasFailedSha = memberShas.any { it in context.failedShas }
        val isMissing = completeness?.let { !it.isComplete } ?: false
        if (!isMissing && !hasFailedSha) return null

        val fileSpecs = memberAssets.map { it.metadata.toDownloadFileSpec() }
        val failedFileNames =
            memberAssets
                .flatMap { it.metadata.requiredArtifacts() }
                .filter { it.sha256.lowercase() in context.failedShas }
                .map { it.localFileName }
        val cleanNames =
            if (completeness != null) {
                val unverifiedNames =
                    completeness.members
                        .filter { !it.isVerifiedOnDisk }
                        .map { it.fileName }
                (completeness.missingFileNames + unverifiedNames + failedFileNames).distinct()
            } else {
                memberAssets
                    .flatMap { it.metadata.requiredArtifacts().map { a -> a.localFileName } }
                    .distinct()
            }
        return AssignedLocalPackHealth(
            packId = packId,
            displayName = pack?.displayName ?: asset.metadata.displayName.ifBlank { packId },
            totalBytes = fileSpecs.sumOf { it.totalArtifactSizeInBytes() },
            affectedSlots = affectedSlots,
            fileSpecs = fileSpecs,
            localFileNamesToClean = cleanNames,
            isMissingOrCorrupt = isMissing,
            hasHashOrDownloadFailure = hasFailedSha,
            failureMessage = context.errorMessage.takeIf { hasFailedSha },
        )
    }

    internal suspend fun resolveStudioOfferCandidate(
        catalog: ParsedModelCatalog,
        decisions: Map<String, OptionalPackDecision>,
        failedShas: Set<String>,
        errorMessage: String?,
    ): OfferCandidatePack? {
        val capabilities = suspendRunCatching { capabilityPort.getCapabilities() }.getOrNull() ?: return null
        val preferredOrder =
            listOf(LocalImagePackIds.SDXL, LocalImagePackIds.JUGGERNAUT, LocalImagePackIds.SD15)
        val eligiblePacks =
            catalog.packs
                .filter { !it.isEssential && InFeaturePackOfferPolicy.isImagePackEligible(it.packId, capabilities) }
                .sortedBy { pack ->
                    val idx = preferredOrder.indexOf(pack.packId)
                    if (idx >= 0) idx else preferredOrder.size
                }
        val candidatePack: ModelPack = eligiblePacks.firstOrNull() ?: return null
        val assets = candidatePack.members.map { it.asset }.distinctBy { it.metadata.sha256.lowercase() }
        val fileSpecs = assets.map { it.metadata.toDownloadFileSpec() }
        val shas = assets.flatMap { it.metadata.requiredArtifacts() }.mapTo(mutableSetOf()) { it.sha256.lowercase() }
        val decision = decisions[candidatePack.packId] ?: OptionalPackDecision.NOT_CHOSEN
        val completeness =
            if (decision == OptionalPackDecision.CHOSEN) {
                verifyModelPackCompleteness(candidatePack.packId).getOrNull()
            } else {
                null
            }
        val hasHashFail = shas.any { it in failedShas }
        if (decision == OptionalPackDecision.CHOSEN && completeness?.isComplete == true && !hasHashFail) {
            return null
        }
        val hasPartial =
            decision == OptionalPackDecision.CHOSEN &&
                ((completeness != null && !completeness.isComplete) || hasHashFail)
        return OfferCandidatePack(
            packId = candidatePack.packId,
            displayName = candidatePack.displayName,
            totalBytes = fileSpecs.sumOf { it.totalArtifactSizeInBytes() },
            fileSpecs = fileSpecs,
            localFileNamesToClean = assets.flatMap { it.metadata.requiredArtifacts().map { a -> a.localFileName } }.distinct(),
            hasPartialOrHashFailure = hasPartial,
            failureMessage = errorMessage.takeIf { hasHashFail },
        )
    }
}
