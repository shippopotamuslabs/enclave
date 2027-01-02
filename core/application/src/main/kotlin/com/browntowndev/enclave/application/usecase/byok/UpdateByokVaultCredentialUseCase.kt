package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.OpenAiApiMode
import com.browntowndev.enclave.domain.model.config.supportsByokCustomBaseUrl
import com.browntowndev.enclave.domain.model.config.supportsOpenAiApiMode
import javax.inject.Inject

interface UpdateByokVaultCredentialUseCase {
    suspend operator fun invoke(
        credentialsId: ApiCredentialsId,
        label: String,
        baseUrl: String?,
        openaiApiMode: OpenAiApiMode?,
    ): ByokVaultCredential
}

class UpdateByokVaultCredentialUseCaseImpl
    @Inject
    constructor(
        private val byokVaultPort: ByokVaultPort,
        private val apiModelRepository: ApiModelPort,
    ) : UpdateByokVaultCredentialUseCase {
        override suspend fun invoke(
            credentialsId: ApiCredentialsId,
            label: String,
            baseUrl: String?,
            openaiApiMode: OpenAiApiMode?,
        ): ByokVaultCredential {
            val existing =
                apiModelRepository.getCredentialsById(credentialsId)
                    ?: throw IllegalArgumentException("API credentials not found: $credentialsId")
            val vaultCredentialId =
                ByokVaultCredentialMarker.vaultCredentialIdFromAlias(existing.credentialAlias)
                    ?: throw IllegalArgumentException("Credential is not vaulted: $credentialsId")
            val provider = existing.provider
            val effectiveBaseUrl =
                if (provider.supportsByokCustomBaseUrl) {
                    baseUrl?.trim()?.takeIf { it.isNotBlank() }
                } else {
                    null
                }
            val effectiveMode = openaiApiMode?.takeIf { provider.supportsOpenAiApiMode }
            val metadata =
                byokVaultPort.updateMetadata(
                    vaultCredentialId = vaultCredentialId,
                    label = label,
                    baseUrl = effectiveBaseUrl,
                    openaiApiMode = effectiveMode,
                )
            apiModelRepository.saveCredentials(
                credentials =
                    existing.copy(
                        displayName = label.ifBlank { metadata.label.ifBlank { existing.displayName } },
                        baseUrl =
                            if (provider.supportsByokCustomBaseUrl) {
                                metadata.baseUrl ?: effectiveBaseUrl
                            } else {
                                existing.baseUrl
                            },
                        openaiApiMode =
                            if (provider.supportsOpenAiApiMode) {
                                metadata.openaiApiMode ?: effectiveMode
                            } else {
                                existing.openaiApiMode
                            },
                        encryptedApiKey = null,
                    ),
                apiKey = "",
            )
            return metadata
        }
    }
