package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.security.VaultMetadataPort
import javax.inject.Inject

/** Thin boundary over locally persisted vault metadata (ENC-651). */
open class VaultMetadataUseCase
    @Inject
    constructor(
        private val vaultMetadataPort: VaultMetadataPort,
    ) {
        open suspend fun getVaultSalt(): String? = vaultMetadataPort.getVaultSalt()

        open suspend fun saveVaultSalt(salt: String) = vaultMetadataPort.saveVaultSalt(salt)

        open suspend fun getVaultVerificationData(): String? = vaultMetadataPort.getVaultVerificationData()

        open suspend fun saveVaultVerificationData(ciphertext: String?) = vaultMetadataPort.saveVaultVerificationData(ciphertext)

        open suspend fun getWrappedDek(): String? = vaultMetadataPort.getWrappedDek()

        open suspend fun saveWrappedDek(wrappedDek: String?) = vaultMetadataPort.saveWrappedDek(wrappedDek)
    }
