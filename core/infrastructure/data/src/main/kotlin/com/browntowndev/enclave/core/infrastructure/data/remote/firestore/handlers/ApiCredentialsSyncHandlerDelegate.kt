package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers
import com.browntowndev.enclave.application.port.security.decryptLegacyFallback
import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.decryptApiCredentialsKey
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.config.*
import com.browntowndev.enclave.domain.model.inference.*

internal class ApiCredentialsSyncHandlerDelegate(
    private val ctx: FirestoreSyncContext,
) {
    suspend fun persistRepaired(entity: ApiCredentialsEntity) {
        ctx.daos.apiCredentialsDao.upsert(entity)
    }

    /**
     * ENC-356 slice D: a legacy unsalted signature is recomputed as the DEK-keyed HMAC form
     * for upload whenever the key is readable under the unlocked DEK, so old Firestore
     * documents migrate on the next sync write this app controls. Sync matching itself is
     * by document id, and [fromFirestore] keeps accepting legacy values verbatim; when the
     * vault is locked or the key unreadable the stored value passes through unchanged
     * (encrypted fields already require the DEK, so this only defers migration).
     */
    fun uploadSignature(local: ApiCredentialsEntity): String? {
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

    fun syncApiKeyCache(entity: ApiCredentialsEntity) {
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
}
