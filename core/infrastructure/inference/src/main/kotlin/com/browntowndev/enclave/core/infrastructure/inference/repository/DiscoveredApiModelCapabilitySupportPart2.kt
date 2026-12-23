package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

internal fun DiscoveredApiModel.resolveIsMusicGen(
    provider: ApiProvider,
    supportedGenerationMethods: List<String>,
): Boolean =
    when (provider) {
        ApiProvider.GOOGLE -> id.contains("lyria", ignoreCase = true)
        ApiProvider.FAL ->
            supportedGenerationMethods.any { it.mediaHintMatchesAny("audio", "music") } ||
                id.mediaHintMatchesAny("audio", "music", "stable-audio", "ace-step", "tts", "speech", "elevenlabs")
        else -> false
    }

internal fun DiscoveredApiModel.resolveIsMediaOnly(
    isImageGen: Boolean,
    isVideoGen: Boolean,
    isMusicGen: Boolean,
): Boolean {
    val anyMedia = isImageGen || isVideoGen || isMusicGen
    return anyMedia &&
        !id.contains("gemini", ignoreCase = true) &&
        !id.contains("gpt-4", ignoreCase = true)
}

internal fun DiscoveredApiModel.resolveIsChat(
    isChatOverride: Boolean?,
    provider: ApiProvider,
    isMediaOnly: Boolean,
): Boolean =
    isChatOverride ?: (
        provider.supportsChat &&
            !isMediaOnly &&
            !id.startsWithAny("whisper", "tts-") &&
            // Google TTS-only models (e.g. gemini-3.1-flash-tts-preview)
            // carry the -tts/-tts-preview suffix: never chat-capable,
            // even though the gemini media-only exception would pass them.
            !(provider == ApiProvider.GOOGLE && ApiProviderModelPolicy.isGoogleTtsModelCandidate(id))
    )

internal fun DiscoveredApiModel.resolveDerivedTasks(
    provider: ApiProvider,
    isImageGen: Boolean,
    isVideoGen: Boolean,
): Set<MediaTask> {
    if (provider == ApiProvider.FAL) return tasks
    val derived = mutableSetOf<MediaTask>()
    if (isImageGen) {
        derived.add(MediaTask.TEXT_TO_IMAGE)
        derived.add(MediaTask.EDIT_IMAGE)
    }
    if (isVideoGen) {
        derived.add(MediaTask.TEXT_TO_VIDEO)
        derived.add(MediaTask.IMAGE_TO_VIDEO)
    }
    return derived
}
