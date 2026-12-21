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
        val googleApiVersion: String?,
        val headersHash: String,
        val apiKeyHash: String,
    ) : ServiceIdentity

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
