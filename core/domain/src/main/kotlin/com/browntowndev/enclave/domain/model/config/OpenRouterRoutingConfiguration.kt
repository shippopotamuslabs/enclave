package com.browntowndev.enclave.domain.model.config

enum class OpenRouterProviderSort(
    val wireValue: String,
    val displayName: String,
) {
    PRICE("price", "Price"),
    LATENCY("latency", "Latency"),
    THROUGHPUT("throughput", "Throughput"),
    ;

    companion object {
        fun fromWireValue(value: String?): OpenRouterProviderSort = entries.firstOrNull { it.wireValue == value } ?: THROUGHPUT
    }
}

enum class OpenRouterDataCollectionPolicy(
    val wireValue: String,
    val displayName: String,
) {
    ALLOW("allow", "Allow"),
    DENY("deny", "Deny"),
    ;

    companion object {
        fun fromWireValue(value: String?): OpenRouterDataCollectionPolicy = entries.firstOrNull { it.wireValue == value } ?: DENY
    }
}

data class OpenRouterRoutingConfiguration(
    val providerSort: OpenRouterProviderSort = OpenRouterProviderSort.THROUGHPUT,
    val allowFallbacks: Boolean = true,
    val requireParameters: Boolean = false,
    val dataCollectionPolicy: OpenRouterDataCollectionPolicy = OpenRouterDataCollectionPolicy.DENY,
    val zeroDataRetention: Boolean = false,
    val preferredProvider: String? = null,
)

fun OpenRouterRoutingConfiguration.enforcePinningInvariant(): OpenRouterRoutingConfiguration =
    if (!preferredProvider.isNullOrBlank() && allowFallbacks) {
        copy(allowFallbacks = false)
    } else {
        this
    }

data class OpenRouterModelEndpoint(
    val providerName: String,
    val providerSlug: String,
    val contextLength: Int,
    val promptPriceUsdPerMillion: Double,
    val completionPriceUsdPerMillion: Double,
    val quantization: String,
    val isOperational: Boolean,
    val uptime1d: Double?,
    val latency30m: Double?,
    val throughput30m: Double?,
    /** OpenRouter endpoint status (0 = online, negative = degraded/down); null when absent. */
    val status: Int? = null,
    val uptime30m: Double? = null,
    val maxCompletionTokens: Int? = null,
    val name: String? = null,
)
