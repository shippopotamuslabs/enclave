package com.browntowndev.enclave.core.infrastructure.inference.media

import com.browntowndev.enclave.domain.model.config.MediaProviderAsset

/**
 * ENC-950 shared selected-model extraction for the fal media ports: the
 * trimmed user-selected model id, or null when unselected/blank. Each
 * port maps null to its own configuration-failure message and forwards
 * the trimmed id as-is (any fal model, listed or not).
 */
internal fun MediaProviderAsset.selectedModelIdOrNull(): String? =
    modelName?.trim()?.takeIf { it.isNotBlank() }
