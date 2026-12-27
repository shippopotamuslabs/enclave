package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.supportsByokVaultProxyChat
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * The server enroll succeeded but persisting the local credential row
 * failed (ENC-1168): signals a post-enroll persistence failure so the
 * caller reports a save failure, not an enroll failure.
 */
class VaultEnrollPersistenceException(
    val persistenceCause: Throwable,
) : Exception("Vault enrollment succeeded but persisting the local credential failed.", persistenceCause)

/**
 * Enrolls a provider key into the server BYOK vault (ENC-1159) and
 * persists a metadata-only local credential row: the row carries the
 * `vaulted:<id>` alias marker and a null encrypted key (blank-key save
 * path), so no key material is ever stored on device for vaulted
 * credentials. Returns the vault metadata.
 */
interface EnrollByokVaultCredentialUseCase {
    suspend operator fun invoke(
        provider: ApiProvider,
        label: String,
        apiKey: String,
        existingCredentialsId: ApiCredentialsId? = null,
        baseUrl: String? = null,
    ): ByokVaultCredential
}

class EnrollByokVaultCredentialUseCaseImpl
    @Inject
    constructor(
        private val byokVaultPort: ByokVaultPort,
        private val apiModelRepository: ApiModelPort,
        private val apiKeyProvider: ApiKeyProviderPort,
    ) : EnrollByokVaultCredentialUseCase {
        override suspend fun invoke(
            provider: ApiProvider,
            label: String,
            apiKey: String,
            existingCredentialsId: ApiCredentialsId?,
            baseUrl: String?,
        ): ByokVaultCredential {
            // Vaulted chat runs through the BYOK proxy, which can only
            // drive OpenAI-compatible providers today. Reject before any
            // server enroll so no orphan vault row is created.
            if (!provider.supportsByokVaultProxyChat) {
                throw InferenceModelNotConfiguredException(
                    "${provider.displayName} credentials cannot be stored in the BYOK vault: " +
                        "vault proxy chat is not supported for this provider.",
                )
            }
            // A blank-key save onto a row that already resolves to a
            // device key would resurrect that device key under the new
            // vault alias. Vault rotation onto an existing vaulted row
            // (no local key anywhere) stays allowed.
            if (existingCredentialsId != null) {
                val existing = apiModelRepository.getCredentialsById(existingCredentialsId)
                val hasDeviceKey =
                    existing != null &&
                        (
                            existing.encryptedApiKey != null ||
                                !apiKeyProvider.getApiKey(existing.credentialAlias).isNullOrBlank()
                        )
                if (hasDeviceKey) {
                    throw InferenceModelNotConfiguredException(
                        "Existing credential already holds a device API key; " +
                            "vault enrollment cannot reuse it. Delete it or enroll as a new credential.",
                    )
                }
            }
            val metadata =
                byokVaultPort.enroll(
                    provider = provider,
                    label = label,
                    apiKey = apiKey,
                )
            // Blank-key save: only the enroll call above ever sees the key.
            // With an existing id this updates that row in place (presets
            // stay linked); the guard above has already rejected rows
            // that carry a device key.
            try {
                apiModelRepository.saveCredentials(
                    credentials =
                        ApiCredentials(
                            id = existingCredentialsId ?: ApiCredentialsId(""),
                            displayName = metadata.label.ifBlank { provider.displayName },
                            provider = provider,
                            baseUrl = baseUrl?.takeIf { it.isNotBlank() } ?: provider.defaultBaseUrl(),
                            credentialAlias =
                                ByokVaultCredentialMarker.aliasFor(metadata.id),
                            encryptedApiKey = null,
                        ),
                    apiKey = "",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw VaultEnrollPersistenceException(e)
            }
            return metadata
        }
    }

/**
 * Enrolls a key under a raw server vault provider id (search/media
 * rows, ENC-1165) and returns the vault credential id. The plaintext
 * key goes only to the enroll call; callers persist the
 * `vaulted:<id>` marker in their own settings storage (search alias
 * slot, media credential alias) — no device key is ever written.
 */
interface EnrollVaultCredentialByServerIdUseCase {
    suspend operator fun invoke(
        serverProviderId: String,
        label: String,
        apiKey: String,
    ): String
}

class EnrollVaultCredentialByServerIdUseCaseImpl
    @Inject
    constructor(
        private val byokVaultPort: ByokVaultPort,
    ) : EnrollVaultCredentialByServerIdUseCase {
        override suspend fun invoke(
            serverProviderId: String,
            label: String,
            apiKey: String,
        ): String {
            require(serverProviderId.isNotBlank()) { "Vault provider id is required." }
            require(apiKey.isNotBlank()) { "API key is required to store a credential in the vault." }
            val vaultCredentialId =
                byokVaultPort.enrollWithServerProviderId(
                    serverProviderId = serverProviderId,
                    label = label,
                    apiKey = apiKey,
                )
            require(vaultCredentialId.isNotBlank()) { "Vault enrollment returned no credential id." }
            return vaultCredentialId
        }
    }

/**
 * Deletes a vaulted credential server-side only (ENC-1165 review F12):
 * local row/marker cleanup is owned by each caller's own flow (chat
 * asset deletion, media asset deletion, search-key clear), never here.
 * Idempotent: a server 404 `credential_not_found` counts as success
 * (the port also maps it); any other server error surfaces.
 */
interface DeleteByokVaultCredentialUseCase {
    suspend operator fun invoke(vaultCredentialId: String)
}

class DeleteByokVaultCredentialUseCaseImpl
    @Inject
    constructor(
        private val byokVaultPort: ByokVaultPort,
    ) : DeleteByokVaultCredentialUseCase {
        override suspend fun invoke(vaultCredentialId: String) {
            try {
                byokVaultPort.delete(vaultCredentialId)
            } catch (e: ProvidedInferenceException.Upstream) {
                // Idempotent delete: already gone server-side is success.
                // The port maps this too; this catch keeps the use case
                // correct for any port implementation that surfaces it.
                if (e.status != HTTP_NOT_FOUND || e.code != CREDENTIAL_NOT_FOUND_CODE) throw e
            }
        }

        private companion object {
            const val HTTP_NOT_FOUND = 404
            const val CREDENTIAL_NOT_FOUND_CODE = "credential_not_found"
        }
    }
