package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

internal fun String.mediaHintMatches(value: String): Boolean = contains(value, ignoreCase = true)

internal fun String.mediaHintMatchesAny(vararg values: String): Boolean = values.any { mediaHintMatches(it) }

internal fun String.startsWithAny(vararg values: String): Boolean = values.any { startsWith(it, ignoreCase = true) }

/**
 * Applies catalog capability derivation for [provider]: blacklisted ids return null, media
 * flags are derived from the id and generation methods, and non-FAL models get tasks
 * derived from their media flags (FAL models keep their declared tasks).
 */
internal fun DiscoveredApiModel.applyCatalogCapabilities(
    provider: ApiProvider,
    supportedGenerationMethods: List<String> = emptyList(),
    isChatOverride: Boolean? = null,
    isImageGenOverride: Boolean? = null,
    isVideoGenOverride: Boolean? = null,
): DiscoveredApiModel? {
    if (isBlacklistedCatalogModel(provider)) return null

    val isImageGen =
        resolveIsImageGen(
            provider = provider,
            supportedGenerationMethods = supportedGenerationMethods,
            isImageGenOverride = isImageGenOverride,
        )
    val isVideoGen =
        resolveIsVideoGen(
            provider = provider,
            supportedGenerationMethods = supportedGenerationMethods,
            isVideoGenOverride = isVideoGenOverride,
        )
    val isMusicGen =
        resolveIsMusicGen(
            provider = provider,
            supportedGenerationMethods = supportedGenerationMethods,
        )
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
    supportedGenerationMethods: List<String>,
    isImageGenOverride: Boolean?,
): Boolean =
    when (provider) {
        ApiProvider.OPENAI -> id.mediaHintMatchesAny("dall-e-3", "gpt-image-")
        ApiProvider.GOOGLE -> {
            val predictImagen =
                supportedGenerationMethods.any { it.equals("predict", ignoreCase = true) } &&
                    id.contains("imagen", ignoreCase = true)
            id.mediaHintMatchesAny("imagen-3", "nano-banana") || predictImagen
        }
        ApiProvider.XAI -> isImageGenOverride ?: false
        ApiProvider.FAL ->
            supportedGenerationMethods.any { it.mediaHintMatches("image") } ||
                id.mediaHintMatchesAny("flux", "imagen", "seedream", "recraft", "ideogram", "stable-diffusion")
        else -> false
    }

private fun DiscoveredApiModel.resolveIsVideoGen(
    provider: ApiProvider,
    supportedGenerationMethods: List<String>,
    isVideoGenOverride: Boolean?,
): Boolean =
    when (provider) {
        ApiProvider.GOOGLE ->
            id.contains("veo", ignoreCase = true) ||
                supportedGenerationMethods.any { it.equals("predictLongRunning", ignoreCase = true) }
        ApiProvider.XAI -> isVideoGenOverride ?: false
        ApiProvider.FAL ->
            supportedGenerationMethods.any { it.mediaHintMatches("video") } ||
                id.mediaHintMatchesAny("video", "kling", "seedance", "wan", "hailuo")
        else -> false
    }

