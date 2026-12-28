package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cloud.CloudStoragePort

/** Handwritten in-memory fake for [CloudStoragePort] with seed, failure, and reset controls. */
class FakeCloudStoragePort(
    private val bucket: String = "bucket-test",
) : CloudStoragePort {
    val objects: MutableMap<String, ByteArray> = linkedMapOf()
    var downloadFailure: Throwable? = null
    var uploadFailure: Throwable? = null
    var deleteFailure: Throwable? = null

    override suspend fun downloadBytes(
        path: String,
        maxBytes: Long,
    ): ByteArray {
        downloadFailure?.let { throw it }
        return objects[path] ?: error("Missing $path")
    }

    override suspend fun uploadBytes(
        path: String,
        bytes: ByteArray,
    ) {
        uploadFailure?.let { throw it }
        objects[path] = bytes
    }

    override suspend fun downloadUrl(path: String): String = "https://storage.test/$path"

    override suspend fun exists(path: String): Boolean = objects.containsKey(path)

    override suspend fun delete(path: String) {
        deleteFailure?.let { throw it }
        objects.remove(path)
    }

    override fun bucketName(): String = bucket

    fun clear() {
        objects.clear()
        downloadFailure = null
        uploadFailure = null
        deleteFailure = null
    }
}
