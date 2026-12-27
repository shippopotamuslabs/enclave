package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.security.CryptoManagerPort
import com.browntowndev.enclave.core.infrastructure.data.local.ApiCredentialsDao
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationEntity
import com.browntowndev.enclave.core.infrastructure.data.local.ApiModelConfigurationsDao
import com.browntowndev.enclave.core.infrastructure.data.mapper.ApiModelMapper
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveEntityFieldEncryptors
import com.browntowndev.enclave.core.infrastructure.data.security.SensitivePersistenceSelfHealer
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepair
import com.browntowndev.enclave.core.infrastructure.data.security.SensitiveRoomReadRepairApplier
import com.browntowndev.enclave.core.infrastructure.data.sync.CloudSyncTrigger
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.credentialIdentity
import com.browntowndev.enclave.domain.model.config.matchesIdentity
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
            // ENC-356 slice D: the persisted id is resolved first so the encrypted key
            // blob can bind to this credential.
            val now = System.currentTimeMillis()
            val persistedId =
                if (credentials.id.value.isEmpty()) {
                    ApiCredentialsId(UUID.randomUUID().toString())
                } else {
                    credentials.id
                }
            val credentialAlias = credentials.credentialAlias.trim().ifBlank { "api-${persistedId.value}" }
            // ENC-1172: a vaulted alias row never carries a device key.
            // Without this, the fallback resolution below re-encrypts a
            // legacy row's device key and copies it under the vaulted
            // alias during migration.
            val isVaultedAlias =
                ByokVaultCredentialMarker.vaultCredentialIdFromAlias(credentialAlias) != null
            val sourceApiKey =
                if (isVaultedAlias) {
                    null
                } else {
                    domainDelegate.resolveApiKey(
                        apiKey = apiKey,
                        sourceCredentialAlias = sourceCredentialAlias,
                        fallbackAlias = existingEntity?.credentialAlias,
                    )
                }
            // A null source keeps the existing blob, so a vaulted row
            // must drop it explicitly instead of calling the delegate.
            val encryptedKeyPayload =
                if (isVaultedAlias) {
                    null
                } else {
                    delegate.encryptApiKeyPayload(
                        sourceApiKey = sourceApiKey,
                        persistedId = persistedId,
                        existingEntity = existingEntity,
                    )
                }

            delegate.persistCredentialEntity(
                credentials = credentials,
                persistedId = persistedId,
                existingEntity = existingEntity,
                storedBaseUrl = storedBaseUrl,
                credentialAlias = credentialAlias,
                encryptedKeyPayload = encryptedKeyPayload,
                now = now,
            )
            val persistedCredentials =
                requireNotNull(apiCredentialsDao.getById(persistedId)) {
                    "Failed to resolve persisted API credentials for id $persistedId"
                }

            delegate.saveApiKeyForSave(
                credentialAlias = credentialAlias,
                apiKey = apiKey,
                sourceApiKey = sourceApiKey,
                isVaultedAlias = isVaultedAlias,
            )

            delegate.triggerSync()
            return persistedCredentials.id
        }

        override suspend fun findMatchingCredentials(
            provider: ApiProvider,
            baseUrl: String?,
            identityAlias: String?,
        ): ApiCredentials? {
            // ENC-557/Chomp: one domain identity helper owns matching; this
            // class only fetches by alias and converts to domain. Key
            // material never participates.
            val identity = credentialIdentity(provider, baseUrl, identityAlias) ?: return null
            val entity = apiCredentialsDao.getByCredentialAlias(identity.alias) ?: return null
            val domain = domainDelegate.toDomain(entity, null)
            return domain.takeIf { it.matchesIdentity(identity) }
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
