package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.domain.model.config.MediaCapability
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.media.ImageInputRequirement
import com.browntowndev.enclave.domain.model.media.OutputMediaKind

internal fun DiscoveredApiModel.resolveIsMusicGen(provider: ApiProvider): Boolean =
    when (provider) {
        ApiProvider.GOOGLE -> id.contains("lyria", ignoreCase = true)
        // ENC-950: declared audio flag or AUDIO output-schema kind only.
        ApiProvider.FAL -> isAudioGenerationCapable || outputHasKind(OutputMediaKind.AUDIO)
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
    if (provider == ApiProvider.FAL) return falSchemaDerivedTasks(isImageGen = isImageGen, isVideoGen = isVideoGen)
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

/**
 * ENC-950 fal task derivation: declared tasks stay authoritative; derived
 * signals only add tasks. [isImageGen]/[isVideoGen] are already
 * flag-inclusive (declared flag OR output-schema kind), so text-to-media
 * and reference-image tasks gate symmetrically on them: capability with
 * no declared task of that kind gains the text task — unless the schema
 * REQUIRES a reference image (PR-Agent A: text-only generation cannot
 * run then) — and a non-NONE image input requirement adds the
 * reference-image task (edit / image-to-video).
 */
private fun DiscoveredApiModel.falSchemaDerivedTasks(
    isImageGen: Boolean,
    isVideoGen: Boolean,
): Set<MediaTask> {
    val derived = tasks.toMutableSet()
    val imageInput = inputSchema?.imageInput ?: ImageInputRequirement.NONE
    val textGenerationRunnable = imageInput != ImageInputRequirement.REQUIRED
    if (isImageGen && textGenerationRunnable && derived.none { it.kind == MediaCapability.IMAGE }) {
        derived.add(MediaTask.TEXT_TO_IMAGE)
    }
    if (isImageGen && imageInput != ImageInputRequirement.NONE) {
        derived.add(MediaTask.EDIT_IMAGE)
    }
    if (isVideoGen && textGenerationRunnable && derived.none { it.kind == MediaCapability.VIDEO }) {
        derived.add(MediaTask.TEXT_TO_VIDEO)
    }
    if (isVideoGen && imageInput != ImageInputRequirement.NONE) {
        derived.add(MediaTask.IMAGE_TO_VIDEO)
    }
    return derived
}
