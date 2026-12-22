package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Identity of an active inference service in the factory's cache: two
 * requests resolve to the same cached service exactly when their identities
 * are equal. Top-level (ENC-795) so the factory, its extracted resolver and
 * builder, and tests all reference one type instead of a nested type on
 * [InferenceFactoryImpl].
 *
 * The [Api] identity is the config-keyed registry key (ENC-917): it holds
 * the raw service-construction inputs (resolved base URL, normalized
 * request headers, API key, reasoning effort, OpenRouter routing) plus the
 * config/credentials ids, and data-class equality on those raw values
 * decides reuse — no hand-rolled hashes. Fields that do not affect the
 * constructed service (display name, tuning values) are deliberately not
 * part of the key, preserving the previous reuse semantics exactly. The
 * [Local] identity stays keyed on the model file's own SHA-256 and
 * extension, which is the file identity itself, not a config hash.
 */
internal sealed interface ServiceIdentity {
    data class Api(
        val modelType: ModelType,
        val configId: ApiModelConfigurationId,
        val credentialsId: ApiCredentialsId,
        val provider: ApiProvider,
        val modelId: String,
        val baseUrl: String?,
        val reasoningEffort: String?,
        val openRouterRouting: OpenRouterRoutingIdentity,
        val headers: Map<String, String>,
        val apiKey: String,
    ) : ServiceIdentity {
        // The key retains the raw API key and headers for equality; keep
        // them out of any string form so the secret cannot leak via logs.
        override fun toString(): String =
            "Api(modelType=$modelType, configId=$configId, credentialsId=$credentialsId, " +
                "provider=$provider, modelId=$modelId, baseUrl=$baseUrl, " +
                "reasoningEffort=$reasoningEffort, openRouterRouting=$openRouterRouting, " +
                "headers=<redacted>, apiKey=<redacted>)"
    }

    data class Local(
        val modelSha256: String,
        val extension: String,
    ) : ServiceIdentity

    /** Provided catalog routing (ENC-1148): keyed by slot + catalog model id only. */
    data class Provided(
        val modelType: ModelType,
        val modelId: String,
    ) : ServiceIdentity
}

internal data class OpenRouterRoutingIdentity(
    val providerSort: String,
    val allowFallbacks: Boolean,
    val requireParameters: Boolean,
    val dataCollectionPolicy: String,
    val zeroDataRetention: Boolean,
    val preferredProvider: String?,
)
