package com.browntowndev.enclave.feature.onboarding

import com.browntowndev.enclave.core.ui.component.byok.ApiConnectionTestStatus
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

internal fun ApiConnectionTestStatus.resetIfSucceeded(): ApiConnectionTestStatus =
    if (this == ApiConnectionTestStatus.SUCCESS) ApiConnectionTestStatus.IDLE else this

/** Mirrors Settings' filterMediaModels (capability + provider task candidacy). */
internal fun filterMediaModelsForOnboarding(
    models: List<DiscoveredApiModel>,
    capability: com.browntowndev.enclave.domain.model.config.MediaCapability,
    provider: com.browntowndev.enclave.domain.model.inference.ApiProvider,
): List<DiscoveredApiModel> =
    models.filter { model ->
        val matchesCapability =
            when (capability) {
                com.browntowndev.enclave.domain.model.config.MediaCapability.IMAGE -> model.isImageGenerationCapable
                com.browntowndev.enclave.domain.model.config.MediaCapability.VIDEO -> model.isVideoGenerationCapable
                com.browntowndev.enclave.domain.model.config.MediaCapability.MUSIC -> {
                    if (provider == com.browntowndev.enclave.domain.model.inference.ApiProvider.FAL) {
                        com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy.isFalMusicModelCandidate(model.id)
                    } else {
                        model.isAudioGenerationCapable
                    }
                }
            }
        matchesCapability
    }
