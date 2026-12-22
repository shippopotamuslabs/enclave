package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.byokVaultCredentialId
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
    ) : EnrollByokVaultCredentialUseCase {
        override suspend fun invoke(
            provider: ApiProvider,
            label: String,
            apiKey: String,
            existingCredentialsId: ApiCredentialsId?,
            baseUrl: String?,
        ): ByokVaultCredential {
            val metadata =
                byokVaultPort.enroll(
                    provider = provider,
                    label = label,
                    apiKey = apiKey,
                )
            // Blank-key save: only the enroll call above ever sees the key.
            // With an existing id this updates that row in place (presets
            // stay linked); callers use it only for rows that already carry
            // no local key, since a blank save keeps an existing local key.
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
 * metadata row. Idempotent for the local row (already-absent is fine);
 * a server-side missing credential surfaces as the port's typed error.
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
            byokVaultPort.delete(vaultCredentialId)
            apiModelRepository
                .getAllCredentials()
                .firstOrNull { it.byokVaultCredentialId == vaultCredentialId }
                ?.let { apiModelRepository.deleteCredentials(it.id) }
        }
    }
