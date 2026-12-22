package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.security.BiometricCipherHandle
import com.browntowndev.enclave.application.port.security.BiometricCipherPort
import com.browntowndev.enclave.domain.security.VaultKeystoreAliases
import javax.inject.Inject

/** Encrypt handle for enrolling the vault DEK behind biometrics. Alias stays in domain. */
class GetBiometricEncryptCipherUseCase
    @Inject
    constructor(
        private val biometricCipherPort: BiometricCipherPort,
    ) {
        operator fun invoke(): BiometricCipherHandle? = biometricCipherPort.getEncryptCipher(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)
    }

/** Decrypt handle for biometric vault unlock, or null when no usable keystore key exists. */
class GetBiometricDecryptCipherUseCase
    @Inject
    constructor(
        private val biometricCipherPort: BiometricCipherPort,
    ) {
        operator fun invoke(): BiometricCipherHandle? = biometricCipherPort.getDecryptCipher(VaultKeystoreAliases.VAULT_DEK_SECURE_KEY)
    }

/** Persists [dek] behind the biometric-bound keystore key using an authenticated [cipherHandle]. */
class StoreBiometricDekUseCase
    @Inject
    constructor(
        private val biometricCipherPort: BiometricCipherPort,
    ) {
        suspend operator fun invoke(
            dek: ByteArray,
            cipherHandle: BiometricCipherHandle,
        ): Result<Unit> =
            biometricCipherPort.storeSecureBytesWithCipher(
                VaultKeystoreAliases.VAULT_DEK_SECURE_KEY,
                dek,
                cipherHandle,
            )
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
