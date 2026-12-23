package com.browntowndev.enclave.core.infrastructure.data.repository

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class ExaSearchResponseBody(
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
private data class ExaContentsResponseBody(
    val results: List<ExaContentResult> = emptyList(),
)

@Serializable
private data class ExaContentResult(
    val url: String = "",
    val text: String = "",
)

/**
 * Pure mapper for Exa search/contents response bodies (ENC-1165). The
 * HTTP calls live in [ProvidedSearchRepository] (the `providedExaSearch`
 * / `providedExaContents` functions branch BYOK-vault vs Provided
 * server-side); this class only reshapes their JSON into the shared
 * mapped tool-result shape.
 */
@Singleton
open class ExaSearchRepository
    @Inject
    constructor() {
        internal open fun mapSearchResponse(
            query: String,
            body: String,
        ): String {
            val exaResponse = json.decodeFromString<ExaSearchResponseBody>(body)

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

        internal open fun mapContentsResponse(body: String): String {
            val exaResponse = json.decodeFromString<ExaContentsResponseBody>(body)

            val mappedResults =
                exaResponse.results.map { result ->
                    ExtractResult(
                        url = result.url,
                        raw_content = result.text,
                    )
                }

            return Json.encodeToString(MappedExtractResponse(mappedResults))
        }

        private companion object {
            val json = Json { ignoreUnknownKeys = true }
        }
    }
