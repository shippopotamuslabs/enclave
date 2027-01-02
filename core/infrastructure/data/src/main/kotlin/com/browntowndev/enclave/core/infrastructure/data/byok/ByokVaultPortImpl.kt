package com.browntowndev.enclave.core.infrastructure.data.byok

import com.browntowndev.enclave.application.port.inference.BYOK_CAC_BACKUP_PROVIDER_ID
import com.browntowndev.enclave.application.port.inference.BYOK_CAC_CREDENTIAL_RESTORE_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_DELETE_FUNCTION
import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.inference.CacBackupCredential
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.OpenAiApiMode
import com.browntowndev.enclave.domain.model.config.byokVaultProviderId
import com.browntowndev.enclave.domain.model.config.supportsByokCustomBaseUrl
import com.browntowndev.enclave.domain.model.config.supportsOpenAiApiMode
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/**
 * HTTP client for the vault functions. HTTP classification mirrors
 * `ProvidedHttpSupport` in `:core:infrastructure:inference` rather
 * than consuming it: this module must not depend on the inference
 * module (sibling modules compose in `:app`). Keys are sent once
 * over the bearer-authed channel and never logged.
 */
@Singleton
class ByokVaultPortImpl
    @Inject
    constructor(
        private val tokenPort: ProvidedInferenceTokenPort,
        private val endpointPort: ProvidedEndpointsPort,
        private val okHttpClient: OkHttpClient,
    ) : ByokVaultPort {
        private val delegate =
            ByokVaultPortImplDelegate(
                tokenPort = tokenPort,
                endpointPort = endpointPort,
                okHttpClient = okHttpClient,
            )

        override suspend fun enroll(
            provider: ApiProvider,
            label: String,
            apiKey: String,
            supersedesCredentialId: String?,
            baseUrl: String?,
            openaiApiMode: OpenAiApiMode?,
        ): ByokVaultCredential {
            val providerId =
                provider.byokVaultProviderId
                    ?: throw InferenceModelNotConfiguredException(
                        "${provider.displayName} credentials cannot be stored in the BYOK vault.",
                    )
            val text =
                delegate.executeEnroll(
                    providerId = providerId,
                    label = label,
                    apiKey = apiKey,
                    supersedesCredentialId = supersedesCredentialId,
                    baseUrl = baseUrl,
                    openaiApiMode = openaiApiMode,
                )
            return parseMetadataOrThrow(text)
        }

        override suspend fun updateMetadata(
            vaultCredentialId: String,
            provider: ApiProvider,
            label: String?,
            baseUrl: String?,
            openaiApiMode: OpenAiApiMode?,
        ): ByokVaultCredential {
            val text =
                delegate.executeUpdate(
                    vaultCredentialId = vaultCredentialId,
                    label = label?.let { VaultUpdateField.Set(it) } ?: VaultUpdateField.Unchanged,
                    baseUrl =
                        if (!provider.supportsByokCustomBaseUrl) {
                            VaultUpdateField.Unchanged
                        } else {
                            baseUrl?.let { VaultUpdateField.Set(it) } ?: VaultUpdateField.Clear
                        },
                    openaiApiMode =
                        if (!provider.supportsOpenAiApiMode) {
                            VaultUpdateField.Unchanged
                        } else {
                            openaiApiMode?.let { VaultUpdateField.Set(it) } ?: VaultUpdateField.Clear
                        },
                )
            return parseMetadataOrThrow(text)
        }

        private fun parseMetadataOrThrow(text: String): ByokVaultCredential =
            delegate.parseMetadata(delegate.parseObject(text))
                ?: throw ProvidedInferenceException.Upstream(HTTP_OK, "malformed_response")

        override suspend fun enrollWithServerProviderId(
            serverProviderId: String,
            label: String,
            apiKey: String,
            supersedesCredentialId: String?,
        ): String {
            val text =
                delegate.executeEnroll(
                    providerId = serverProviderId,
                    label = label,
                    apiKey = apiKey,
                    supersedesCredentialId = supersedesCredentialId,
                )
            val id =
                (delegate.parseObject(text)["id"] as? JsonPrimitive)
                    ?.contentOrNull
                    ?.takeIf { it.isNotBlank() }
            return id ?: throw ProvidedInferenceException.Upstream(HTTP_OK, "malformed_response")
        }

        override suspend fun fetchCacBackup(): CacBackupCredential? {
            val text =
                try {
                    delegate.executeAuthorized(
                        BYOK_CAC_CREDENTIAL_RESTORE_FUNCTION,
                        buildJsonObject {}.toString(),
                    )
                } catch (e: ProvidedInferenceException.Upstream) {
                    if (!isCredentialNotFound(e)) throw e
                    return null
                }
            return parseCacBackup(delegate.parseObject(text))
                ?: throw ProvidedInferenceException.Upstream(HTTP_OK, "malformed_response")
        }

        override suspend fun delete(vaultCredentialId: String) {
            val body = buildJsonObject { put("credentialId", vaultCredentialId) }
            executeDelete(body.toString())
        }

        override suspend fun deleteAllCacBackups(exceptCredentialId: String?) {
            val body =
                buildJsonObject {
                    put("provider", BYOK_CAC_BACKUP_PROVIDER_ID)
                    exceptCredentialId
                        ?.takeIf { it.isNotBlank() }
                        ?.let { put("exceptCredentialId", it) }
                }
            executeDelete(body.toString())
        }

        // Already-gone is success for every delete shape.
        private suspend fun executeDelete(bodyText: String) {
            try {
                delegate.executeAuthorized(BYOK_CREDENTIAL_DELETE_FUNCTION, bodyText)
            } catch (e: ProvidedInferenceException.Upstream) {
                if (!isCredentialNotFound(e)) throw e
            }
        }

        private fun isCredentialNotFound(error: ProvidedInferenceException.Upstream): Boolean =
            error.status == HTTP_NOT_FOUND && error.code == CREDENTIAL_NOT_FOUND_CODE

        private fun parseCacBackup(root: JsonObject): CacBackupCredential? {
            val password =
                (root["password"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: return null
            val id =
                (root["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: return null
            return CacBackupCredential(id = id, password = password)
        }

        internal companion object {
            const val TAG = "ByokVault"
            const val HTTP_OK = 200
            const val HTTP_UNAUTHORIZED = 401
            const val HTTP_PAYMENT_REQUIRED = 402
            const val HTTP_NOT_FOUND = 404
            const val HTTP_TOO_MANY_REQUESTS = 429
            const val CREDENTIAL_NOT_FOUND_CODE = "credential_not_found"
            val JSON_MEDIA_TYPE = "application/json".toMediaType()
        }
    }
