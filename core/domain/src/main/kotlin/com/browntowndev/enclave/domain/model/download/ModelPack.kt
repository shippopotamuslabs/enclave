package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.inference.ModelType

data class ModelPack(
    val packId: String,
    val displayName: String,
    val slot: ModelType,
    val members: List<ModelPackMember>,
    val requirement: CatalogAssetRequirement = CatalogAssetRequirement.OPTIONAL,
) {
    val isEssential: Boolean
        get() = requirement.isEssential

    /** The diffusion member, or null when the pack has no diffusion member. */
    fun diffusionMember(): ModelPackMember? =
        members.firstOrNull { it.role == ModelPackRole.DIFFUSION }

    /** Sha256 of the diffusion member, or null when the pack has no diffusion member. */
    fun diffusionMemberSha256(): String? =
        diffusionMember()?.asset?.metadata?.sha256

    /**
     * True when the pack has non-diffusion members and none of their utility types
     * is registered. A non-diffusion member without a utility type counts as absent.
     */
    fun areUtilityRegistryEntriesAbsent(isUtilityRegistered: (UtilityType) -> Boolean): Boolean {
        val nonDiffusionMembers = members.filter { it.role != ModelPackRole.DIFFUSION }
        return nonDiffusionMembers.isNotEmpty() &&
            nonDiffusionMembers.all { member ->
                val utilityType = member.asset.metadata.utilityType ?: return@all true
                !isUtilityRegistered(utilityType)
            }
    }

    /** True when any member sha (lowercased) is in [lowercaseSha256s]. */
    fun hasMemberShaIn(lowercaseSha256s: Set<String>): Boolean =
        members.any { it.asset.metadata.sha256.lowercase() in lowercaseSha256s }

    fun membersNeedingDownload(missingFileNames: Set<String>): List<ModelPackMember> {
        if (missingFileNames.isEmpty()) return emptyList()
        val matching =
            members
                .filter { it.asset.metadata.localFileName in missingFileNames }
                .distinctBy { it.asset.metadata.sha256 }
        return matching.ifEmpty { members.distinctBy { it.asset.metadata.sha256 } }
    }
}

data class ModelPackMember(
    val role: ModelPackRole,
    val asset: LocalModelAsset,
)
