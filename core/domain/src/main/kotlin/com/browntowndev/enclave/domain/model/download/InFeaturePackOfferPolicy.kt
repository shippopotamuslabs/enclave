package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalImageGenTriState
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationCapabilities

/** Feature surface requesting optional-pack offer or repair status (ENC-862). */
enum class FeaturePackScope {
    CHAT,
    STUDIO,
}

enum class InFeaturePackOfferKind {
    OFFER_DOWNLOAD,
    REPAIR_PACK,
}

/**
 * Bounded reason class for a [InFeaturePackOfferKind.REPAIR_PACK] prompt.
 * Producers set this on the health/offer carrier at construction time, from the
 * findings they already hold; [InFeaturePackOfferPolicy.selectPrompt] copies it
 * through. When both classes are present, [HASH_DOWNLOAD_FAILED] is primary; the
 * evidence lists still carry both classes in full.
 */
enum class PackRepairReason(
    val code: String,
) {
    HASH_DOWNLOAD_FAILED("pack_hash_download_failed"),
    FILES_MISSING_OR_INVALID("pack_files_missing_or_invalid"),
    ;
}

/**
 * Repair evidence for a pack prompt: primary reason plus catalog file names.
 * Construct via [create]; lists are normalised with [distinct]. [EMPTY] is immutable.
 */
@ConsistentCopyVisibility
data class PackRepairEvidence private constructor(
    val repairReason: PackRepairReason? = null,
    val missingOrInvalidFileNames: List<String> = emptyList(),
    val hashFailedArtifactFileNames: List<String> = emptyList(),
    val partialArtifactFileNames: List<String> = emptyList(),
) {
    /** Primary-reason predicate: true only when the reason classifies as hash failure. */
    val hasPrimaryHashReason: Boolean
        get() = repairReason == PackRepairReason.HASH_DOWNLOAD_FAILED

    companion object {
        val EMPTY: PackRepairEvidence = create()

        /**
         * Forced HASH always wins (including over missing/partial lists); forced FILES applies
         * only when no hash signal exists (forced HASH or hash list). Forced reasons cover cases
         * the lists classify none (chat mmproj sha absent from artifacts; studio zero-member completeness).
         */
        fun create(
            forcedReason: PackRepairReason? = null,
            missingOrInvalidFileNames: List<String> = emptyList(),
            hashFailedArtifactFileNames: List<String> = emptyList(),
            partialArtifactFileNames: List<String> = emptyList(),
        ): PackRepairEvidence {
            val hasHashReason =
                forcedReason == PackRepairReason.HASH_DOWNLOAD_FAILED || hashFailedArtifactFileNames.isNotEmpty()
            val hasMissingReason =
                forcedReason == PackRepairReason.FILES_MISSING_OR_INVALID ||
                    missingOrInvalidFileNames.isNotEmpty() ||
                    partialArtifactFileNames.isNotEmpty()
            return PackRepairEvidence(
                repairReason =
                    when {
                        hasHashReason -> PackRepairReason.HASH_DOWNLOAD_FAILED
                        hasMissingReason -> PackRepairReason.FILES_MISSING_OR_INVALID
                        else -> null
                    },
                missingOrInvalidFileNames = missingOrInvalidFileNames.distinct(),
                hashFailedArtifactFileNames = hashFailedArtifactFileNames.distinct(),
                partialArtifactFileNames = partialArtifactFileNames.distinct(),
            )
        }
    }
}

/**
 * Shared prompt carrier for assigned-pack health and offer candidates: the common prompt
 * fields plus the single [toPrompt] construction path. Only assigned health overrides
 * [affectedSlots]; offer candidates default to empty.
 */
interface PackPromptCarrier {
    val packId: String
    val displayName: String
    val totalBytes: Long
    val affectedSlots: List<ModelType>
        get() = emptyList()
    val fileSpecs: List<DownloadFileSpec>
    val localFileNamesToClean: List<String>
    val failureMessage: String?

    /** Repair evidence set by the producer at construction. */
    val evidence: PackRepairEvidence

    fun toPrompt(
        kind: InFeaturePackOfferKind,
        isDownloadInProgress: Boolean,
    ): InFeatureOptionalPackPrompt {
        // Only a REPAIR prompt carries evidence; OFFER_DOWNLOAD carries EMPTY.
        val resolvedEvidence =
            if (kind == InFeaturePackOfferKind.REPAIR_PACK) evidence else PackRepairEvidence.EMPTY
        return InFeatureOptionalPackPrompt(
            packId = packId,
            displayName = displayName,
            totalBytes = totalBytes,
            kind = kind,
            affectedSlots = affectedSlots,
            fileSpecs = fileSpecs,
            localFileNamesToClean = localFileNamesToClean.distinct(),
            isDownloadInProgress = isDownloadInProgress,
            errorMessage = failureMessage.takeIf { resolvedEvidence.hasPrimaryHashReason },
            evidence = resolvedEvidence,
        )
    }
}

