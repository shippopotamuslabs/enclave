package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.EntitySyncAdapter
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.domain.model.inference.*
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.DocumentSnapshot

internal class ApiCredentialsSyncHandler(
    private val ctx: FirestoreSyncContext,
) : EntitySyncAdapter<ApiCredentialsEntity> {
    private val delegate = ApiCredentialsSyncHandlerDelegate(ctx)

    override suspend fun repairForSync(entity: ApiCredentialsEntity): ApiCredentialsEntity {
        val repaired = SensitiveEntityFieldEncryptors.encrypt(entity, ctx.sensitiveSelfHealer)
        if (repaired == entity) return entity
        delegate.persistRepaired(repaired)
        return repaired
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
            // ENC-557/Chomp: merge-set pushes carry a delete sentinel so
            // legacy remote docs shed the retired signature field on the
            // next sync (encryptOutbound leaves non-catalog fields untouched).
            "api_key_signature" to FieldValue.delete(),
            "created_at" to local.createdAt,
            "updated_at" to local.updatedAt,
            "deleted" to local.deleted,
        )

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
            delegate.syncApiKeyCache(entity)
        } else {
            DebugLog.d(
                FirestoreSyncContext.TAG,
                "ApiCredentials ${entity.id.value} local is newer or same age, skipping remote update",
            )
            if (existing.credentialAlias.isNotBlank() && !ctx.apiKeyManager.has(existing.credentialAlias)) {
                delegate.syncApiKeyCache(existing)
            }
        }
        return UpsertLocalOutcome.Applied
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
