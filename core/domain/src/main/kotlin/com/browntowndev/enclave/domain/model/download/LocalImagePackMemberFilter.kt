package com.browntowndev.enclave.domain.model.download

import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.media.LocalStableDiffusionModelPolicy

/**
 * Identifies catalog local-image pack members for download gating when [ParsedModelCatalog] is unavailable.
 */
object LocalImagePackMemberFilter {
    fun sha256sFromCatalog(
        catalog: ParsedModelCatalog,
        slot: ModelType = ModelType.IMAGE_GENERATION,
    ): Set<String> = catalog.packMemberSha256sForSlot(slot)

    fun sha256sFromAssets(assets: Iterable<LocalModelAsset>): Set<String> =
        assets.filter(LocalStableDiffusionModelPolicy::supports).map { it.metadata.sha256 }.toSet()
}
