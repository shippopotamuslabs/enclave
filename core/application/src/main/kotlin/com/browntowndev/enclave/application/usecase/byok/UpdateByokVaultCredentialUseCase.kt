package com.browntowndev.enclave.application.usecase.byok

import com.browntowndev.enclave.application.port.inference.ByokVaultPort
import com.browntowndev.enclave.application.port.repository.ApiModelPort
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ByokVaultCredential
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.OpenAiApiMode
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import javax.inject.Inject

interface UpdateByokVaultCredentialUseCase {
    suspend operator fun invoke(
        credentialsId: ApiCredentialsId,
        provider: ApiProvider,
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
            provider: ApiProvider,
            label: String,
            baseUrl: String?,
            openaiApiMode: OpenAiApiMode?,
        ): ByokVaultCredential {
            val existing =
                apiModelRepository.getCredentialsById(credentialsId)
                    ?: throw IllegalArgumentException("API credentials not found: $credentialsId")
            if (provider != existing.provider) {
                throw InferenceModelNotConfiguredException(
                    "Cannot update a vault credential under a different provider.",
                )
            }
            val vaultCredentialId =
                ByokVaultCredentialMarker.vaultCredentialIdFromAlias(existing.credentialAlias)
                    ?: throw IllegalArgumentException("Credential is not vaulted: $credentialsId")
            val routing = effectiveVaultRouting(provider, baseUrl, openaiApiMode)
            val metadata =
                byokVaultPort.updateMetadata(
                    vaultCredentialId = vaultCredentialId,
                    provider = provider,
                    label = label,
                    baseUrl = routing.baseUrl,
                    openaiApiMode = routing.openaiApiMode,
                )
            apiModelRepository.saveCredentials(
                credentials =
                    existing.copy(
                        displayName = label.ifBlank { metadata.label.ifBlank { existing.displayName } },
                        baseUrl =
                            persistedVaultBaseUrl(
                                provider = provider,
                                metadataBaseUrl = metadata.baseUrl,
                                routing = routing,
                                unsupportedFallback = existing.baseUrl,
                            ),
                        openaiApiMode =
                            persistedVaultMode(
                                provider = provider,
                                metadataMode = metadata.openaiApiMode,
                                routing = routing,
                                unsupportedFallback = existing.openaiApiMode,
                            ),
                        encryptedApiKey = null,
                    ),
                apiKey = "",
            )
            return metadata
        }
    }
