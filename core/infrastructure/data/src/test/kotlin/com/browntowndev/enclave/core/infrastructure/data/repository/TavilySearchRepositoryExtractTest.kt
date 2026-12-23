package com.browntowndev.enclave.core.infrastructure.data.repository

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1165: Tavily extract HTTP execution lives in the Provided
 * functions; this class is the pure response mapper, tested here directly.
 */
class TavilySearchRepositoryExtractTest {
    private val repository = TavilySearchRepository()

    @Test
    fun `mapExtractResponse normalizes extract payload`() {
        val body =
            """
            {
              "results": [
                {"url":"https://developer.android.com","raw_content":"# Title\nContent"}
              ]
            }
            """.trimIndent()

        val mapped = repository.mapExtractResponse(body)

        assertTrue(mapped.contains("https://developer.android.com"), "Mapped response should contain the URL")
        assertTrue(mapped.contains("raw_content"), "Mapped response should contain raw_content")
        assertTrue(mapped.contains("# Title"), "Mapped response should contain the raw content text")
    }
}
