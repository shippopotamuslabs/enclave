package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.usecase.settings.ResolveAssignedModelSelectionUseCase
import com.browntowndev.enclave.domain.model.inference.LiveVoiceToolset
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.media.LiveVoicePort
import com.browntowndev.enclave.application.port.security.ApiKeyProviderPort
import javax.inject.Inject

open class LiveVoiceSessionUseCase
    @Inject
    constructor(
        private val resolveAssignedModelSelectionUseCase: ResolveAssignedModelSelectionUseCase,
        private val liveVoicePort: LiveVoicePort,
        private val apiKeyProvider: ApiKeyProviderPort,
    ) {
        open suspend operator fun invoke(): Result<LiveVoiceSessionOpenResult> {
            val selection =
                resolveAssignedModelSelectionUseCase(ModelType.LIVE_VOICE)
                    ?: return Result.failure(IllegalStateException("No Live Voice provider assigned."))

            val asset =
                selection.liveVoiceAsset
                    ?: return Result.failure(IllegalStateException("Assigned Live Voice selection is invalid."))

            val apiKey =
                apiKeyProvider.getApiKey(asset.credentialAlias)
                    ?: return Result.failure(
                        IllegalStateException("API key not found for Live Voice provider: ${asset.displayName}"),
                    )

            return liveVoicePort
                .openSession(asset, apiKey, tools = LiveVoiceToolset.tools)
                .map { session ->
                    LiveVoiceSessionOpenResult(session = session, asset = asset)
                }
        }
    }
