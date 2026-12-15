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

        /**
         * The single salt-encoding entry (ENC-786): defaults to the current
         * KDF iteration count so callers never read the port constant.
         */
        open fun encodeSalt(
            salt: ByteArray,
            iterations: Int = CryptoManagerPort.CURRENT_KDF_ITERATIONS,
        ): String = cryptoManager.encodeSalt(salt, iterations)

        open fun encodeBase64(data: ByteArray): String = cryptoManager.encodeBase64(data)

        open fun encrypt(
            plaintext: String,
            aad: ByteArray? = null,
        ): Result<ByteArray> = cryptoManager.encrypt(plaintext, aad)
    }
