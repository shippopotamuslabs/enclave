package com.browntowndev.enclave.application.port.cloud

/**
 * Firebase-Storage-shaped byte operations behind a port (ENC-522).
 * Paths are opaque storage paths built by callers; implementations own
 * bucket/reference resolution and SDK exception translation.
 */
interface CloudStoragePort {
    suspend fun downloadBytes(
        path: String,
        maxBytes: Long,
    ): ByteArray

    suspend fun uploadBytes(
        path: String,
        bytes: ByteArray,
    )

    suspend fun downloadUrl(path: String): String

    /** True when an object exists at [path]; false when missing or on any lookup failure. */
    suspend fun exists(path: String): Boolean

    /** Deletes [path] if present; lookup/cleanup failures after a missing object are not errors. */
    suspend fun delete(path: String)

    fun bucketName(): String?
}
