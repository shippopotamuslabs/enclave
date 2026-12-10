package com.browntowndev.enclave.core.infrastructure.inference.openai

import com.openai.client.OpenAIClient
import com.openai.client.okhttp.OpenAIOkHttpClient
import com.browntowndev.enclave.core.infrastructure.inference.ApiClientCache
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
open class OpenAiClientProvider
    @Inject
    constructor() {
        private val clientCache = ApiClientCache(onEvicted = OpenAIClient::close)

        open fun getClient(
            apiKey: String,
            baseUrl: String?,
            organizationId: String? = null,
            projectId: String? = null,
            headers: Map<String, String> = emptyMap(),
        ): OpenAIClient {
            val normalizedHeaders =
                headers
                    .filterValues { it.isNotBlank() }
                    .toSortedMap()
                    .entries
                    .joinToString(separator = "|") { (name, value) -> "$name=$value" }
            val key = "${apiKey.sha256Hex()}_${baseUrl}_${organizationId}_${projectId}_$normalizedHeaders"

            return clientCache.getOrCreate(key) {
                val builder =
                    OpenAIOkHttpClient
                        .builder()
                        .apiKey(apiKey)
                        .apply {
                            if (!baseUrl.isNullOrBlank()) {
                                baseUrl(baseUrl)
                            }
                            if (!organizationId.isNullOrBlank()) {
                                organization(organizationId)
                            }
                            if (!projectId.isNullOrBlank()) {
                                project(projectId)
                            }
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
            return digest.digest(this.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        }
    }
