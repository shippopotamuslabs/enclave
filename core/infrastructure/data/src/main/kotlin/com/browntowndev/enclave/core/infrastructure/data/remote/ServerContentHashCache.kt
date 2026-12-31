package com.browntowndev.enclave.core.infrastructure.data.remote

import kotlinx.coroutines.CancellationException

/**
 * Room-side content-hash sidecar seam for v2 hydration (ENC-1393).
 *
 * [localPlaintext] returns the locally decrypted plaintext for one field when
 * the sidecar hash recorded for that target equals [docHash] and the current
 * Room value exists and decrypts locally; every other case returns null and
 * the caller hydrates via the server exactly as before. Implementations must
 * not throw (except [CancellationException]): a lookup failure degrades to
 * server hydration, never to a failed apply.
 *
 * [recordHashes] persists the hashes of the fields a successful apply just
 * hydrated and deletes rows for cleared fields (hash absent inbound).
 * Implementations must not throw: a failed sidecar write only costs a
 * re-hydration on the next apply.
 */
interface ServerContentHashCache {
    suspend fun localPlaintext(
        collectionPath: String,
        entityId: String,
        snakeField: String,
        serverField: String,
        docHash: String,
    ): String?

    suspend fun recordHashes(
        collectionPath: String,
        entityId: String,
        hashes: Map<String, String>,
        clearedServerFields: Collection<String>,
    )

    suspend fun deleteEntityHashes(
        collectionPath: String,
        entityId: String,
    )
}

/** Cache that never skips and never records; preserves pre-ENC-1393 behavior. */
internal object NoOpServerContentHashCache : ServerContentHashCache {
    override suspend fun localPlaintext(
        collectionPath: String,
        entityId: String,
        snakeField: String,
        serverField: String,
        docHash: String,
    ): String? = null

    override suspend fun recordHashes(
        collectionPath: String,
        entityId: String,
        hashes: Map<String, String>,
        clearedServerFields: Collection<String>,
    ): Unit = Unit

    override suspend fun deleteEntityHashes(
        collectionPath: String,
        entityId: String,
    ): Unit = Unit
}
