package com.browntowndev.enclave.core.infrastructure.data.repository

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1165: Exa HTTP execution lives in the Provided functions; this
 * class is the pure response mapper, tested here directly.
 */
class ExaSearchRepositoryTest {
    private val repository = ExaSearchRepository()

    @Test
    fun `mapSearchResponse maps Exa response`() {
        val jsonResponse =
            """
            {
              "results": [
                {
                  "title": "Exa Title",
                  "url": "https://exa.ai",
                  "highlights": ["highlight 1", "highlight 2"],
                  "score": 0.95
                }
              ]
            }
            """.trimIndent()

        val result = repository.mapSearchResponse("test query", jsonResponse)

        assertTrue(result.contains("Exa Title"))
        assertTrue(result.contains("https://exa.ai"))
        assertTrue(result.contains("highlight 1"))
        assertTrue(result.contains("0.95"))
    }

    @Test
    fun `mapContentsResponse maps Exa contents response`() {
        val jsonResponse =
            """
            {
              "results": [
                {
                  "url": "https://exa.ai/page",
                  "text": "Full page content"
                }
              ]
            }
            """.trimIndent()

        val result = repository.mapContentsResponse(jsonResponse)

        assertTrue(result.contains("https://exa.ai/page"))
        assertTrue(result.contains("Full page content"))
    }
}
