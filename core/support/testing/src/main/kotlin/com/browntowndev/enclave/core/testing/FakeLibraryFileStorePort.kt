package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LibraryFileStorePort

/** In-memory [LibraryFileStorePort] fake (ENC-1091) with failure injection. */
class FakeLibraryFileStorePort : LibraryFileStorePort {
    val storedFiles = mutableListOf<Pair<String, ByteArray>>()
    val discardedUris = mutableListOf<String>()
    var failure: Throwable? = null

    /** When set, every store returns this URI (collision tests, ENC-1096 S12). */
    var uriOverride: String? = null
    private val storedUris = mutableListOf<String>()
    private var counter = 0

    override suspend fun storeEncrypted(
        bytes: ByteArray,
        fileName: String,
    ): String {
        failure?.let { throw it }
        counter += 1
        storedFiles += fileName to bytes
        val uri = uriOverride ?: "file:///fake/library/$counter-$fileName"
        storedUris += uri
        return uri
    }

    override suspend fun discard(uri: String): Boolean {
        discardedUris += uri
        val index = storedUris.indexOf(uri)
        if (index < 0) return false
        storedUris.removeAt(index)
        storedFiles.removeAt(index)
        return true
    }
}
