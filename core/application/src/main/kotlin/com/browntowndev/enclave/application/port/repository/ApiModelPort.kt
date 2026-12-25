package com.browntowndev.enclave.application.port.repository

import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.flow.Flow

// ENC-943 (TooManyFunctions, 13 functions): Port contract: the method set is the interface surface.; grouping rejected: extracting would scatter this cohesive surface across delegates callers must reach through.
@Suppress("TooManyFunctions")
interface ApiModelPort {
    fun observeAllCredentials(): Flow<List<ApiCredentials>>

    fun observeAllConfigurations(): Flow<List<ApiModelConfiguration>>

    suspend fun getAllCredentials(): List<ApiCredentials>

    suspend fun getAllCredentialAliases(): Set<String>

    suspend fun getCredentialsById(id: ApiCredentialsId): ApiCredentials?

    suspend fun saveCredentials(
        credentials: ApiCredentials,
        apiKey: String,
        sourceCredentialAlias: String? = null,
    ): ApiCredentialsId

    /**
     * ENC-557: matches an existing credential by non-key-derived identity
     * only — provider, normalized base URL, and credential alias (the
     * alias encodes the vault credential id for enrolled marker rows).
     * [credentialAlias] is the draft's alias; [sourceCredentialAlias] is
     * the fallback identity when a draft clones another row's alias.
     * Key material is never an input.
     */
    suspend fun findMatchingCredentials(
        provider: ApiProvider,
        baseUrl: String?,
        credentialAlias: String? = null,
        sourceCredentialAlias: String? = null,
    ): ApiCredentials?

    suspend fun deleteCredentials(id: ApiCredentialsId)

    suspend fun getConfigurationsForCredentials(credentialsId: ApiCredentialsId): List<ApiModelConfiguration>

    suspend fun getConfigurationById(id: ApiModelConfigurationId): ApiModelConfiguration?

    suspend fun saveConfiguration(config: ApiModelConfiguration): ApiModelConfigurationId

    suspend fun deleteConfiguration(id: ApiModelConfigurationId)

    suspend fun deleteConfigurationsForCredentials(credentialsId: ApiCredentialsId)
}
