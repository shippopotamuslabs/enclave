package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.config.enforcePinningInvariant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * Builds the sanitized OpenRouter `provider` block for Provided proxy
 * requests (ENC-1077). Client-side mirror of the proxy allowlist: only
 * known keys are emitted, the pinned slug is validated before it can
 * pin `order`/`only`, and an invalid slug degrades to automatic routing
 * instead of a block the proxy would reject with 400.
 */
internal object ProvidedProviderBlockSerializer {
    // Client mirror of the proxy allowlist (`functions/src/inference/inferenceProxy.ts`):
    // each slash segment is alphanumerics joined by single separators, and the
    // full slug is at most 64 characters. Trailing or doubled separators,
    // spaces, and empty segments never match.
    private val slugSegmentPattern = Regex("[A-Za-z0-9]+([._-][A-Za-z0-9]+)*")

    private const val MAX_SLUG_LENGTH = 64

    /** Returns the trimmed slug when every segment is valid, else null. */
    fun sanitizedSlug(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_SLUG_LENGTH) return null
        val segments = trimmed.split('/')
        if (segments.any { !slugSegmentPattern.matches(it) }) return null
        return trimmed
    }

    fun buildProviderObject(configuration: OpenRouterRoutingConfiguration): JsonObject {
        val slug = sanitizedSlug(configuration.preferredProvider)
        val effective =
            configuration
                .copy(preferredProvider = slug)
                .enforcePinningInvariant()
        return if (slug != null) {
            buildJsonObject {
                put("order", JsonArray(listOf(JsonPrimitive(slug))))
                put("only", JsonArray(listOf(JsonPrimitive(slug))))
                put("allow_fallbacks", false)
                put("require_parameters", effective.requireParameters)
                put("data_collection", effective.dataCollectionPolicy.wireValue)
                put("zdr", effective.zeroDataRetention)
            }
        } else {
            buildJsonObject {
                put("allow_fallbacks", effective.allowFallbacks)
                put("require_parameters", effective.requireParameters)
                put("data_collection", effective.dataCollectionPolicy.wireValue)
                put("zdr", effective.zeroDataRetention)
                put("sort", effective.providerSort.wireValue)
            }
        }
    }

    /** Attaches the `provider` object at the top level of [innerBody]. */
    fun attach(
        innerBody: JsonObject,
        configuration: OpenRouterRoutingConfiguration,
    ): JsonObject = JsonObject(innerBody + ("provider" to buildProviderObject(configuration)))

    /** Reads the catalog model id from the inner body's `model` key. */
    fun modelIdOf(innerBody: JsonObject): String? =
        (innerBody["model"] as? JsonPrimitive)
            ?.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
}
