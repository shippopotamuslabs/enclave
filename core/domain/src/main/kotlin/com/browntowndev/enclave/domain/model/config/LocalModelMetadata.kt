package com.browntowndev.enclave.domain.model.config

import com.browntowndev.enclave.domain.model.download.DownloadSource
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat

data class LocalModelMetadata(
    val id: LocalModelId,
    val displayName: String = "",
    val huggingFaceModelName: String,
    val huggingFacePath: String? = null,
    // Not Room-persisted (mirrors huggingFacePath/source): carried from the
    // fetched catalog to the download spec; Room round-trips lose it, so
    // ReDownloadModelUseCase re-resolves it from the persisted catalog by
    // sha256 (ENC-869). Without that lookup the provider falls back to main.
    val huggingFaceRevision: String? = null,
    val remoteFileName: String,
    val localFileName: String,
    val sha256: String,
    val sizeInBytes: Long,
    val modelFileFormat: ModelFileFormat,
    val source: DownloadSource = DownloadSource.HUGGING_FACE,
    val utilityType: UtilityType? = null,
    val isMultimodal: Boolean = false,
    val mmprojRemoteFileName: String? = null,
    val mmprojLocalFileName: String? = null,
    val mmprojSha256: String? = null,
    val mmprojSizeInBytes: Long? = null,
    val requirement: CatalogAssetRequirement = CatalogAssetRequirement.defaultForAsset(utilityType),
)

data class LocalModelArtifact(
    val remoteFileName: String,
    val localFileName: String,
    val sha256: String,
    val sizeInBytes: Long,
    val huggingFacePath: String? = null,
)

fun LocalModelMetadata.requiredArtifacts(): List<LocalModelArtifact> {
    val artifacts =
        mutableListOf(
            LocalModelArtifact(
                remoteFileName = remoteFileName,
                localFileName = localFileName,
                sha256 = sha256,
                sizeInBytes = sizeInBytes,
                huggingFacePath = huggingFacePath,
            ),
        )
    val hasMmprojArtifacts =
        !mmprojRemoteFileName.isNullOrBlank() &&
            !mmprojLocalFileName.isNullOrBlank() &&
            !mmprojSha256.isNullOrBlank() &&
            mmprojSizeInBytes != null
    if (hasMmprojArtifacts) {
        artifacts +=
            LocalModelArtifact(
                remoteFileName = mmprojRemoteFileName,
                localFileName = mmprojLocalFileName,
                sha256 = mmprojSha256,
                sizeInBytes = mmprojSizeInBytes,
            )
    }
    return artifacts
}

fun List<LocalModelArtifact>.localFileNames(): List<String> = map { it.localFileName }.distinct()

fun LocalModelMetadata.totalArtifactSizeInBytes(): Long = requiredArtifacts().sumOf { it.sizeInBytes }

/** Distinct required-artifact local file names across these assets, in first-occurrence order. */
fun Iterable<LocalModelAsset>.artifactLocalFileNames(): List<String> =
    flatMap { it.metadata.requiredArtifacts() }.localFileNames()
