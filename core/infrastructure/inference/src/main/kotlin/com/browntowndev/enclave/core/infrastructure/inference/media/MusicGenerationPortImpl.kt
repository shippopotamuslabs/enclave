package com.browntowndev.enclave.core.infrastructure.inference.media

import com.browntowndev.enclave.application.port.media.MusicGenerationPort
import com.browntowndev.enclave.domain.model.config.MediaProviderAsset
import com.browntowndev.enclave.domain.model.media.GenerationSettings
import javax.inject.Inject

/**
 * ENC-1165: there is no Provided music function, so cloud music
 * generation has no server-side path and fails unsupported instead of
 * calling a provider API directly from the device. ENC-950: an
 * unselected model surfaces first as a visible configuration failure;
 * no default model is ever substituted.
 */
class MusicGenerationPortImpl
    @Inject
    constructor() : MusicGenerationPort {
        override suspend fun generateMusic(
            prompt: String,
            provider: MediaProviderAsset,
            settings: GenerationSettings,
        ): Result<ByteArray> {
            if (provider.selectedModelIdOrNull() == null) {
                return Result.failure(
                    IllegalStateException(
                        "No model selected for this music provider. Select a model in Settings.",
                    ),
                )
            }
            return Result.failure(
                UnsupportedOperationException(
                    "Music generation is not available through Enclave functions yet.",
                ),
            )
        }
    }
