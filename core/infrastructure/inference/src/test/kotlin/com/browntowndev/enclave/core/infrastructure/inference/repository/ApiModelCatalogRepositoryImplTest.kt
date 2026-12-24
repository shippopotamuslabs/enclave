package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.inference.ApiProvider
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

/**
 * ENC-1035: BYOK discovery returns the proxy's live provider catalog
 * verbatim — independent of the Provided roster contents (ENC-1042). The
 * OpenRouter case pins it: eight live rows come back, including one
 * (`acme/special-model`) that exists in no Provided list.
 */
class ApiModelCatalogRepositoryImplTest {
    private var capturedRequest: Request? = null
    private var capturedBody: String? = null

    private fun repoWith(responseBody: String): ApiModelCatalogRepositoryImpl {
        val interceptor =
            Interceptor { chain ->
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
                    .code(200)
                    .message("OK")
                    .body(responseBody.toResponseBody("application/json".toMediaType()))
                    .build()
            }
        return ApiModelCatalogRepositoryImpl(
            tokenPort = FakeProvidedInferenceTokenPort("test-id-token"),
            endpointsPort = FakeProvidedEndpointsPort(byokDiscoveryUrl = "https://example.test/byokModelDiscovery"),
            loggingPort = FakeLoggingPort(),
            okHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
        )
    }

    @Test
    fun `fetchModels returns the full live OpenRouter catalog for a vaulted credential`() =
        runTest {
            val liveIds =
                listOf(
                    "openai/gpt-5",
                    "google/gemini-3-flash-preview",
                    "anthropic/claude-sonnet-4.5",
                    "deepseek/deepseek-chat-v3.1",
                    "x-ai/grok-4.20",
                    "google/gemini-3.1-pro-preview",
                    "acme/special-model",
                    "mistralai/mistral-large",
                )
            val payload =
                buildString {
                    append("{\"models\":[")
                    liveIds.forEachIndexed { index, id ->
                        if (index > 0) append(",")
                        append("{\"id\":\"$id\",\"name\":\"Name $id\",\"isMultimodal\":true}")
                    }
                    append("]}")
                }
            val repo = repoWith(payload)

            val catalog =
                repo.fetchModels(
                    ApiProvider.OPENROUTER,
                    credential = ByokVaultCredentialMarker.aliasFor("cred-1"),
                )

            assertEquals(liveIds.sorted(), catalog.models.map { it.id })
            assertEquals("https://example.test/byokModelDiscovery", capturedRequest?.url.toString())
            assertEquals("Bearer test-id-token", capturedRequest?.header("Authorization"))
            val body = capturedBody.orEmpty()
            assertTrue(body.contains(""""credentialId":"cred-1""""), body)
            assertTrue(body.contains(""""provider":"openrouter""""), body)
            assertTrue(!body.contains("apiKey"), body)
        }

    @Test
    fun `fetchModels sends a typed key as apiKey with no credentialId`() =
        runTest {
            val repo =
                repoWith(
                    """{"models":[{"id":"gpt-5","name":"GPT-5"},{"id":"gpt-5-mini","name":"GPT-5 Mini"}]}""",
                )

            val catalog = repo.fetchModels(ApiProvider.OPENAI, credential = "sk-typed")

            assertEquals(listOf("gpt-5", "gpt-5-mini"), catalog.models.map { it.id })
            val body = capturedBody.orEmpty()
            assertTrue(body.contains(""""apiKey":"sk-typed""""), body)
            assertTrue(body.contains(""""provider":"openai""""), body)
            assertTrue(!body.contains("credentialId"), body)
        }

    @Test
    fun `fetchModels marks google tts row non-chat`() =
        runTest {
            val repo =
                repoWith(
                    """{"models":[{"id":"gemini-3.1-flash-tts-preview","name":"TTS"},{"id":"gemini-3-flash-preview","name":"Chat"}]}""",
                )

            val catalog = repo.fetchModels(ApiProvider.GOOGLE, credential = "goog-key")
            val ttsRow = catalog.models.single { it.id == "gemini-3.1-flash-tts-preview" }
            val chatRow = catalog.models.single { it.id == "gemini-3-flash-preview" }

            assertTrue(!ttsRow.isChatCapable)
            assertTrue(chatRow.isChatCapable)
        }

    @Test
    fun `fetchModels serves no fal rows and makes no request`() =
        runTest {
            // ENC-950: fal is discovery-only (manual model-ID entry);
            // the empty result is local, with no proxy call.
            val repo = repoWith("""{"models":[]}""")

            val catalog = repo.fetchModels(ApiProvider.FAL, credential = "key")

            assertTrue(catalog.models.isEmpty())
            assertNull(capturedRequest)
            assertNull(repo.fetchModel(ApiProvider.FAL, "key", "fal-ai/flux-pro/kontext"))
            assertNull(capturedRequest)
        }

    @Test
    fun `fetchModels rejects providers without model discovery`() =
        runTest {
            val repo = repoWith("""{"models":[]}""")

            val thrown =
                runCatching { repo.fetchModels(ApiProvider.PROVIDED, credential = "key") }.exceptionOrNull()
            assertTrue(thrown is IllegalArgumentException)
        }

    @Test
    fun `fetchModel resolves live rows and returns null for unknown ids`() =
        runTest {
            val repo =
                repoWith(
                    """{"models":[{"id":"grok-4.20","name":"Grok 4.20"}]}""",
                )

            assertEquals("grok-4.20", repo.fetchModel(ApiProvider.XAI, "key", "grok-4.20")?.id)
            assertNull(repo.fetchModel(ApiProvider.XAI, "key", "no-such-model"))
        }
}
