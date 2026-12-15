package com.browntowndev.enclave.domain.model.download

data class SdxlQnnPackVariant(
    val zipFileName: String,
    val sha256: String,
    val sizeInBytes: Long,
) {
    val localZipFileName: String = zipFileName
}

object SdxlQnnPackCatalog {
    private val default =
        SdxlQnnPackVariant(
            zipFileName = "realvis_xl_v5_dmd2_qnn2.28_8gen3.zip",
            sha256 = "c0fcb6dfc0f036a9bc3904e42c6961d57a749fc1f57c34394c770b5754ae824c",
            sizeInBytes = 3_504_486_107L,
        )

    fun defaultVariant(): SdxlQnnPackVariant = default

    fun allVariants(): List<SdxlQnnPackVariant> = listOf(default)

    fun findBySha256(sha256: String): SdxlQnnPackVariant? =
        allVariants().firstOrNull { it.sha256.equals(sha256, ignoreCase = true) }

    fun variantForAsset(
        sha256: String,
        zipFileName: String,
    ): SdxlQnnPackVariant? =
        findBySha256(sha256)
            ?: allVariants().firstOrNull { it.zipFileName.equals(zipFileName, ignoreCase = true) }
}
