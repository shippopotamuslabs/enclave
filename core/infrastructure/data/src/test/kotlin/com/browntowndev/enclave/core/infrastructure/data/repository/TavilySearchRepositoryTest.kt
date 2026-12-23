package com.browntowndev.enclave.core.infrastructure.data.repository

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1165: Tavily HTTP execution lives in the Provided functions; this
 * class is the pure response mapper, tested here directly.
 */
class TavilySearchRepositoryTest {
    private val repository = TavilySearchRepository()

    @Test
    fun `mapResponse normalizes Tavily payload`() {
        val mapped =
            repository.mapResponse(
                query = "android 17 local network",
                body =
                    """
                    {
                      "results": [
                        {"title":"Android 17","url":"https://developer.android.com","content":"Permission change","score":0.8},
                        {"title":"Issue tracker","url":"https://issuetracker.google.com","content":"Regression","score":0.6}
                      ]
                    }
                    """.trimIndent(),
            )

        assertTrue(mapped.contains("\"query\":\"android 17 local network\""))
        assertTrue(mapped.contains("\"title\":\"Android 17\""))
        assertTrue(mapped.contains("\"title\":\"Issue tracker\""))
    }
}
