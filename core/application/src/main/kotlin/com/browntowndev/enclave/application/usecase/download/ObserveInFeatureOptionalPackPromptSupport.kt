package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.domain.model.chat.ChatModelConfigurationPolicy
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.requiredArtifacts
import com.browntowndev.enclave.domain.model.download.AssignedLocalPackHealth
import com.browntowndev.enclave.domain.model.download.DownloadStatus
import com.browntowndev.enclave.domain.model.download.InFeaturePackOfferPolicy
import com.browntowndev.enclave.domain.model.download.OptionalPackDecision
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
    scan: com.browntowndev.enclave.domain.model.download.ModelScanResult?,
    context: HealthContext,
): AssignedLocalPackHealth? {
    val sha = asset.metadata.sha256.lowercase()
    val mmprojSha = asset.metadata.mmprojSha256?.lowercase()
    val hasFailedSha = sha in context.failedShas || (mmprojSha != null && mmprojSha in context.failedShas)
    val isMissingOrCorrupt =
        scan != null &&
            (
                scan.missingModels.any { it.metadata.sha256.equals(sha, ignoreCase = true) } ||
                    scan.invalidModels.any { it.metadata.sha256.equals(sha, ignoreCase = true) } ||
                    asset.metadata.requiredArtifacts().any { it.localFileName in scan.partialDownloads }
            )
    if (!isMissingOrCorrupt && !hasFailedSha) return null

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
        localFileNamesToClean = asset.metadata.requiredArtifacts().map { it.localFileName }.distinct(),
        isMissingOrCorrupt = isMissingOrCorrupt,
        hasHashOrDownloadFailure = hasFailedSha,
        failureMessage = context.errorMessage.takeIf { hasFailedSha },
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

/** Whether a CHOSEN candidate has partial or hash-failed downloads. */
internal fun hasPartialCandidate(
    decision: OptionalPackDecision,
    hasHashFail: Boolean,
    scan: com.browntowndev.enclave.domain.model.download.ModelScanResult?,
): Boolean =
    decision == OptionalPackDecision.CHOSEN &&
        (hasHashFail || (scan != null && !scan.allValid))
