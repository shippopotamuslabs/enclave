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

data class AssignedLocalPackHealth(
    val packId: String,
    val displayName: String,
    val totalBytes: Long,
    val affectedSlots: List<ModelType>,
    val fileSpecs: List<DownloadFileSpec>,
    val localFileNamesToClean: List<String>,
    val isMissingOrCorrupt: Boolean,
    val hasHashOrDownloadFailure: Boolean,
    val failureMessage: String? = null,
)

data class OfferCandidatePack(
    val packId: String,
    val displayName: String,
    val totalBytes: Long,
    val fileSpecs: List<DownloadFileSpec>,
    val localFileNamesToClean: List<String>,
    val hasPartialOrHashFailure: Boolean = false,
    val failureMessage: String? = null,
)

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

        if (assignedLocalHealth != null &&
            (assignedLocalHealth.isMissingOrCorrupt || assignedLocalHealth.hasHashOrDownloadFailure)
        ) {
            return InFeatureOptionalPackPrompt(
                packId = assignedLocalHealth.packId,
                displayName = assignedLocalHealth.displayName,
                totalBytes = assignedLocalHealth.totalBytes,
                kind = InFeaturePackOfferKind.REPAIR_PACK,
                affectedSlots = assignedLocalHealth.affectedSlots,
                fileSpecs = assignedLocalHealth.fileSpecs,
                localFileNamesToClean = assignedLocalHealth.localFileNamesToClean.distinct(),
                isDownloadInProgress = intersectsShas(assignedLocalHealth.fileSpecs, normalizedActiveShas),
                errorMessage = assignedLocalHealth.failureMessage,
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
            if (decision == OptionalPackDecision.CHOSEN && offerCandidate.hasPartialOrHashFailure && !isDownloading) {
                InFeaturePackOfferKind.REPAIR_PACK
            } else {
                InFeaturePackOfferKind.OFFER_DOWNLOAD
            }

        return InFeatureOptionalPackPrompt(
            packId = offerCandidate.packId,
            displayName = offerCandidate.displayName,
            totalBytes = offerCandidate.totalBytes,
            kind = kind,
            affectedSlots = emptyList(),
            fileSpecs = offerCandidate.fileSpecs,
            localFileNamesToClean = offerCandidate.localFileNamesToClean.distinct(),
            isDownloadInProgress = isDownloading,
            errorMessage = offerCandidate.failureMessage.takeIf { kind == InFeaturePackOfferKind.REPAIR_PACK },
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
