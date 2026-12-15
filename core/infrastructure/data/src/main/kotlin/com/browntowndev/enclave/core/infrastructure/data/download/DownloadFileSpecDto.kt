package com.browntowndev.enclave.core.infrastructure.data.download

import com.browntowndev.enclave.domain.model.download.DownloadFileSpec
import kotlinx.serialization.Serializable

/**
 * WorkManager wire shape for a [DownloadFileSpec].
 *
 * Owned by infrastructure: DownloadWorkScheduler encodes domain specs as
 * DTOs into WorkManager inputData and ModelDownloadWorker decodes them
 * back. Field names, order, and defaults mirror the JSON previously
 * produced by serializing the domain model directly, so payloads enqueued
 * before an app update still decode unchanged.
 */
@Serializable
data class DownloadFileSpecDto(
    val remoteFileName: String,
    val localFileName: String,
    val sha256: String,
    val sizeInBytes: Long,
    val huggingFaceModelName: String = "",
    val huggingFacePath: String? = null,
    // Defaulted so payloads enqueued before ENC-869 still decode (null = default branch).
    val huggingFaceRevision: String? = null,
    val source: String = "HUGGING_FACE",
    val modelFileFormat: String = "LITERTLM",
    val utilityType: String? = null,
    val mmprojRemoteFileName: String? = null,
    val mmprojLocalFileName: String? = null,
    val mmprojSha256: String? = null,
    val mmprojSizeInBytes: Long? = null,
)

fun DownloadFileSpec.toDto(): DownloadFileSpecDto =
    DownloadFileSpecDto(
        remoteFileName = remoteFileName,
        localFileName = localFileName,
        sha256 = sha256,
        sizeInBytes = sizeInBytes,
        huggingFaceModelName = huggingFaceModelName,
        huggingFacePath = huggingFacePath,
        huggingFaceRevision = huggingFaceRevision,
        source = source,
        modelFileFormat = modelFileFormat,
        utilityType = utilityType,
        mmprojRemoteFileName = mmprojRemoteFileName,
        mmprojLocalFileName = mmprojLocalFileName,
        mmprojSha256 = mmprojSha256,
        mmprojSizeInBytes = mmprojSizeInBytes,
    )

fun DownloadFileSpecDto.toDomain(): DownloadFileSpec =
    DownloadFileSpec(
        remoteFileName = remoteFileName,
        localFileName = localFileName,
        sha256 = sha256,
        sizeInBytes = sizeInBytes,
        huggingFaceModelName = huggingFaceModelName,
        huggingFacePath = huggingFacePath,
        huggingFaceRevision = huggingFaceRevision,
        source = source,
        modelFileFormat = modelFileFormat,
        utilityType = utilityType,
        mmprojRemoteFileName = mmprojRemoteFileName,
        mmprojLocalFileName = mmprojLocalFileName,
        mmprojSha256 = mmprojSha256,
        mmprojSizeInBytes = mmprojSizeInBytes,
    )
