package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * ENC-1043: the live catalog client POSTs to `providedLiveCatalog`
 * with the ID token and maps `{models}` rows onto roster rows.
 * Failures keep the prior catalog and never throw.
 */
class LiveProvidedCatalogRepositoryImplTest {
    private val token = "test-" + "id-token"
    private var capturedRequest: Request? = null
    private var capturedBody: String? = null
    private val requestCount = AtomicInteger(0)

    private fun repoWith(
        status: Int = 200,
        responseBody: String,
        token: String? = "test-id-token",
        liveCatalogUrl: String? = "https://example.test/providedLiveCatalog",
    ): LiveProvidedCatalogRepositoryImpl {
        val endpoints = FakeProvidedEndpointsPort()
        endpoints.liveCatalogUrl = liveCatalogUrl
        val interceptor =
            Interceptor { chain ->
                requestCount.incrementAndGet()
                val request = chain.request()
                capturedRequest = request
                capturedBody =
                    request.body?.let { requestBody ->
                        val buffer = Buffer()
                        requestBody.writeTo(buffer)
                        buffer.readUtf8()
                    }
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(status)
                    .message("response")
                    .body(responseBody.toResponseBody("application/json".toMediaType()))
                    .build()
            }
        return LiveProvidedCatalogRepositoryImpl(
            tokenPort = FakeProvidedInferenceTokenPort(token),
            endpointsPort = endpoints,
            loggingPort = FakeLoggingPort(),
            okHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
        )
    }

    @Test
    fun `refresh maps live rows with defaults for absent fields`() =
        runTest {
            val repo =
                repoWith(
                    responseBody =
                        """{"models":[
                        {"id":"openai/gpt-5","name":"OpenAI: GPT-5","isMultimodal":true,"contextWindowTokens":400000,"promptUsdPerMillion":1.25,"completionUsdPerMillion":10.0},
                        {"id":"acme/special-model"}
                        ]}""",
                )

            repo.refresh()

            val catalog = repo.catalog.value
            assertEquals(listOf("openai/gpt-5", "acme/special-model"), catalog.map { it.modelId })
            val gpt5 = catalog.first()
            assertEquals("OpenAI: GPT-5", gpt5.displayName)
            assertTrue(gpt5.isMultimodal)
            assertEquals(400000, gpt5.contextLength)
            assertEquals(1.25, gpt5.promptUsdPerMillion)
            assertEquals(10.0, gpt5.completionUsdPerMillion)
            // The endpoint sends no reasoning flag today.
            assertTrue(!gpt5.supportsReasoning)
            val special = catalog.last()
            assertEquals("acme/special-model", special.displayName)
            assertTrue(!special.isMultimodal)
            assertEquals(0, special.contextLength)
            assertEquals(0.0, special.promptUsdPerMillion)
            assertEquals(0.0, special.completionUsdPerMillion)
            assertEquals("https://example.test/providedLiveCatalog", capturedRequest?.url.toString())
            assertEquals("Bearer $token", capturedRequest?.header("Authorization"))
            assertEquals("POST", capturedRequest?.method)
            assertEquals("{}", capturedBody)
        }

    @Test
    fun `refresh skips malformed rows and dedupes by id`() =
        runTest {
            val repo =
                repoWith(
                    responseBody =
                        """{"models":[{"name":"no id"},{"id":"  "},{"id":"a/one"},{"id":"a/one","name":"dup"}]}""",
                )

            repo.refresh()

            assertEquals(listOf("a/one"), repo.catalog.value.map { it.modelId })
        }

    @Test
    fun `refresh keeps prior catalog on http errors`() =
        runTest {
            val good = repoWith(responseBody = """{"models":[{"id":"openai/gpt-5"}]}""")
            good.refresh()
            val prior = good.catalog.value

            listOf(401, 403, 500).forEach { status ->
                val repo =
                    repoWith(status = status, responseBody = """{"error":{"code":"x","message":"no"}}""")
                repo.refresh()
                assertEquals(emptyList<com.browntowndev.enclave.domain.model.config.ProvidedRosterModel>(), repo.catalog.value)
            }
            assertEquals(listOf("openai/gpt-5"), prior.map { it.modelId })
        }

    @Test
    fun `refresh keeps prior catalog on malformed payload`() =
        runTest {
            listOf("not json", """{"models":[]}""", """{"unexpected":true}""").forEach { body ->
                val repo = repoWith(responseBody = body)
                repo.refresh()
                assertTrue(repo.catalog.value.isEmpty(), body)
            }
        }

    @Test
    fun `refresh makes no request when signed out or endpoint missing`() =
        runTest {
            val signedOut = repoWith(token = null, responseBody = """{"models":[{"id":"a/one"}]}""")
            signedOut.refresh()
            assertTrue(signedOut.catalog.value.isEmpty())
            assertNull(capturedRequest)

            val noEndpoint =
                repoWith(liveCatalogUrl = null, responseBody = """{"models":[{"id":"a/one"}]}""")
            noEndpoint.refresh()
            assertTrue(noEndpoint.catalog.value.isEmpty())
            assertNull(capturedRequest)
        }

    @Test
    fun `concurrent refreshes share one in-flight call`() =
        runTest {
            val repo = repoWith(responseBody = """{"models":[{"id":"openai/gpt-5"}]}""")

            awaitAll(async { repo.refresh() }, async { repo.refresh() }, async { repo.refresh() })

            assertEquals(1, requestCount.get())
            assertEquals(listOf("openai/gpt-5"), repo.catalog.value.map { it.modelId })
        }
}
