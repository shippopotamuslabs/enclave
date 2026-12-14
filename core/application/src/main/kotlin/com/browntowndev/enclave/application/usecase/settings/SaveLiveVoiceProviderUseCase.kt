package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderAsset
import com.browntowndev.enclave.domain.model.config.LiveVoiceProviderId
import com.browntowndev.enclave.application.port.repository.LiveVoiceProviderPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

open class SaveLiveVoiceProviderUseCase
    @Inject
    constructor(
        private val repository: LiveVoiceProviderPort,
    ) {
        open suspend operator fun invoke(draft: LiveVoiceProviderDraft): Result<LiveVoiceProviderId> =
            suspendRunCatching {
                val finalCredentialAlias =
                    draft.sourceCredentialAlias?.takeIf { it.isNotBlank() } ?: draft.credentialAlias
                repository.saveLiveVoiceProvider(
                    asset =
                        LiveVoiceProviderAsset(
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
