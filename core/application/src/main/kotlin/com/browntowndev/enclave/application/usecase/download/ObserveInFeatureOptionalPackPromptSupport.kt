package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.domain.model.chat.ChatModelConfigurationPolicy
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelArtifact
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.localFileNames
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.download.AssignedLocalPackHealth
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.InFeaturePackOfferPolicy
import com.browntowndev.enclave.domain.model.download.ModelPackCompleteness
import com.browntowndev.enclave.domain.model.download.ModelScanResult
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
import com.browntowndev.enclave.domain.model.download.PackRepairEvidence
import com.browntowndev.enclave.domain.model.download.PackRepairReason
import com.browntowndev.enclave.domain.model.download.ParsedModelCatalog
import com.browntowndev.enclave.domain.model.download.toDownloadFileSpec
import com.browntowndev.enclave.domain.model.download.totalArtifactSizeInBytes
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.map

internal data class OrchestratorSignal(
    val status: DownloadStatus,
    val errorMessage: String?,
    val activeShas: Set<String>,
)

internal data class ObservationInputs(
    val assignments: List<DefaultModelAssignment>,
    val decisions: Map<String, OptionalPackDecision>,
    val failedShas: Set<String>,
    val signal: OrchestratorSignal,
)

internal data class HealthContext(
    val catalog: ParsedModelCatalog?,
    val failedShas: Set<String>,
    val errorMessage: String?,
)

internal fun chatAssignmentHealthOrNull(
    slot: ModelType,
    asset: LocalModelAsset,
    localSlots: List<Pair<ModelType, LocalModelAsset>>,
    scan: ModelScanResult?,
    context: HealthContext,
): AssignedLocalPackHealth? {
    val sha = asset.metadata.sha256.lowercase()
    val mmprojSha = asset.metadata.mmprojSha256?.lowercase()
    val hasFailedSha = sha in context.failedShas || (mmprojSha != null && mmprojSha in context.failedShas)
    val requiredArtifacts = asset.metadata.requiredArtifacts()
    val evidence =
        chatRepairEvidence(
            artifacts = requiredArtifacts,
            scan = scan,
            failedShas = context.failedShas,
            forcedReason = if (hasFailedSha) PackRepairReason.HASH_DOWNLOAD_FAILED else null,
        )
    if (evidence.repairReason == null) return null
    val catalogMatch =
        context.catalog?.assets?.firstOrNull { it.metadata.sha256.equals(sha, ignoreCase = true) }?.metadata
    val spec = asset.metadata.toDownloadFileSpec(catalogOverride = catalogMatch)
    val packId = InFeaturePackOfferPolicy.resolveCanonicalPackId(asset, context.catalog)
    val affectedSlots =
        localSlots
            .filter { it.second.metadata.sha256.equals(sha, ignoreCase = true) }
            .map { it.first }
            .ifEmpty { listOf(slot) }
            .distinct()
    return AssignedLocalPackHealth(
        packId = packId,
        displayName = asset.metadata.displayName.ifBlank { asset.metadata.localFileName },
        totalBytes = spec.totalArtifactSizeInBytes(),
        affectedSlots = affectedSlots,
        fileSpecs = listOf(spec),
        localFileNamesToClean = requiredArtifacts.localFileNames(),
        failureMessage = context.errorMessage,
        evidence = evidence,
    )
}

/** Whether a catalog asset can anchor a chat optional-pack offer. */
internal fun isChatCandidateAsset(asset: LocalModelAsset): Boolean =
    !asset.metadata.requirement.isEssential &&
        asset.metadata.utilityType == null &&
        asset.configurations.any { config ->
            config.defaultAssignments.any { it in ChatModelConfigurationPolicy.CHAT_MODEL_TYPES }
        }

/** Whether a CHOSEN candidate is fully valid on disk with no hash failures. */
internal fun isChosenAndComplete(
    decision: OptionalPackDecision,
    scan: com.browntowndev.enclave.domain.model.download.ModelScanResult?,
    hasHashFail: Boolean,
): Boolean =
    decision == OptionalPackDecision.CHOSEN && scan?.allValid == true && !hasHashFail

internal fun hashFailedArtifactFileNames(
    artifacts: List<LocalModelArtifact>,
    failedShas: Set<String>,
): List<String> =
    artifacts
        .filter { it.sha256.lowercase() in failedShas }
        .localFileNames()

internal fun chatRepairEvidence(
    artifacts: List<LocalModelArtifact>,
    scan: ModelScanResult?,
    failedShas: Set<String>,
    forcedReason: PackRepairReason? = null,
): PackRepairEvidence {
    val hashFailedArtifactFileNames = hashFailedArtifactFileNames(artifacts, failedShas)
    // Per-artifact scan names, bounded to this pack's artifacts.
    val artifactFileNames = artifacts.localFileNames()
    val missingOrInvalidFileNames =
        scan?.missingOrInvalidFileNames?.filter { it in artifactFileNames }.orEmpty()
    val partialArtifactFileNames =
        if (scan != null) {
            artifacts
                .filter { it.localFileName in scan.partialDownloads }
                .localFileNames()
        } else {
            emptyList()
        }
    // forcedReason covers the mmproj sha, absent from required artifacts when its non-sha field is blank.
    return PackRepairEvidence.create(
        forcedReason = forcedReason,
        missingOrInvalidFileNames = missingOrInvalidFileNames,
        hashFailedArtifactFileNames = hashFailedArtifactFileNames,
        partialArtifactFileNames = partialArtifactFileNames,
    )
}

internal fun studioRepairEvidence(
    completeness: ModelPackCompleteness?,
    artifacts: List<LocalModelArtifact>,
    failedShas: Set<String>,
): PackRepairEvidence =
    // forced FILES reason covers incompleteness with no missing names (e.g. zero-member pack).
    PackRepairEvidence.create(
        forcedReason =
            if (completeness?.let { !it.isComplete } == true) PackRepairReason.FILES_MISSING_OR_INVALID else null,
        missingOrInvalidFileNames = completeness?.missingFileNames?.toList() ?: emptyList(),
        hashFailedArtifactFileNames = hashFailedArtifactFileNames(artifacts, failedShas),
    )
