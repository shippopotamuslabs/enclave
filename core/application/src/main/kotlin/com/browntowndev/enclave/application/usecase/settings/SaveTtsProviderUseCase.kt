package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.config.TtsProviderAsset
import com.browntowndev.enclave.domain.model.config.TtsProviderId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.application.port.repository.TtsProviderPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

open class SaveTtsProviderUseCase
    @Inject
    constructor(
        private val repository: TtsProviderPort,
    ) {
        open suspend operator fun invoke(draft: TtsProviderDraft): Result<TtsProviderId> {
            // ENC-1168: direct fal TTS was deleted with no replacement
            // lane; fal TTS drafts (including stale persisted ones being
            // re-saved) are rejected typed, never reaching a factory.
            if (draft.provider == ApiProvider.FAL) {
                return Result.failure(
                    IllegalArgumentException("fal.ai TTS is unavailable: direct fal speech was removed (ENC-1168)."),
                )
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
