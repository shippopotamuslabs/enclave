package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.CatalogAssetRequirement
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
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
