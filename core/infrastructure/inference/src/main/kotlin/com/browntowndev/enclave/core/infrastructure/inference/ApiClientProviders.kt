package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.GoogleApiConstants
import com.browntowndev.enclave.domain.util.sha256Hex
import com.google.genai.Client
import com.google.genai.types.HttpOptions
import com.openai.client.OpenAIClient
import com.openai.client.okhttp.OpenAIOkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

interface OpenAiClientProviderPort {
    fun getClient(
        apiKey: String,
        baseUrl: String?,
        organizationId: String? = null,
        projectId: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): OpenAIClient
}

interface GoogleGenAiClientProviderPort {
    fun getClient(
        apiKey: String,
        baseUrl: String?,
        headers: Map<String, String> = emptyMap(),
        apiVersion: String = GEMINI_API_VERSION,
    ): Client

    companion object {
        const val GEMINI_API_VERSION = GoogleApiConstants.DEFAULT_API_VERSION
    }
}

@Singleton
class OpenAiInferenceClientProvider
    @Inject
    constructor() : OpenAiClientProviderPort {
        // An in-flight request can still hold an evicted client.
        private val clientCache = ApiClientCache<OpenAIClient>()

        override fun getClient(
            apiKey: String,
            baseUrl: String?,
            organizationId: String?,
            projectId: String?,
            headers: Map<String, String>,
        ): OpenAIClient {
            val normalizedHeaders = headers.normalizedHeaderCacheKey()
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
                    .forEach { (name, value) -> builder.putHeader(name, value) }
                builder.build()
            }
        }
    }

@Singleton
class GoogleGenAiInferenceClientProvider
    @Inject
    constructor() : GoogleGenAiClientProviderPort {
        private val clientCache = ApiClientCache<Client>()

        override fun getClient(
            apiKey: String,
            baseUrl: String?,
            headers: Map<String, String>,
            apiVersion: String,
        ): Client {
            val normalizedHeaders = headers.normalizedHeaderCacheKey()
            val key = "${apiKey.sha256Hex()}_${baseUrl}_${apiVersion}_$normalizedHeaders"

            return clientCache.getOrCreate(key) {
                val httpOptions =
                    HttpOptions
                        .builder()
                        .apiVersion(apiVersion)
                        .headers(headers.filterValues { it.isNotBlank() })
                        .apply {
                            if (!baseUrl.isNullOrBlank()) {
                                baseUrl(baseUrl)
                            }
                        }.build()

                Client
                    .builder()
                    .apiKey(apiKey)
                    .httpOptions(httpOptions)
                    .build()
            }
        }
    }

private fun Map<String, String>.normalizedHeaderCacheKey(): String =
    filterValues { it.isNotBlank() }
        .toSortedMap()
        .entries
        .joinToString(separator = "|") { (name, value) -> "$name=$value" }
