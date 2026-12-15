package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.media.LocalImageGenerationPaths
import java.io.File

data class QnnPackUtilityLookup(
    val bySha: Map<String, UtilityType>,
    val byFileName: Map<String, UtilityType>,
) {
    companion object {
        val EMPTY = QnnPackUtilityLookup(emptyMap(), emptyMap())
    }
}

object QnnPackResolution {
    fun buildUtilityLookup(assets: Iterable<LocalModelAsset>): QnnPackUtilityLookup {
        val bySha = mutableMapOf<String, UtilityType>()
        val byFileName = mutableMapOf<String, UtilityType>()
        for (asset in assets) {
            val utilityType = asset.metadata.utilityType?.takeIf { it.isQnnZipPack } ?: continue
            bySha[asset.metadata.sha256.lowercase()] = utilityType
            byFileName[asset.metadata.localFileName.lowercase()] = utilityType
        }
        return QnnPackUtilityLookup(bySha = bySha, byFileName = byFileName)
    }

    fun resolveUtilityType(
        asset: LocalModelAsset,
        lookup: QnnPackUtilityLookup = QnnPackUtilityLookup.EMPTY,
    ): UtilityType? {
        asset.metadata.utilityType?.let { type ->
            return type.takeIf { it.isQnnZipPack }
        }
        val shaKey = asset.metadata.sha256.lowercase()
        val fileKey = asset.metadata.localFileName.lowercase()
        return lookup.bySha[shaKey]
            ?: lookup.byFileName[fileKey]
            ?: when {
                JuggernautXlQnnPackCatalog.variantForAsset(shaKey, fileKey) != null ->
                    UtilityType.JUGGERNAUT_XL_QNN_PACK
                SdxlQnnPackCatalog.variantForAsset(shaKey, fileKey) != null ->
                    UtilityType.SDXL_QNN_PACK
                Sd15QnnPackCatalog.variantForAsset(shaKey, fileKey) != null ->
                    UtilityType.SD15_QNN_PACK
                else -> null
            }
    }

    /**
     * Canonical pack id for an asset's QNN utility type (metadata, lookup, then
     * catalog-variant inference), or null when the asset is not a QNN pack asset.
     */
    fun packIdFor(
        asset: LocalModelAsset,
        lookup: QnnPackUtilityLookup = QnnPackUtilityLookup.EMPTY,
    ): String? = imagePackIdForUtilityType(resolveUtilityType(asset, lookup))

    fun isSd15CpuAsset(asset: LocalModelAsset): Boolean =
        Sd15QnnPackCatalog
            .variantForAsset(
                asset.metadata.sha256,
                asset.metadata.localFileName,
            )?.isCpuMnn == true

    fun areArtifactsPresent(
        modelsDir: File,
        qnnType: UtilityType,
        isSd15CpuVariant: Boolean,
    ): Boolean =
        when (qnnType) {
            UtilityType.SD15_QNN_PACK ->
                if (isSd15CpuVariant) {
                    LocalImageGenerationPaths.hasMnnArtifacts(
                        File(modelsDir, LocalImageGenerationPaths.SD15_CPU_SUBDIR),
                    )
                } else {
                    LocalImageGenerationPaths.hasSd15QnnArtifacts(
                        File(modelsDir, LocalImageGenerationPaths.SD15_QNN_SUBDIR),
                    )
                }
            UtilityType.SDXL_QNN_PACK ->
                LocalImageGenerationPaths.hasSdxlQnnArtifacts(
                    File(modelsDir, LocalImageGenerationPaths.SDXL_QNN_SUBDIR),
                )
            UtilityType.JUGGERNAUT_XL_QNN_PACK ->
                LocalImageGenerationPaths.hasJuggernautImageEditArtifacts(
                    File(modelsDir, LocalImageGenerationPaths.JUGGERNAUT_XL_QNN_SUBDIR),
                )
            else -> false
        }
}
