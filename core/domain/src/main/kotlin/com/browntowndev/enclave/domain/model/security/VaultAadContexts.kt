package com.browntowndev.enclave.domain.model.security

/**
 * Fixed additional-authenticated-data (AAD) contexts for vault-bound ciphertexts that have no
 * Room entity row (ENC-356 slice D). The byte format intentionally matches
 * `AadContext(owner, field, entityId)` in `:core:infrastructure:data` (`owner|field|entityId` UTF-8) so
 * domain and data layers bind the same contexts.
 *
 * - [wrappedDek]: bound inside the DEK wrap itself; the tagged blob layout lives in
 *   `CryptoManagerImpl`. No entity id exists for the vault anchor.
 * - [vaultVerification]: bound on the verification-magic ciphertext wherever it is created.
 * - [apiCredentialsEncryptedApiKey]: per-credential context for `encryptedApiKey`, keyed by
 *   the persisted credential id, mirroring the catalog field name.
 * - [cloudBlob]: per-entity context for Firebase Storage blobs (`users/{uid}/.../{id}`).
 */
object VaultAadContexts {
    val wrappedDek: ByteArray = "EnclaveVault|wrappedDek|v1".toByteArray(Charsets.UTF_8)

    val vaultVerification: ByteArray = "EnclaveVault|vaultVerification|v1".toByteArray(Charsets.UTF_8)

    fun apiCredentialsEncryptedApiKey(credentialId: String): ByteArray =
        "ApiCredentialsEntity|encryptedApiKey|$credentialId".toByteArray(Charsets.UTF_8)

    fun cloudBlob(
        owner: String,
        entityId: String,
    ): ByteArray = "$owner|cloudBlob|$entityId".toByteArray(Charsets.UTF_8)
}
