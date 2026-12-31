package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.security.BiometricCipherHandle
import com.browntowndev.enclave.application.port.security.BiometricCipherPort
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import javax.inject.Inject

/** Decrypt handle for biometric vault unlock, or null when no usable keystore key exists. */
class GetBiometricDecryptCipherUseCase
    @Inject
    constructor(
        private val biometricCipherPort: BiometricCipherPort,
    ) {
        operator fun invoke(): BiometricCipherHandle? = biometricCipherPort.getDecryptCipher(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)
    }

/** Decrypts the biometric-wrapped vault DEK using an authenticated [cipherHandle]. */
class DecryptBiometricDekUseCase
    @Inject
    constructor(
        private val biometricCipherPort: BiometricCipherPort,
    ) {
        operator fun invoke(cipherHandle: BiometricCipherHandle): ByteArray? =
            biometricCipherPort.decryptBytesWithCipher(
                VaultKeystoreAliases.VAULT_DEK_SECURE_KEY,
                cipherHandle,
            )
    }
