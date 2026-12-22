package com.browntowndev.enclave.core.infrastructure.data.remote

import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.google.firebase.firestore.Blob

internal fun String.encrypt(
    cryptoManager: CryptoManagerPort,
    aad: ByteArray,
): Blob = Blob.fromBytes(cryptoManager.encrypt(this, aad).getOrThrow())

internal fun Blob.decrypt(
    cryptoManager: CryptoManagerPort,
    aad: ByteArray,
): String? {
    val bytes = this.toBytes()
    return if (bytes != null && bytes.isNotEmpty()) {
        cryptoManager.decrypt(bytes, aad).getOrNull()
    } else {
        null
    }
}

