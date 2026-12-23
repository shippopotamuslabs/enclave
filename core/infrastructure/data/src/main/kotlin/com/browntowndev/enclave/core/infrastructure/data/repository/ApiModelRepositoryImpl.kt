package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.buildApiCredentialsIdentityHmacSignature
import com.browntowndev.enclave.core.infrastructure.data.local.buildApiCredentialsIdentitySignature
import com.browntowndev.enclave.core.infrastructure.data.local.isLegacyApiCredentialsSignature
import com.browntowndev.enclave.core.infrastructure.data.mapper.ApiModelMapper
import com.browntowndev.enclave.core.infrastructure.data.security.AadContext
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepairApplier
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.ApiModelSavedPricing
import com.browntowndev.enclave.domain.model.config.OpenRouterDataCollectionPolicy
import com.browntowndev.enclave.domain.model.config.OpenRouterProviderSort
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiReasoningEffort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.transform
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import com.browntowndev.enclave.application.port.security.decryptLegacyFallback

@Singleton
class ApiModelRepositoryImpl
    @Inject
    constructor(
        private val syncTrigger: CloudSyncTrigger,
        private val apiCredentialsDao: ApiCredentialsDao,
        private val apiModelConfigurationsDao: ApiModelConfigurationsDao,
        private val apiKeyManager: ApiKeyManager,
        private val cryptoManager: CryptoManagerPort,
        private val healer: SensitivePersistenceSelfHealer,
        private val readRepairApplier: SensitiveRoomReadRepairApplier,
    ) : ApiModelPort {
        private fun triggerSync() = syncTrigger.trigger()

        override fun observeAllCredentials(): Flow<List<ApiCredentials>> =
            apiCredentialsDao.observeAll().transform { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out = entities.map { it.toDomain(repairs) }
                readRepairApplier.apply(repairs)
                emit(out)
            }

        override fun observeAllConfigurations(): Flow<List<ApiModelConfiguration>> =
            apiModelConfigurationsDao.observeAll().transform { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out = entities.map { it.toDomain(repairs) }
                readRepairApplier.apply(repairs)
                emit(out)
            }

        override suspend fun getAllCredentials(): List<ApiCredentials> {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = apiCredentialsDao.getAll().map { it.toDomain(repairs) }
            readRepairApplier.apply(repairs)
            return out
        }

        override suspend fun getAllCredentialAliases(): Set<String> = apiCredentialsDao.getAllCredentialAliases().toSet()

        override suspend fun getCredentialsById(id: ApiCredentialsId): ApiCredentials? {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = apiCredentialsDao.getById(id)?.toDomain(repairs)
            readRepairApplier.apply(repairs)
            return out
        }

        override suspend fun saveCredentials(
            credentials: ApiCredentials,
            apiKey: String,
            sourceCredentialAlias: String?,
        ): ApiCredentialsId {
            val existingEntity = loadExistingCredentialEntity(credentials.id)

            val storedBaseUrl =
                credentials.baseUrl?.trim()?.takeIf { it.isNotBlank() }
                    ?: credentials.provider.defaultBaseUrl().orEmpty()
            val sourceApiKey =
                resolveApiKey(
                    apiKey = apiKey,
                    sourceCredentialAlias = sourceCredentialAlias,
                    fallbackAlias = existingEntity?.credentialAlias,
                )
            // ENC-356 slice D: the persisted id is resolved first so both the encrypted key
            // blob and the identity signature can bind to this credential.
            val now = System.currentTimeMillis()
            val persistedId =
                if (credentials.id.value.isEmpty()) {
                    ApiCredentialsId(UUID.randomUUID().toString())
                } else {
                    credentials.id
                }

            val encryptedKeyPayload =
                encryptApiKeyPayload(
                    sourceApiKey = sourceApiKey,
                    persistedId = persistedId,
                    existingEntity = existingEntity,
                )

            val apiKeySignature =
                resolveApiKeySignature(
                    sourceApiKey = sourceApiKey,
                    existingEntity = existingEntity,
                    provider = credentials.provider,
                    storedBaseUrl = storedBaseUrl,
                )
            val credentialAlias = credentials.credentialAlias.trim().ifBlank { "api-${persistedId.value}" }
            persistCredentialEntity(
                credentials = credentials,
                persistedId = persistedId,
                existingEntity = existingEntity,
                storedBaseUrl = storedBaseUrl,
                credentialAlias = credentialAlias,
                encryptedKeyPayload = encryptedKeyPayload,
                apiKeySignature = apiKeySignature,
                now = now,
            )
            val persistedCredentials =
                requireNotNull(apiCredentialsDao.getById(persistedId)) {
                    "Failed to resolve persisted API credentials for id $persistedId"
                }

            saveApiKeyToManager(
                credentialAlias = credentialAlias,
                apiKey = apiKey,
                sourceApiKey = sourceApiKey,
            )

            triggerSync()
            return persistedCredentials.id
        }

        private suspend fun loadExistingCredentialEntity(id: ApiCredentialsId): ApiCredentialsEntity? =
            if (id.value.isNotEmpty()) {
                apiCredentialsDao.getById(id)
                    ?: throw IllegalArgumentException("API credentials not found: $id")
            } else {
                null
            }

        private fun encryptApiKeyPayload(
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

        private fun resolveApiKeySignature(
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

        private suspend fun persistCredentialEntity(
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

        private fun buildCredentialEntity(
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

        private suspend fun saveApiKeyToManager(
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

        private fun migrateLegacySignature(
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

        override suspend fun findMatchingCredentials(
            provider: ApiProvider,
            baseUrl: String?,
            apiKey: String,
            sourceCredentialAlias: String?,
        ): ApiCredentials? {
            val resolvedApiKey =
                resolveApiKey(
                    apiKey = apiKey,
                    sourceCredentialAlias = sourceCredentialAlias,
                    fallbackAlias = null,
                ) ?: return null
            val normalizedBaseUrl = baseUrl?.trim()?.takeIf { it.isNotBlank() } ?: provider.defaultBaseUrl()
            // ENC-356 slice D: HMAC form first when the vault is unlocked (the only form new
            // rows carry); legacy unsalted form second so pre-upgrade rows still match and
            // locked matching keeps its old behavior. Lookup only: this never persists the
            // unsalted value, and migration happens on the next saveCredentials.
            val dek = cryptoManager.getCachedDek()
            if (dek != null) {
                val hmacSignature =
                    buildApiCredentialsIdentityHmacSignature(
                        provider = provider,
                        baseUrl = normalizedBaseUrl,
                        apiKey = resolvedApiKey,
                        dek = dek,
                    )
                apiCredentialsDao.getByApiKeySignature(hmacSignature)?.let { return it.toDomain(null) }
            }
            val legacySignature =
                buildApiCredentialsIdentitySignature(
                    provider = provider,
                    baseUrl = normalizedBaseUrl,
                    apiKey = resolvedApiKey,
                )
            return apiCredentialsDao.getByApiKeySignature(legacySignature)?.toDomain(null)
        }

        override suspend fun deleteCredentials(id: ApiCredentialsId) {
            apiCredentialsDao.getById(id)?.let { entity ->
                apiModelConfigurationsDao.deleteAllForCredentials(id)
                apiCredentialsDao.softDeleteById(id)
                apiKeyManager.delete(entity.credentialAlias)
                triggerSync()
            }
        }

        override suspend fun getConfigurationsForCredentials(credentialsId: ApiCredentialsId): List<ApiModelConfiguration> {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = apiModelConfigurationsDao.getAllForCredentials(credentialsId).map { it.toDomain(repairs) }
            readRepairApplier.apply(repairs)
            return out
        }

        override suspend fun getConfigurationById(id: ApiModelConfigurationId): ApiModelConfiguration? {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = apiModelConfigurationsDao.getById(id)?.toDomain(repairs)
            readRepairApplier.apply(repairs)
            return out
        }

        @OptIn(kotlin.uuid.ExperimentalUuidApi::class)
        override suspend fun saveConfiguration(config: ApiModelConfiguration): ApiModelConfigurationId {
            val entityId =
                if (config.id.value.isNotEmpty()) {
                    config.id
                } else {
                    ApiModelConfigurationId(
                        kotlin.uuid.Uuid
                            .random()
                            .toString(),
                    )
                }
            val entity =
                SensitiveEntityFieldEncryptors.encrypt(
                    ApiModelConfigurationEntity(
                        id = entityId,
                        apiCredentialsId = config.apiCredentialsId,
                        displayName = config.displayName,
                        modelId = config.modelId,
                        isMultimodal = config.isMultimodal,
                        maxTokens = config.maxTokens,
                        contextWindow = config.contextWindow,
                        temperature = config.temperature,
                        topP = config.topP,
                        topK = config.topK,
                        minP = config.minP,
                        frequencyPenalty = config.frequencyPenalty,
                        presencePenalty = config.presencePenalty,
                        systemPrompt = config.systemPrompt,
                        maxTokensDisabled = config.maxTokensDisabled,
                        temperatureDisabled = config.temperatureDisabled,
                        topPDisabled = config.topPDisabled,
                        topKDisabled = config.topKDisabled,
                        minPDisabled = config.minPDisabled,
                        frequencyPenaltyDisabled = config.frequencyPenaltyDisabled,
                        presencePenaltyDisabled = config.presencePenaltyDisabled,
                        reasoningEffort = config.reasoningEffort?.wireValue,
                        customHeaders = ApiModelMapper.serializeCustomHeaders(config.customHeaders),
                        openRouterProviderSort = config.openRouterRouting.providerSort.wireValue,
                        openRouterAllowFallbacks = config.openRouterRouting.allowFallbacks,
                        openRouterRequireParameters = config.openRouterRouting.requireParameters,
                        openRouterDataCollectionPolicy = config.openRouterRouting.dataCollectionPolicy.wireValue,
                        openRouterZeroDataRetention = config.openRouterRouting.zeroDataRetention,
                        openRouterPreferredProvider = config.openRouterRouting.preferredProvider,
                        includeReasoningContentOnRequest = config.includeReasoningContentOnRequest,
                        promptPriceUsdPerMillion = config.pricing.promptUsdPerMillion,
                        completionPriceUsdPerMillion = config.pricing.completionUsdPerMillion,
                        cachedPromptPriceUsdPerMillion = config.pricing.cachedPromptUsdPerMillion,
                        pendingSync = 1,
                    ),
                    healer,
                )
            apiModelConfigurationsDao.upsert(entity)
            triggerSync()
            return entityId
        }

        override suspend fun deleteConfiguration(id: ApiModelConfigurationId) {
            apiModelConfigurationsDao.softDeleteById(id)
            triggerSync()
        }

        override suspend fun deleteConfigurationsForCredentials(credentialsId: ApiCredentialsId) {
            apiModelConfigurationsDao.deleteAllForCredentials(credentialsId)
            triggerSync()
        }

        private fun ApiCredentialsEntity.toDomain(readRepairs: MutableList<SensitiveRoomReadRepair>?): ApiCredentials {
            val e = SensitiveEntityFieldEncryptors.decrypt(this, healer, readRepairs)
            return ApiCredentials(
                id = e.id,
                displayName = e.displayName,
                provider = e.provider,
                baseUrl = e.baseUrl,
                credentialAlias = e.credentialAlias,
                encryptedApiKey = e.encryptedApiKey,
            )
        }

        private fun ApiModelConfigurationEntity.toDomain(readRepairs: MutableList<SensitiveRoomReadRepair>?): ApiModelConfiguration {
            val e = SensitiveEntityFieldEncryptors.decrypt(this, healer, readRepairs)
            return ApiModelConfiguration(
                id = e.id,
                apiCredentialsId = e.apiCredentialsId,
                modelId = e.modelId,
                isMultimodal = e.isMultimodal,
                displayName = e.displayName,
                maxTokens = e.maxTokens,
                contextWindow = e.contextWindow,
                temperature = e.temperature,
                topP = e.topP,
                topK = e.topK,
                minP = e.minP,
                frequencyPenalty = e.frequencyPenalty,
                presencePenalty = e.presencePenalty,
                systemPrompt = e.systemPrompt,
                reasoningEffort = ApiReasoningEffort.fromWireValue(e.reasoningEffort),
                maxTokensDisabled = e.maxTokensDisabled,
                temperatureDisabled = e.temperatureDisabled,
                topPDisabled = e.topPDisabled,
                topKDisabled = e.topKDisabled,
                minPDisabled = e.minPDisabled,
                frequencyPenaltyDisabled = e.frequencyPenaltyDisabled,
                presencePenaltyDisabled = e.presencePenaltyDisabled,
                customHeaders = ApiModelMapper.deserializeCustomHeaders(e.customHeaders),
                openRouterRouting =
                    OpenRouterRoutingConfiguration(
                        providerSort = OpenRouterProviderSort.fromWireValue(e.openRouterProviderSort),
                        allowFallbacks = e.openRouterAllowFallbacks ?: true,
                        requireParameters = e.openRouterRequireParameters ?: false,
                        dataCollectionPolicy = OpenRouterDataCollectionPolicy.fromWireValue(e.openRouterDataCollectionPolicy),
                        zeroDataRetention = e.openRouterZeroDataRetention ?: false,
                        preferredProvider = e.openRouterPreferredProvider,
                    ),
                includeReasoningContentOnRequest = e.includeReasoningContentOnRequest,
                pricing =
                    ApiModelSavedPricing(
                        promptUsdPerMillion = e.promptPriceUsdPerMillion,
                        completionUsdPerMillion = e.completionPriceUsdPerMillion,
                        cachedPromptUsdPerMillion = e.cachedPromptPriceUsdPerMillion,
                    ),
            )
        }

        private fun resolveApiKey(
            apiKey: String,
            sourceCredentialAlias: String?,
            fallbackAlias: String?,
        ): String? {
            if (apiKey.isNotBlank()) {
                return apiKey
            }
            if (!sourceCredentialAlias.isNullOrBlank() && sourceCredentialAlias != fallbackAlias) {
                return requireNotNull(apiKeyManager.get(sourceCredentialAlias)) {
                    "Stored API key not found for alias: $sourceCredentialAlias"
                }
            }
            if (!fallbackAlias.isNullOrBlank()) {
                return apiKeyManager.get(fallbackAlias)
            }
            return null
        }
    }
