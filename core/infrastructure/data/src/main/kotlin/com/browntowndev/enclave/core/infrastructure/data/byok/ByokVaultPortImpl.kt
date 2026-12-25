package com.browntowndev.enclave.core.infrastructure.data.byok

import com.browntowndev.enclave.application.port.inference.BYOK_CAC_CREDENTIAL_RESTORE_FUNCTION
import com.browntowndev.enclave.application.port.inference.BYOK_CREDENTIAL_DELETE_FUNCTION
import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.inference.CacBackupCredential
import com.browntowndev.enclave.application.port.inference.ProvidedEndpointsPort
import com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.byokVaultProviderId
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/**
 * HTTP client for the BYOK vault functions (ENC-1159): `byokCredentialEnroll`
 * and `byokCredentialDelete`. Mirrors the Provided clients' discipline —
 * Firebase ID token as bearer (signed-out throws
 * [ProvidedInferenceException.Unauthenticated], never an invented
 * request), endpoint derived from the shipped project id, HTTP failures
 * mapped onto the typed Provided exception vocabulary. The enrolled API
 * key is sent once over the bearer-authed TLS channel and never logged.
 *
 * HTTP classification deliberately mirrors `ProvidedHttpSupport` /
 * `ProvidedHttpErrorKind` in `:core:infrastructure:inference` rather
 * than consuming it: this module must not depend on the inference
 * module (sibling infrastructure modules compose in `:app`, and the
 * inference module drags in the native engines). The mapping semantics
 * stay in lockstep — see [mapHttpError].
 */
@Singleton
class ByokVaultPortImpl
    @Inject
    constructor(
        private val tokenPort: ProvidedInferenceTokenPort,
        private val endpointPort: ProvidedEndpointsPort,
        private val loggingPort: LoggingPort,
        private val okHttpClient: OkHttpClient,
    ) : ByokVaultPort {
        private val delegate =
            ByokVaultPortImplDelegate(
                tokenPort = tokenPort,
                endpointPort = endpointPort,
                loggingPort = loggingPort,
                okHttpClient = okHttpClient,
            )

        override suspend fun enroll(
            provider: ApiProvider,
            label: String,
            apiKey: String,
        ): ByokVaultCredential {
            val providerId =
                provider.byokVaultProviderId
                    ?: throw InferenceModelNotConfiguredException(
                        "${provider.displayName} credentials cannot be stored in the BYOK vault.",
                    )
            val text = delegate.executeEnroll(providerId, label, apiKey)
            val root = delegate.parseObject(text)
            return delegate.parseMetadata(root)
                ?: throw ProvidedInferenceException.Upstream(HTTP_OK, "malformed_response")
        }

        override suspend fun enrollWithServerProviderId(
            serverProviderId: String,
            label: String,
            apiKey: String,
        ): String {
            val text = delegate.executeEnroll(serverProviderId, label, apiKey)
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
                    // No CAC backup server-side is an authoritative
                    // absence, not an error (ENC-1100).
                    if (e.status != HTTP_NOT_FOUND || e.code != CREDENTIAL_NOT_FOUND_CODE) throw e
                    return null
                }
            val root = delegate.parseObject(text)
            val password =
                (root["password"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: throw ProvidedInferenceException.Upstream(HTTP_OK, "malformed_response")
            val id = (root["id"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            return CacBackupCredential(id = id, password = password)
        }

        override suspend fun delete(vaultCredentialId: String) {
            val body = buildJsonObject { put("credentialId", vaultCredentialId) }
            try {
                delegate.executeAuthorized(BYOK_CREDENTIAL_DELETE_FUNCTION, body.toString())
            } catch (e: ProvidedInferenceException.Upstream) {
                // Idempotent delete: already gone server-side is success.
                if (e.status != HTTP_NOT_FOUND || e.code != CREDENTIAL_NOT_FOUND_CODE) throw e
            }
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
