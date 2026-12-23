package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.application.port.security.encodeSalt
import com.browntowndev.enclave.application.usecase.auth.LoginWithGoogleUseCase.Companion.VAULT_VERIFICATION_MAGIC_STRING
import com.browntowndev.enclave.domain.model.security.VaultAadContexts
import com.browntowndev.enclave.domain.model.security.VaultMetadata
import com.browntowndev.enclave.domain.util.suspendRunCatching

/**
 * Vault sequencing helpers split out of [VaultReconciler] so the class stays under the
 * TooManyFunctions threshold (ENC-1023). Bodies moved verbatim; only the receiver changed.
 */

internal suspend fun VaultReconciler.unlockThenStartSync(
    password: String,
    uploadLocalFirst: Boolean,
): VaultReconcileResult {
    unlockVaultFromStoredMetadataUseCase(password).getOrElse {
        return VaultReconcileResult.UnlockFailed
    }
    return startSync(uploadLocalFirst = uploadLocalFirst)
}

internal suspend fun VaultReconciler.bootstrapThenStartSync(): VaultReconcileResult {
    val bootstrapCause = bootstrapCloudVaultFromLocalUseCase().exceptionOrNull()
    val started = startSync(uploadLocalFirst = true)
    return when (started) {
        is VaultReconcileResult.SyncStarted ->
            VaultReconcileResult.SyncStarted(bootstrapCause = bootstrapCause)
        is VaultReconcileResult.SyncFailed -> started.copy(bootstrapCause = bootstrapCause)
        is VaultReconcileResult.SyncSubscriptionRequired ->
            VaultReconcileResult.SyncSubscriptionRequired(bootstrapCause = bootstrapCause)
        else -> started
    }
}

internal suspend fun VaultReconciler.reconcileNoCloudVault(password: String): VaultReconcileResult {
    val salt = vaultMetadataPort.getVaultSalt()?.takeIf { it.isNotBlank() }
    val wrappedDek = vaultMetadataPort.getWrappedDek()?.takeIf { it.isNotBlank() }
    return when {
        salt != null && wrappedDek != null -> bootstrapExistingVault(password)
        salt == null && wrappedDek == null -> {
            createVaultFromScratch(password).getOrElse {
                return VaultReconcileResult.CreateVaultFailed(it)
            }
            startSync(uploadLocalFirst = false)
        }
        else -> VaultReconcileResult.VaultNotInitialized
    }
}

internal suspend fun VaultReconciler.bootstrapExistingVault(password: String): VaultReconcileResult {
    bootstrapCloudVaultFromLocalUseCase().getOrElse {
        return VaultReconcileResult.BootstrapFailed(it)
    }
    return unlockThenStartSync(password, uploadLocalFirst = true)
}

internal suspend fun VaultReconciler.createVaultFromScratch(password: String): Result<Unit> =
    suspendRunCatching {
        val salt = cryptoManager.generateSalt()
        val saltBase64 = cryptoManager.encodeSalt(salt)
        val wrappedDek = createVaultUseCase(password, salt).getOrThrow()
        val wrappedDekBase64 = cryptoManager.encodeBase64(wrappedDek)

        vaultMetadataPort.saveVaultSalt(saltBase64)
        vaultMetadataPort.saveWrappedDek(wrappedDekBase64)

        val verificationBase64 = ensureVerificationStored()
        runCatching {
            cloudSyncPort.uploadVaultMetadata(
                VaultMetadata(
                    salt = saltBase64,
                    verification = verificationBase64,
                    wrappedDek = wrappedDekBase64,
                ),
            )
        }
        Unit
    }

internal suspend fun VaultReconciler.ensureVerificationStored(): String? {
    val existing = vaultMetadataPort.getVaultVerificationData()?.takeIf { it.isNotBlank() }
    if (existing != null) return existing

    val encryptResult =
        cryptoManager.encrypt(VAULT_VERIFICATION_MAGIC_STRING, VaultAadContexts.vaultVerification)
    return encryptResult.getOrNull()?.let { ciphertext ->
        val base64Ciphertext = cryptoManager.encodeBase64(ciphertext)
        vaultMetadataPort.saveVaultVerificationData(base64Ciphertext)
        base64Ciphertext
    }
}
