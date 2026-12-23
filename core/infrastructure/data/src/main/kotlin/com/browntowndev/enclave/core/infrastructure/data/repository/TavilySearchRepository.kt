package com.browntowndev.enclave.core.infrastructure.data.repository

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class TavilySearchResponseBody(
    val results: List<SearchResult> = emptyList(),
)

@Serializable
private data class TavilyExtractResponseBody(
    val results: List<ExtractResult> = emptyList(),
)

/**
 * Pure mapper for Tavily search/extract response bodies (ENC-1165). The
 * HTTP calls live in [ProvidedSearchRepository] (the `providedWebSearch`
 * / `providedWebExtract` functions branch BYOK-vault vs Provided
 * server-side); this class only reshapes their JSON into the shared
 * mapped tool-result shape.
 */
@Singleton
open class TavilySearchRepository
    @Inject
    constructor() {
        internal open fun mapResponse(
            query: String,
            body: String,
        ): String {
            val response = json.decodeFromString<TavilySearchResponseBody>(body)
            return Json.encodeToString(MappedSearchResponse(query, response.results))
        }

        internal open fun mapExtractResponse(body: String): String {
            val response = json.decodeFromString<TavilyExtractResponseBody>(body)
            return Json.encodeToString(MappedExtractResponse(response.results))
        }

        private companion object {
            val json = Json { ignoreUnknownKeys = true }
        }
    }
