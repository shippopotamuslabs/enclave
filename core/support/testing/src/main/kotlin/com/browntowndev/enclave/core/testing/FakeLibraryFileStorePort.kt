package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.repository.LibraryFileStorePort

/** In-memory [LibraryFileStorePort] fake (ENC-1091) with failure injection. */
class FakeLibraryFileStorePort : LibraryFileStorePort {
    val storedFiles = mutableListOf<Pair<String, ByteArray>>()
    val discardedUris = mutableListOf<String>()
    var failure: Throwable? = null
    private var counter = 0

    override suspend fun storeEncrypted(
        bytes: ByteArray,
        fileName: String,
    ): String {
        failure?.let { throw it }
        counter += 1
        storedFiles += fileName to bytes
        return "file:///fake/library/$counter-$fileName"
    }

    override suspend fun discard(uri: String) {
        discardedUris += uri
    }
}
