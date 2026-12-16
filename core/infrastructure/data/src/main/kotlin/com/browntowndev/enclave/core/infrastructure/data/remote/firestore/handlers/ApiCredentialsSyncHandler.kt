package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.decryptApiCredentialsKey
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.domain.model.inference.*
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentSnapshot
import com.browntowndev.enclave.application.port.security.decryptLegacyFallback

internal class ApiCredentialsSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<ApiCredentialsEntity> {
    override suspend fun repairForSync(entity: ApiCredentialsEntity): ApiCredentialsEntity {
        val repaired = SensitiveEntityFieldEncryptors.encrypt(entity, ctx.sensitiveSelfHealer)
        if (repaired == entity) return entity
        persistRepaired(repaired)
        return repaired
    }

    private suspend fun persistRepaired(entity: ApiCredentialsEntity) {
        ctx.daos.apiCredentialsDao.upsert(entity)
    }

    override val collectionPath = "api_credentials"

    override suspend fun claimPending() = ctx.daos.apiCredentialsDao.claimPending()

    override suspend fun getClaimedForSync() = ctx.daos.apiCredentialsDao.getClaimedForSync()

    override suspend fun markSynced(entities: List<ApiCredentialsEntity>) = ctx.daos.apiCredentialsDao.markSynced(entities.map { it.id })

    override fun getEntityId(entity: ApiCredentialsEntity) = entity.id.value

    override suspend fun toFirestore(local: ApiCredentialsEntity) =
        mapOf(
            "display_name" to local.displayName.encryptedForFirestore(ctx, collectionPath, local.id.value, "display_name"),
            "provider" to local.provider.name,
            "base_url" to local.baseUrl?.let { it.encryptedForFirestore(ctx, collectionPath, local.id.value, "base_url") },
            "credential_alias" to local.credentialAlias,
            "encrypted_api_key" to (local.encryptedApiKey?.let { Blob.fromBytes(it) }),
            "api_key_signature" to uploadSignature(local),
            "created_at" to local.createdAt,
            "updated_at" to local.updatedAt,
            "deleted" to local.deleted,
        )

    /**
     * ENC-356 slice D: a legacy unsalted signature is recomputed as the DEK-keyed HMAC form
     * for upload whenever the key is readable under the unlocked DEK, so old Firestore
     * documents migrate on the next sync write this app controls. Sync matching itself is
     * by document id, and [fromFirestore] keeps accepting legacy values verbatim; when the
     * vault is locked or the key unreadable the stored value passes through unchanged
     * (encrypted fields already require the DEK, so this only defers migration).
     */
    private fun uploadSignature(local: ApiCredentialsEntity): String? {
        val stored = local.apiKeySignature
        if (!isLegacyApiCredentialsSignature(stored)) return stored
        val dek = ctx.cryptoManager.getCachedDek() ?: return stored
        val encryptedKey = local.encryptedApiKey ?: return stored
        val plaintext =
            ctx.cryptoManager
                .decryptLegacyFallback(
                    encryptedKey,
                    AadContext("ApiCredentialsEntity", "encryptedApiKey", local.id.value).toBytes(),
                ).getOrNull()
                ?: return stored
        return buildApiCredentialsIdentityHmacSignature(
            provider = local.provider,
            baseUrl = local.baseUrl,
            apiKey = plaintext,
            dek = dek,
        )
    }

    override fun fromFirestore(doc: DocumentSnapshot) =
        ApiCredentialsEntity(
            id = ApiCredentialsId(doc.id),
            displayName = doc.getEncryptedField(ctx, "display_name") ?: "",
            provider =
                com.browntowndev.enclave.domain.model.inference.ApiProvider
                    .valueOf(doc.getString("provider") ?: "OPENAI"),
            baseUrl = doc.getEncryptedField(ctx, "base_url"),
            credentialAlias = doc.getString("credential_alias") ?: "",
            encryptedApiKey = doc.getBlob("encrypted_api_key")?.toBytes(),
            apiKeySignature = doc.getString("api_key_signature"),
            createdAt = doc.getLong("created_at") ?: 0L,
            updatedAt = doc.getLong("updated_at") ?: 0L,
            deleted = doc.getBoolean("deleted") ?: false,
        )

    override suspend fun upsertLocal(
        entity: ApiCredentialsEntity,
        doc: DocumentSnapshot,
        overwrite: Boolean,
    ): UpsertLocalOutcome {
        val existing = ctx.daos.apiCredentialsDao.getById(entity.id)
        if (existing == null || entity.updatedAt >= existing.updatedAt) {
            ctx.daos.apiCredentialsDao.upsert(entity.copy(pendingSync = 0))
            if (existing != null &&
                existing.credentialAlias.isNotBlank() &&
                existing.credentialAlias != entity.credentialAlias
            ) {
                ctx.apiKeyManager.deleteFromRemote(existing.credentialAlias)
            }
            syncApiKeyCache(entity)
        } else {
            ctx.loggingPort.debug(
                FirestoreSyncContext.TAG,
                "ApiCredentials ${entity.id.value} local is newer or same age, skipping remote update",
            )
            if (existing.credentialAlias.isNotBlank() && !ctx.apiKeyManager.has(existing.credentialAlias)) {
                syncApiKeyCache(existing)
            }
        }
        return UpsertLocalOutcome.Applied
    }

    private fun syncApiKeyCache(entity: ApiCredentialsEntity) {
        if (entity.deleted) {
            if (entity.credentialAlias.isNotBlank()) {
                ctx.apiKeyManager.deleteFromRemote(entity.credentialAlias)
            }
            return
        }
        if (entity.credentialAlias.isBlank()) return
        val plaintext = decryptApiCredentialsKey(entity, ctx.cryptoManager) ?: return
        ctx.apiKeyManager.saveFromRemote(entity.credentialAlias, plaintext)
    }

    override suspend fun deleteLocal(id: String) {
        val credentialId = ApiCredentialsId(id)
        val existing = ctx.daos.apiCredentialsDao.getById(credentialId)
        if (existing != null && existing.credentialAlias.isNotBlank()) {
            ctx.apiKeyManager.deleteFromRemote(existing.credentialAlias)
        }
        ctx.daos.apiCredentialsDao.softDeleteById(credentialId)
    }
}
