package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel
import com.browntowndev.enclave.domain.model.media.OutputMediaKind

internal fun DiscoveredApiModel.outputHasKind(kind: OutputMediaKind): Boolean =
    outputSchema?.mediaUrlPaths?.any { it.kind == kind } == true

internal fun String.mediaHintMatches(value: String): Boolean = contains(value, ignoreCase = true)

internal fun String.mediaHintMatchesAny(vararg values: String): Boolean = values.any { mediaHintMatches(it) }

internal fun String.startsWithAny(vararg values: String): Boolean = values.any { startsWith(it, ignoreCase = true) }

/**
 * Applies catalog capability derivation for [provider]: blacklisted ids return null, media
 * flags are derived per provider, and non-FAL models get tasks derived from their media
 * flags. FAL models keep their declared tasks plus schema-derived tasks (ENC-950):
 * capabilities come from declared flags and input/output schema signals, never the id.
 */
internal fun DiscoveredApiModel.applyCatalogCapabilities(
    provider: ApiProvider,
    isChatOverride: Boolean? = null,
    isImageGenOverride: Boolean? = null,
    isVideoGenOverride: Boolean? = null,
): DiscoveredApiModel? {
    if (isBlacklistedCatalogModel(provider)) return null

    val isImageGen =
        resolveIsImageGen(
            provider = provider,
            isImageGenOverride = isImageGenOverride,
        )
    val isVideoGen =
        resolveIsVideoGen(
            provider = provider,
            isVideoGenOverride = isVideoGenOverride,
        )
    val isMusicGen = resolveIsMusicGen(provider = provider)
    val isMediaOnly =
        resolveIsMediaOnly(
            isImageGen = isImageGen,
            isVideoGen = isVideoGen,
            isMusicGen = isMusicGen,
        )
    val isChat =
        resolveIsChat(
            isChatOverride = isChatOverride,
            provider = provider,
            isMediaOnly = isMediaOnly,
        )

    return copy(
        isChatCapable = isChat,
        isImageGenerationCapable = isImageGen,
        isVideoGenerationCapable = isVideoGen,
        isAudioGenerationCapable = isMusicGen,
        tasks = resolveDerivedTasks(provider = provider, isImageGen = isImageGen, isVideoGen = isVideoGen),
    )
}

private fun DiscoveredApiModel.isBlacklistedCatalogModel(provider: ApiProvider): Boolean =
    when (provider) {
        ApiProvider.OPENAI ->
            id.mediaHintMatchesAny("dall-e-2", "canary") || id.startsWithAny("whisper", "tts-")
        ApiProvider.GOOGLE -> id.mediaHintMatchesAny("imagen-1", "imagen-2", "aqa")
        else -> false
    }

private fun DiscoveredApiModel.resolveIsImageGen(
    provider: ApiProvider,
    isImageGenOverride: Boolean?,
): Boolean =
    when (provider) {
        ApiProvider.OPENAI -> id.mediaHintMatchesAny("dall-e-3", "gpt-image-")
        // ENC-950: the supportedGenerationMethods signal is removed — no
        // caller ever passed non-default methods (sole prod caller uses
        // the empty default), so the Google predict term was unreachable
        // and default-equivalent. Name-based Google terms are unchanged.
        ApiProvider.GOOGLE -> id.mediaHintMatchesAny("imagen-3", "nano-banana")
        ApiProvider.XAI -> isImageGenOverride ?: false
        // ENC-950: fal capabilities come from discovered metadata only —
        // the declared flag or an IMAGE output-schema kind. The model id
        // text never grants capability.
        ApiProvider.FAL -> isImageGenerationCapable || outputHasKind(OutputMediaKind.IMAGE)
        else -> false
    }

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

private fun DiscoveredApiModel.resolveIsVideoGen(
    provider: ApiProvider,
    isVideoGenOverride: Boolean?,
): Boolean =
    when (provider) {
        // predictLongRunning term removed with the methods signal (see
        // resolveIsImageGen); the veo name term is unchanged.
        ApiProvider.GOOGLE -> id.contains("veo", ignoreCase = true)
        ApiProvider.XAI -> isVideoGenOverride ?: false
        // ENC-950: declared flag or VIDEO output-schema kind only.
        ApiProvider.FAL -> isVideoGenerationCapable || outputHasKind(OutputMediaKind.VIDEO)
        else -> false
    }

