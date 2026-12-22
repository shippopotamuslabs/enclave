package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.local.buildApiCredentialsIdentityHmacSignature
import com.browntowndev.enclave.core.infrastructure.data.local.buildApiCredentialsIdentitySignature
import com.browntowndev.enclave.core.infrastructure.data.mapper.ApiModelMapper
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
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.transform
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

// ENC-943 (TooManyFunctions, 13 functions): Cohesive component surface; delegates own the internal logic.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
@Singleton
class ApiModelRepositoryImpl
    // ENC-943 (LongParameterList, 7 params): Hilt DI constructor: each parameter is a distinct port/use case.; grouping rejected: a holder would hide the injected graph from its provision site.
    @Suppress("LongParameterList")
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
        private val delegate =
            ApiModelRepositoryImplDelegate(
                syncTrigger = syncTrigger,
                apiCredentialsDao = apiCredentialsDao,
                apiKeyManager = apiKeyManager,
                cryptoManager = cryptoManager,
                healer = healer,
            )
        private val domainDelegate = ApiModelRepositoryImplDomainDelegate(apiKeyManager = apiKeyManager, healer = healer)

        override fun observeAllCredentials(): Flow<List<ApiCredentials>> =
            apiCredentialsDao.observeAll().transform { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out = entities.map { domainDelegate.toDomain(it, repairs) }
                readRepairApplier.apply(repairs)
                emit(out)
            }

        override fun observeAllConfigurations(): Flow<List<ApiModelConfiguration>> =
            apiModelConfigurationsDao.observeAll().transform { entities ->
                val repairs = mutableListOf<SensitiveRoomReadRepair>()
                val out = entities.map { domainDelegate.toDomain(it, repairs) }
                readRepairApplier.apply(repairs)
                emit(out)
            }

        override suspend fun getAllCredentials(): List<ApiCredentials> {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = apiCredentialsDao.getAll().map { domainDelegate.toDomain(it, repairs) }
            readRepairApplier.apply(repairs)
            return out
        }

        override suspend fun getAllCredentialAliases(): Set<String> = apiCredentialsDao.getAllCredentialAliases().toSet()

        override suspend fun getCredentialsById(id: ApiCredentialsId): ApiCredentials? {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = apiCredentialsDao.getById(id)?.let { domainDelegate.toDomain(it, repairs) }
            readRepairApplier.apply(repairs)
            return out
        }

        override suspend fun saveCredentials(
            credentials: ApiCredentials,
            apiKey: String,
            sourceCredentialAlias: String?,
        ): ApiCredentialsId {
            val existingEntity = delegate.loadExistingCredentialEntity(credentials.id)

            val storedBaseUrl =
                credentials.baseUrl?.trim()?.takeIf { it.isNotBlank() }
                    ?: credentials.provider.defaultBaseUrl().orEmpty()
            val sourceApiKey =
                domainDelegate.resolveApiKey(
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
                delegate.encryptApiKeyPayload(
                    sourceApiKey = sourceApiKey,
                    persistedId = persistedId,
                    existingEntity = existingEntity,
                )

            val apiKeySignature =
                delegate.resolveApiKeySignature(
                    sourceApiKey = sourceApiKey,
                    existingEntity = existingEntity,
                    provider = credentials.provider,
                    storedBaseUrl = storedBaseUrl,
                )
            val credentialAlias = credentials.credentialAlias.trim().ifBlank { "api-${persistedId.value}" }
            delegate.persistCredentialEntity(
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

            delegate.saveApiKeyToManager(
                credentialAlias = credentialAlias,
                apiKey = apiKey,
                sourceApiKey = sourceApiKey,
            )

            delegate.triggerSync()
            return persistedCredentials.id
        }

        override suspend fun findMatchingCredentials(
            provider: ApiProvider,
            baseUrl: String?,
            apiKey: String,
            sourceCredentialAlias: String?,
        ): ApiCredentials? {
            val resolvedApiKey =
                domainDelegate.resolveApiKey(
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
                apiCredentialsDao.getByApiKeySignature(hmacSignature)?.let { return domainDelegate.toDomain(it, null) }
            }
            val legacySignature =
                buildApiCredentialsIdentitySignature(
                    provider = provider,
                    baseUrl = normalizedBaseUrl,
                    apiKey = resolvedApiKey,
                )
            return apiCredentialsDao.getByApiKeySignature(legacySignature)?.let { domainDelegate.toDomain(it, null) }
        }

        override suspend fun deleteCredentials(id: ApiCredentialsId) {
            apiCredentialsDao.getById(id)?.let { entity ->
                apiModelConfigurationsDao.deleteAllForCredentials(id)
                apiCredentialsDao.softDeleteById(id)
                apiKeyManager.delete(entity.credentialAlias)
                delegate.triggerSync()
            }
        }

        override suspend fun getConfigurationsForCredentials(credentialsId: ApiCredentialsId): List<ApiModelConfiguration> {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = apiModelConfigurationsDao.getAllForCredentials(credentialsId).map { domainDelegate.toDomain(it, repairs) }
            readRepairApplier.apply(repairs)
            return out
        }

        override suspend fun getConfigurationById(id: ApiModelConfigurationId): ApiModelConfiguration? {
            val repairs = mutableListOf<SensitiveRoomReadRepair>()
            val out = apiModelConfigurationsDao.getById(id)?.let { domainDelegate.toDomain(it, repairs) }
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
            delegate.triggerSync()
            return entityId
        }

        override suspend fun deleteConfiguration(id: ApiModelConfigurationId) {
            apiModelConfigurationsDao.softDeleteById(id)
            delegate.triggerSync()
        }

        override suspend fun deleteConfigurationsForCredentials(credentialsId: ApiCredentialsId) {
            apiModelConfigurationsDao.deleteAllForCredentials(credentialsId)
            delegate.triggerSync()
        }
    }
