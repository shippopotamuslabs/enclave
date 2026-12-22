package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class ExaSearchRequest(
    val query: String,
    val type: String = "auto",
    val num_results: Int = 10,
    val contents: ExaContentsConfig,
)

@Serializable
private data class ExaContentsConfig(
    val highlights: Boolean? = null,
    val text: ExaTextConfig? = null,
)

@Serializable
private data class ExaTextConfig(
    val verbosity: String = "compact",
    val maxCharacters: Int? = null,
)

@Serializable
private data class ExaSearchResponse(
    val results: List<ExaSearchResult> = emptyList(),
)

@Serializable
private data class ExaSearchResult(
    val title: String = "",
    val url: String = "",
    val highlights: List<String> = emptyList(),
    val score: Double = 0.0,
)

@Serializable
private data class ExaContentsRequest(
    val urls: List<String>,
    val text: ExaTextConfig? = null,
    val highlights: Boolean? = null,
)

@Serializable
private data class ExaContentsResponse(
    val results: List<ExaContentResult> = emptyList(),
)

@Serializable
private data class ExaContentResult(
    val url: String = "",
    val text: String = "",
)

@Singleton
open class ExaSearchRepository
    @Inject
    constructor(
        private val okHttpClient: OkHttpClient,
        private val apiKeyManager: ApiKeyManager,
    ) {
        companion object {
            private const val SEARCH_URL = "https://api.exa.ai/search"
            private const val CONTENTS_URL = "https://api.exa.ai/contents"
            private val JSON_MEDIA_TYPE = "application/json".toMediaType()
            private val json = Json { ignoreUnknownKeys = true }
        }

        open fun search(query: String): String =
            try {
                searchInternal(query)
            } catch (e: java.io.IOException) {
                throw UpstreamProviderException(e.message, e)
            }

        private fun searchInternal(query: String): String {
            val apiKey =
                apiKeyManager.get(ApiKeyManager.EXA_SEARCH_ALIAS)
                    ?: throw IllegalStateException("Exa API key is required when search is enabled and Exa is selected")

            val requestBody =
                Json
                    .encodeToString(
                        ExaSearchRequest(
                            query = query,
                            contents = ExaContentsConfig(highlights = true),
                        ),
                    ).toRequestBody(JSON_MEDIA_TYPE)

            val request =
                Request
                    .Builder()
                    .url(SEARCH_URL)
                    .addHeader("x-api-key", apiKey)
                    .post(requestBody)
                    .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw UpstreamProviderException("Exa search request failed with HTTP ${response.code}")
                }

                return mapSearchResponse(query, response.body.string())
            }
        }

        internal fun mapSearchResponse(
            query: String,
            body: String,
        ): String {
            val exaResponse = json.decodeFromString<ExaSearchResponse>(body)

            val mappedResults =
                exaResponse.results.map { result ->
                    SearchResult(
                        title = result.title,
                        url = result.url,
                        content = result.highlights.joinToString("\n...\n"),
                        score = result.score,
                    )
                }

            return Json.encodeToString(MappedSearchResponse(query, mappedResults))
        }

        open fun extract(urls: List<String>): String =
            try {
                extractInternal(urls)
            } catch (e: java.io.IOException) {
                throw UpstreamProviderException(e.message, e)
            }

        private fun extractInternal(urls: List<String>): String {
            val apiKey =
                apiKeyManager.get(ApiKeyManager.EXA_SEARCH_ALIAS)
                    ?: throw IllegalStateException("Exa API key is required when search is enabled and Exa is selected")

            val requestBody =
                Json
                    .encodeToString(
                        ExaContentsRequest(
                            urls = urls,
                            text = ExaTextConfig(verbosity = "full"),
                        ),
                    ).toRequestBody(JSON_MEDIA_TYPE)

            val request =
                Request
                    .Builder()
                    .url(CONTENTS_URL)
                    .addHeader("x-api-key", apiKey)
                    .post(requestBody)
                    .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw UpstreamProviderException("Exa contents request failed with HTTP ${response.code}")
                }

                return mapContentsResponse(response.body.string())
            }
        }

        internal fun mapContentsResponse(body: String): String {
            val exaResponse = json.decodeFromString<ExaContentsResponse>(body)

            val mappedResults =
                exaResponse.results.map { result ->
                    ExtractResult(
                        url = result.url,
                        raw_content = result.text,
                    )
                }

            return Json.encodeToString(MappedExtractResponse(mappedResults))
        }
    }
