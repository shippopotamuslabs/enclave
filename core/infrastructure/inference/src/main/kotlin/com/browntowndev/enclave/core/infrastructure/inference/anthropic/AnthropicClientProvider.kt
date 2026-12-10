package com.browntowndev.enclave.core.infrastructure.inference.anthropic

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.browntowndev.enclave.core.infrastructure.inference.ApiClientCache
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AnthropicClientProvider
    @Inject
    constructor() {
        private val clientCache = ApiClientCache(onEvicted = AnthropicClient::close)

        fun getClient(
            apiKey: String,
            baseUrl: String?,
            headers: Map<String, String> = emptyMap(),
        ): AnthropicClient {
            val normalizedBaseUrl = AnthropicSdkBaseUrl.normalize(baseUrl)
            val normalizedHeaders =
                headers
                    .filterValues { it.isNotBlank() }
                    .toSortedMap()
                    .entries
                    .joinToString(separator = "|") { (name, value) -> "$name=$value" }
            val key = "${apiKey.sha256Hex()}_${normalizedBaseUrl}_$normalizedHeaders"

            return clientCache.getOrCreate(key) {
                val builder =
                    AnthropicOkHttpClient
                        .builder()
                        .apiKey(apiKey)
                if (!normalizedBaseUrl.isNullOrBlank()) {
                    builder.baseUrl(normalizedBaseUrl)
                }
                headers
                    .filterValues { it.isNotBlank() }
                    .forEach { (name, value) ->
                        builder.putHeader(name, value)
                    }
                builder.build()
            }
        }

        private fun String.sha256Hex(): String {
            val digest = MessageDigest.getInstance("SHA-256")
            return digest.digest(toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        }
    }
