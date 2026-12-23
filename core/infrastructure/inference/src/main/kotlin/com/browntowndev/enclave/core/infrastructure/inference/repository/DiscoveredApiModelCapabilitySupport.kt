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
        // ENC-950: fal capabilities come from discovered metadata only —
        // the declared flag or an IMAGE output-schema kind. The model id
        // text never grants capability.
        ApiProvider.FAL -> isImageGenerationCapable || outputHasKind(OutputMediaKind.IMAGE)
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
        // ENC-950: declared flag or VIDEO output-schema kind only.
        ApiProvider.FAL -> isVideoGenerationCapable || outputHasKind(OutputMediaKind.VIDEO)
        else -> false
    }

