package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.application.port.security.decryptLegacyFallback
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.isEnrolledApiKeySyncExempt
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentSnapshot

internal class ApiKeySyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<Pair<String, String>> {
    override val collectionPath: String = "api_keys"

    override suspend fun claimPending() {
        ctx.apiKeyManager.claimPending()
    }

    override suspend fun getClaimedForSync(): List<Pair<String, String>> {
        val originUid = ctx.apiKeyManager.getPendingOriginUid()
        val currentUid = ctx.userIdProvider()
        if (originUid != null && originUid != currentUid) {
            ctx.loggingPort.warning(
                FirestoreSyncContext.TAG,
                "ApiKeySyncHandler: clearing stale pending keys from different UID",
            )
            ctx.apiKeyManager.clearAllPending()
            return emptyList()
        }
        val syncAliases = ctx.apiKeyManager.getClaimedSyncAliases()
        val deleteAliases = ctx.apiKeyManager.getClaimedDeleteAliases()
        val invalidSyncAliases = syncAliases.filter { it.trim().isEmpty() || it != it.trim() }
        val invalidDeleteAliases = deleteAliases.filter { it.trim().isEmpty() || it != it.trim() }
        if (invalidSyncAliases.isNotEmpty()) {
            ctx.apiKeyManager.clearClaimedSync(invalidSyncAliases)
        }
        if (invalidDeleteAliases.isNotEmpty()) {
            ctx.apiKeyManager.clearClaimedDelete(invalidDeleteAliases)
        }

        val claimedPairs =
            syncAliases
                .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
                .distinct()
                .mapNotNull { alias ->
                    ctx.apiKeyManager
                        .get(alias)
                        ?.takeIf(String::isNotBlank)
                        ?.let { key -> alias to key }
                }
        // ENC-557/ENC-1100: backstop for aliases claimed before sync-exempt
        // handling stopped. Sync-exempt entries (search markers and the CAC
        // password alias) are dropped and unclaimed here so no exempt value
        // is ever uploaded; delete propagation below is kept so clearing an
        // exempt slot still removes its legacy remote doc.
        val (enrolledPairs, syncList) =
            claimedPairs.partition { (alias, key) -> isEnrolledApiKeySyncExempt(alias, key) }
        if (enrolledPairs.isNotEmpty()) {
            ctx.loggingPort.warning(
                FirestoreSyncContext.TAG,
                "ApiKeySyncHandler: dropping enrolled aliases from api_keys sync: " +
                    enrolledPairs.map { it.first },
            )
            ctx.apiKeyManager.clearClaimedSync(enrolledPairs.map { it.first })
        }
        val deleteList =
            deleteAliases
                .mapNotNull { alias ->
                    alias.trim().takeIf(String::isNotEmpty)?.let { it to DELETE_SENTINEL }
                }.distinct()

        return syncList + deleteList
    }

    override suspend fun markSynced(entities: List<Pair<String, String>>) {
        val (toDelete, toSync) = entities.partition { it.second == DELETE_SENTINEL }
        ctx.apiKeyManager.clearClaimedSync(toSync.map { it.first })
        ctx.apiKeyManager.clearClaimedDelete(toDelete.map { it.first })
    }

    override fun getEntityId(entity: Pair<String, String>): String = entity.first

    override fun shouldDelete(entity: Pair<String, String>): Boolean = entity.second == DELETE_SENTINEL

    override suspend fun toFirestore(local: Pair<String, String>): Map<String, Any?> {
        val (alias, key) = local
        if (key == DELETE_SENTINEL) return emptyMap()

        // ENC-356 slice D: bound to (ApiKeyManager, api_key_value, alias); the doc id is the
        // alias on both sides. Readers dual-read legacy null-AAD blobs below.
        val encrypted =
            ctx.cryptoManager
                .encrypt(key, AadContext("ApiKeyManager", "api_key_value", alias).toBytes())
                .getOrThrow()
        return mapOf(
            "alias" to alias,
            "encrypted_key" to Blob.fromBytes(encrypted),
            "updated_at" to
                com.google.firebase.Timestamp
                    .now(),
        )
    }

    override fun fromFirestore(doc: DocumentSnapshot): Pair<String, String>? {
        val alias = doc.id
        val blob = doc.getBlob("encrypted_key") ?: return null
        val decrypted =
            ctx.cryptoManager
                .decryptLegacyFallback(
                    blob.toBytes(),
                    AadContext("ApiKeyManager", "api_key_value", alias).toBytes(),
                ).getOrNull()
                ?: return null
        return alias to decrypted
    }

    override suspend fun upsertLocal(
        entity: Pair<String, String>,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        // ENC-557/Chomp/ENC-1100: sync-exempt docs decode normally
        // (returning null here made the production store throw and wedged
        // the applier sequence), but they are never written locally. A
        // typed Skipped lets the applier advance past the legacy doc and
        // keeps sync flowing.
        if (isEnrolledApiKeySyncExempt(entity.first, entity.second)) {
            return UpsertLocalOutcome.Skipped(
                "sync-exempt api_keys doc ${entity.first} ignored (ENC-557/ENC-1100)",
            )
        }
        ctx.apiKeyManager.saveFromRemote(entity.first, entity.second)
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        // ENC-1100: sync-exempt aliases never write local state in either
        // direction. A remote delete echo (including the post-merge purge
        // of the legacy api_keys/cac_mcp_password doc) must not wipe the
        // device-local CAC copy, which CacCredentialPort alone owns.
        if (isEnrolledApiKeySyncExempt(id, null)) {
            return
        }
        ctx.apiKeyManager.deleteFromRemote(id)
    }

    private companion object {
        const val DELETE_SENTINEL = "DELETE_SENTINEL"
    }
}
