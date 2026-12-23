package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.byokVaultCredentialId
import com.browntowndev.enclave.domain.model.config.isByokVaultProxyEligible
import com.browntowndev.enclave.domain.model.config.supportsByokVaultProxyChat
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import javax.inject.Inject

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
            return metadata
        }
    }

/**
 * Deletes a vaulted credential: server vault row first, then the local
 * metadata row. Idempotent on both sides: a server 404
 * `credential_not_found` counts as success (the port also maps it), so
 * local cleanup still runs; any other server error surfaces and the
 * local row remains.
 */
interface DeleteByokVaultCredentialUseCase {
    suspend operator fun invoke(vaultCredentialId: String)
}

class DeleteByokVaultCredentialUseCaseImpl
    @Inject
    constructor(
        private val byokVaultPort: ByokVaultPort,
        private val apiModelRepository: ApiModelPort,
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
            apiModelRepository
                .getAllCredentials()
                .firstOrNull { it.isByokVaultProxyEligible && it.byokVaultCredentialId == vaultCredentialId }
                ?.let { apiModelRepository.deleteCredentials(it.id) }
        }

        private companion object {
            const val HTTP_NOT_FOUND = 404
            const val CREDENTIAL_NOT_FOUND_CODE = "credential_not_found"
        }
    }
