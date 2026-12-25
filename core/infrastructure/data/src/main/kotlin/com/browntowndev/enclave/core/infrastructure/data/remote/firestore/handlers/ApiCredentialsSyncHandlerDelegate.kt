package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers
import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.*
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.mappers.*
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
