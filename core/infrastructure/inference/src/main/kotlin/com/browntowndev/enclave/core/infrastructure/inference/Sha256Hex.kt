package com.browntowndev.enclave.core.infrastructure.inference

import java.security.MessageDigest

/**
 * Lowercase hex SHA-256 of this string's UTF-8 bytes. The one shared copy
 * for the inference module (ENC-795); previously duplicated as private
 * helpers in the API service builder and the client providers.
 */
internal fun String.sha256Hex(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    return digest.digest(toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
