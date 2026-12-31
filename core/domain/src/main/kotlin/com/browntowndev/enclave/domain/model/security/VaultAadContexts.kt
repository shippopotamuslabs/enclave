package com.browntowndev.enclave.domain.model.security

/**
 * Fixed additional-authenticated-data (AAD) contexts for vault-bound ciphertexts that have no
 * Room entity row (ENC-356 slice D). The byte format intentionally matches
 * `AadContext(owner, field, entityId)` in `:core:infrastructure:data` (`owner|field|entityId` UTF-8) so
 * domain and data layers bind the same contexts.
 *
 * - [cloudBlob]: per-entity context for Firebase Storage blobs (`users/{uid}/.../{id}`).
 */
object VaultAadContexts {
    fun cloudBlob(
        owner: String,
        entityId: String,
    ): ByteArray = "$owner|cloudBlob|$entityId".toByteArray(Charsets.UTF_8)
}
