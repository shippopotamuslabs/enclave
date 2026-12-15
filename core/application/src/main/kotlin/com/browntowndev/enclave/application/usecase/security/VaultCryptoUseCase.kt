package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.encodeSalt
import javax.inject.Inject

/** Thin boundary over vault crypto operations used by settings delegates (ENC-651). */
open class VaultCryptoUseCase
    @Inject
    constructor(
        private val cryptoManager: CryptoManagerPort,
    ) {
        open fun clearKey() = cryptoManager.clearKey()

        open fun generateSalt(): ByteArray = cryptoManager.generateSalt()

        open fun encodeSalt(
            salt: ByteArray,
            iterations: Int,
        ): String = cryptoManager.encodeSalt(salt, iterations)

        /** Encodes [salt] at the current KDF iteration count (ENC-786: feature code must not read the port constant). */
        open fun encodeSaltWithCurrentKdfIterations(salt: ByteArray): String =
            cryptoManager.encodeSalt(salt, CryptoManagerPort.CURRENT_KDF_ITERATIONS)

        open fun encodeBase64(data: ByteArray): String = cryptoManager.encodeBase64(data)

        open fun encrypt(
            plaintext: String,
            aad: ByteArray? = null,
        ): Result<ByteArray> = cryptoManager.encrypt(plaintext, aad)
    }
