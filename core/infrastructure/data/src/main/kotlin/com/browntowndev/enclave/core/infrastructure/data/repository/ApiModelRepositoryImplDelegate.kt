package com.browntowndev.enclave.core.infrastructure.data.repository
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.application.port.security.decryptLegacyFallback
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.buildApiCredentialsIdentityHmacSignature
import com.browntowndev.enclave.core.infrastructure.data.local.isLegacyApiCredentialsSignature
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.inference.ApiProvider

internal class ApiModelRepositoryImplDelegate(
    private val syncTrigger: CloudSyncTrigger,
    private val apiCredentialsDao: ApiCredentialsDao,
    private val apiKeyManager: ApiKeyManager,
    private val cryptoManager: CryptoManagerPort,
    private val healer: SensitivePersistenceSelfHealer,
) {
    fun triggerSync() = syncTrigger.trigger()

    suspend fun loadExistingCredentialEntity(id: ApiCredentialsId): ApiCredentialsEntity? =
        if (id.value.isNotEmpty()) {
            apiCredentialsDao.getById(id)
                ?: throw IllegalArgumentException("API credentials not found: $id")
        } else {
            null
        }

    fun encryptApiKeyPayload(
        sourceApiKey: String?,
        persistedId: ApiCredentialsId,
        existingEntity: ApiCredentialsEntity?,
    ): ByteArray? =
        if (sourceApiKey != null) {
            check(cryptoManager.hasCachedKey()) { "Encryption session locked" }
            // AAD-bound per credential; readers dual-read legacy null-AAD blobs.
            cryptoManager
                .encrypt(
                    sourceApiKey,
                    AadContext("ApiCredentialsEntity", "encryptedApiKey", persistedId.value).toBytes(),
                ).getOrThrow()
        } else {
            existingEntity?.encryptedApiKey
        }

    fun resolveApiKeySignature(
        sourceApiKey: String?,
        existingEntity: ApiCredentialsEntity?,
        provider: ApiProvider,
        storedBaseUrl: String,
    ): String? =
        when {
            sourceApiKey != null -> {
                // DEK-keyed HMAC; the check above guarantees an unlocked vault, and
                // a locked save with a fresh key fails closed with no row written.
                val dek = checkNotNull(cryptoManager.getCachedDek()) { "Encryption session locked" }
                buildApiCredentialsIdentityHmacSignature(
                    provider = provider,
                    baseUrl = storedBaseUrl,
                    apiKey = sourceApiKey,
                    dek = dek,
                )
            }
            isLegacyApiCredentialsSignature(existingEntity?.apiKeySignature) -> {
                // Opportunistic migration: a legacy unsalted signature on an existing
                // row is recomputed as HMAC whenever the key is readable under the
                // unlocked DEK, and persisted with pendingSync so the HMAC value also
                // replaces the unsalted one remotely. No plaintext key available
                // (locked or corrupt blob) keeps the existing value untouched.
                migrateLegacySignature(existingEntity, provider, storedBaseUrl)
                    ?: existingEntity?.apiKeySignature
            }
            else -> existingEntity?.apiKeySignature
        }

    // ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    suspend fun persistCredentialEntity(
        credentials: ApiCredentials,
        persistedId: ApiCredentialsId,
        existingEntity: ApiCredentialsEntity?,
        storedBaseUrl: String,
        credentialAlias: String,
        encryptedKeyPayload: ByteArray?,
        apiKeySignature: String?,
        now: Long,
    ) {
        if (credentials.id.value.isEmpty()) {
            apiCredentialsDao.releaseDeletedIdentityLocks(
                credentialAlias = credentialAlias,
                apiKeySignature = apiKeySignature,
            )
            val entity =
                buildCredentialEntity(
                    credentials = credentials,
                    entityId = persistedId,
                    storedBaseUrl = storedBaseUrl,
                    credentialAlias = credentialAlias,
                    encryptedKeyPayload = encryptedKeyPayload,
                    apiKeySignature = apiKeySignature,
                    createdAt = now,
                    now = now,
                )
            apiCredentialsDao.insert(entity)
        } else {
            val entity =
                buildCredentialEntity(
                    credentials = credentials,
                    entityId = credentials.id,
                    storedBaseUrl = storedBaseUrl,
                    credentialAlias = credentialAlias,
                    encryptedKeyPayload = encryptedKeyPayload,
                    apiKeySignature = apiKeySignature,
                    createdAt = existingEntity?.createdAt ?: now,
                    now = now,
                )
            apiCredentialsDao.update(entity)
        }
    }

    // ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
    fun buildCredentialEntity(
        credentials: ApiCredentials,
        entityId: ApiCredentialsId,
        storedBaseUrl: String,
        credentialAlias: String,
        encryptedKeyPayload: ByteArray?,
        apiKeySignature: String?,
        createdAt: Long,
        now: Long,
    ): ApiCredentialsEntity =
        SensitiveEntityFieldEncryptors.encrypt(
            ApiCredentialsEntity(
                id = entityId,
                displayName = credentials.displayName,
                provider = credentials.provider,
                baseUrl = storedBaseUrl,
                credentialAlias = credentialAlias,
                encryptedApiKey = encryptedKeyPayload,
                apiKeySignature = apiKeySignature,
                createdAt = createdAt,
                updatedAt = now,
                pendingSync = 1,
            ),
            healer,
        )

    suspend fun saveApiKeyToManager(
        credentialAlias: String,
        apiKey: String,
        sourceApiKey: String?,
    ) {
        when {
            apiKey.isNotBlank() -> {
                apiKeyManager.save(credentialAlias, apiKey)
            }
            sourceApiKey != null -> {
                apiKeyManager.save(credentialAlias, sourceApiKey)
            }
        }
    }

    fun migrateLegacySignature(
        existingEntity: ApiCredentialsEntity?,
        provider: ApiProvider,
        baseUrl: String,
    ): String? {
        val entity = existingEntity ?: return null
        val dek = cryptoManager.getCachedDek() ?: return null
        val encryptedKey = entity.encryptedApiKey ?: return null
        val plaintext =
            cryptoManager
                .decryptLegacyFallback(
                    encryptedKey,
                    AadContext("ApiCredentialsEntity", "encryptedApiKey", entity.id.value).toBytes(),
                ).getOrNull()
                ?: return null
        return buildApiCredentialsIdentityHmacSignature(
            provider = provider,
            baseUrl = baseUrl,
            apiKey = plaintext,
            dek = dek,
        )
    }
}
