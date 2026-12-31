package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.application.port.security.decryptLegacyFallback
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceLockedException
import com.browntowndev.enclave.core.infrastructure.data.security.isEnrolledApiKeySyncExempt
import com.browntowndev.enclave.core.support.debuglog.DebugLog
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
            DebugLog.w(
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
        // Backstop for aliases claimed before exemption applied; pending
        // deletes still propagate so clears remove legacy remote docs.
        val (enrolledPairs, syncList) =
            claimedPairs.partition { (alias, key) -> isEnrolledApiKeySyncExempt(alias, key) }
        if (enrolledPairs.isNotEmpty()) {
            DebugLog.w(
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
        // Fail closed while locked (before and after decrypt to close TOCTOU
        // races) so transient vault-lock windows stay buffered for retry
        // instead of advancing the feed cursor past a valid key.
        if (!ctx.cryptoManager.isDeviceKeyAvailable()) {
            throw SensitivePersistenceLockedException("Vault locked while decoding api_keys/$alias")
        }
        val decryptResult =
            ctx.cryptoManager.decryptLegacyFallback(
                blob.toBytes(),
                AadContext("ApiKeyManager", "api_key_value", alias).toBytes(),
            )
        val decrypted =
            decryptResult.getOrElse { failure ->
                if (failure is IllegalStateException || !ctx.cryptoManager.isDeviceKeyAvailable()) {
                    throw SensitivePersistenceLockedException("Vault locked while decoding api_keys/$alias")
                        .also { it.initCause(failure) }
                }
                return null
            }
        return alias to decrypted
    }

    override suspend fun upsertLocal(
        entity: Pair<String, String>,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        // Decode-then-skip: a null decode wedges the applier sequence.
        if (isEnrolledApiKeySyncExempt(entity.first, entity.second)) {
            return UpsertLocalOutcome.Skipped(
                "sync-exempt api_keys doc ${entity.first} ignored (ENC-557/ENC-1100)",
            )
        }
        ctx.apiKeyManager.saveFromRemote(entity.first, entity.second)
        return UpsertLocalOutcome.Applied
    }

    override suspend fun deleteLocal(id: String) {
        // CAC only: a remote delete echo must not wipe the local copy.
        if (id.trim() == ApiKeyManager.CAC_MCP_PASSWORD_ALIAS) {
            return
        }
        ctx.apiKeyManager.deleteFromRemote(id)
    }

    private companion object {
        const val DELETE_SENTINEL = "DELETE_SENTINEL"
    }
}