data class AssignedLocalPackHealth(
    override val packId: String,
    override val displayName: String,
    override val totalBytes: Long,
    override val affectedSlots: List<ModelType>,
    override val fileSpecs: List<DownloadFileSpec>,
    override val localFileNamesToClean: List<String>,
    override val failureMessage: String? = null,
    /** Repair evidence set by the producer at construction. */
    override val evidence: PackRepairEvidence = PackRepairEvidence.EMPTY,
) : PackPromptCarrier

data class OfferCandidatePack(
    override val packId: String,
    override val displayName: String,
    override val totalBytes: Long,
    override val fileSpecs: List<DownloadFileSpec>,
    override val localFileNamesToClean: List<String>,
    override val failureMessage: String? = null,
    /** Repair evidence set by the producer at construction. */
    override val evidence: PackRepairEvidence = PackRepairEvidence.EMPTY,
) : PackPromptCarrier

data class InFeatureOptionalPackPrompt(
    val packId: String,
    val displayName: String,
    val totalBytes: Long,
    val kind: InFeaturePackOfferKind,
    val affectedSlots: List<ModelType>,
    val fileSpecs: List<DownloadFileSpec>,
    val localFileNamesToClean: List<String>,
    val isDownloadInProgress: Boolean = false,
    val errorMessage: String? = null,
    /** EMPTY for OFFER_DOWNLOAD; carrier evidence for REPAIR_PACK. */
    val evidence: PackRepairEvidence = PackRepairEvidence.EMPTY,
)

/**
 * Pure policy deciding when an in-feature optional-pack download offer or repair prompt
 * should surface for Studio or Chat (ENC-862, ENC-855 rules 2 & 3).
 */
object InFeaturePackOfferPolicy {
    fun resolveCanonicalPackId(
        asset: LocalModelAsset,
        catalog: ParsedModelCatalog?,
    ): String =
        resolveOptionalPackId(asset, catalog)
            ?: asset.metadata.localFileName.takeIf { it.isNotBlank() }?.let { "asset:$it" }
            ?: "asset:${asset.metadata.sha256}"

    fun isImagePackEligible(
        packId: String,
        capabilities: LocalImageGenerationCapabilities,
    ): Boolean =
        when (packId) {
            LocalImagePackIds.SDXL -> capabilities.sdxlNpuSupported == LocalImageGenTriState.YES
            LocalImagePackIds.JUGGERNAUT -> capabilities.juggernautXlNpuSupported == LocalImageGenTriState.YES
            LocalImagePackIds.SD15 ->
                capabilities.sd15NpuSupported == LocalImageGenTriState.YES ||
                    capabilities.sd15CpuSupported == LocalImageGenTriState.YES
            else -> true
        }

    fun selectPrompt(
        isFeatureConfigured: Boolean,
        assignedLocalHealth: AssignedLocalPackHealth?,
        offerCandidate: OfferCandidatePack?,
        decisions: Map<String, OptionalPackDecision>,
        activeDownloadShas: Set<String>,
    ): InFeatureOptionalPackPrompt? {
        val normalizedActiveShas = activeDownloadShas.mapTo(mutableSetOf()) { it.lowercase() }

        if (assignedLocalHealth != null && assignedLocalHealth.evidence.repairReason != null) {
            return assignedLocalHealth.toPrompt(
                kind = InFeaturePackOfferKind.REPAIR_PACK,
                isDownloadInProgress = intersectsShas(assignedLocalHealth.fileSpecs, normalizedActiveShas),
            )
        }

        if (isFeatureConfigured || offerCandidate == null) {
            return null
        }

        val decision = decisions[offerCandidate.packId] ?: OptionalPackDecision.NOT_CHOSEN
        if (decision == OptionalPackDecision.DECLINED) {
            return null
        }

        val isDownloading = intersectsShas(offerCandidate.fileSpecs, normalizedActiveShas)
        val kind =
            if (decision == OptionalPackDecision.CHOSEN && offerCandidate.evidence.repairReason != null && !isDownloading) {
                InFeaturePackOfferKind.REPAIR_PACK
            } else {
                InFeaturePackOfferKind.OFFER_DOWNLOAD
            }

        return offerCandidate.toPrompt(
            kind = kind,
            isDownloadInProgress = isDownloading,
        )
    }

    private fun intersectsShas(
        fileSpecs: List<DownloadFileSpec>,
        normalizedActiveShas: Set<String>,
    ): Boolean {
        if (normalizedActiveShas.isEmpty()) return false
        return fileSpecs.any { spec ->
            spec.requiredArtifacts().any { artifact ->
                artifact.sha256.lowercase() in normalizedActiveShas
            }
        }
    }
}
