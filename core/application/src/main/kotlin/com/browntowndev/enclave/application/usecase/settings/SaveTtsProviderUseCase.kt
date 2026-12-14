package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.application.port.repository.TtsProviderPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

open class SaveTtsProviderUseCase
    @Inject
    constructor(
        private val repository: TtsProviderPort,
    ) {
        open suspend operator fun invoke(draft: TtsProviderDraft): Result<TtsProviderId> {
            if (draft.provider == ApiProvider.FAL) {
                val modelName = draft.modelName?.trim().orEmpty()
                if (modelName.isBlank()) {
                    return Result.failure(IllegalArgumentException("fal.ai TTS requires a model ID."))
                }
                if (!ApiProviderModelPolicy.isFalTtsModelCandidate(modelName)) {
                    return Result.failure(
                        IllegalArgumentException("Model '$modelName' is not a supported fal.ai TTS endpoint."),
                    )
                }
            }
            return suspendRunCatching {
                val finalCredentialAlias = draft.sourceCredentialAlias?.takeIf { it.isNotBlank() } ?: draft.credentialAlias
                repository.saveTtsProvider(
                    asset =
                        TtsProviderAsset(
                            id = draft.id,
                            displayName = draft.displayName,
                            provider = draft.provider,
                            voiceName = draft.voiceName,
                            modelName = draft.modelName,
                            baseUrl = draft.baseUrl,
                            credentialAlias = finalCredentialAlias,
                        ),
                    apiKey = draft.apiKey.takeIf { it.isNotBlank() },
                )
            }
        }
    }
