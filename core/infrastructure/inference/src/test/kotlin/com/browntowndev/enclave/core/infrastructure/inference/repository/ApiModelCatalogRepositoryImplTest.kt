package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort
import com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort
import com.browntowndev.enclave.domain.model.config.ByokVaultCredentialMarker
import com.browntowndev.enclave.domain.model.config.MediaTask
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.media.ImageInputRequirement
import com.browntowndev.enclave.domain.model.media.OutputMediaKind
import com.browntowndev.enclave.domain.model.media.OutputMediaUrlPath
import com.browntowndev.enclave.domain.model.media.ReferenceImageField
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

    private fun repoWith(
        responseBody: String,
        statusCode: Int = 200,
        responseHeaders: Map<String, String> = emptyMap(),
    ): ApiModelCatalogRepositoryImpl {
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
                val builder =
                    Response
                        .Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(statusCode)
                        .message(if (statusCode in 200..299) "OK" else "Error")
                        .body(responseBody.toResponseBody("application/json".toMediaType()))
                responseHeaders.forEach { (k, v) -> builder.header(k, v) }
                builder.build()
            }
        return ApiModelCatalogRepositoryImpl(
            tokenPort = FakeProvidedInferenceTokenPort("test-id-token"),
            endpointsPort =
                FakeProvidedEndpointsPort(
                    byokDiscoveryUrl = "https://example.test/byokModelDiscovery",
                    falModelCatalogUrl = "https://example.test/providedFalModelCatalog",
                ),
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
    fun `fetchModels forwards baseUrl for a typed openai key`() =
        runTest {
            val repo = repoWith("""{"models":[{"id":"gpt-5","name":"GPT-5"}]}""")

            repo.fetchModels(
                ApiProvider.OPENAI,
                credential = "sk-typed",
                baseUrl = "https://proxy.example.test/v1",
            )

            val body = capturedBody.orEmpty()
            assertTrue(body.contains(""""apiKey":"sk-typed""""), body)
            assertTrue(body.contains(""""baseUrl":"https://proxy.example.test/v1""""), body)
            assertTrue(!body.contains("credentialId"), body)
        }

    @Test
    fun `fetchModels does not forward baseUrl for a vaulted credential`() =
        runTest {
            val repo = repoWith("""{"models":[{"id":"gpt-5","name":"GPT-5"}]}""")

            repo.fetchModels(
                ApiProvider.OPENAI,
                credential = ByokVaultCredentialMarker.aliasFor("cred-1"),
                baseUrl = "https://proxy.example.test/v1",
            )

            val body = capturedBody.orEmpty()
            assertTrue(body.contains(""""credentialId":"cred-1""""), body)
            assertTrue(!body.contains("baseUrl"), body)
        }

    @Test
    fun `fetchModels does not forward baseUrl for google typed key`() =
        runTest {
            val repo = repoWith("""{"models":[{"id":"gemini-test","name":"Gemini"}]}""")

            repo.fetchModels(
                ApiProvider.GOOGLE,
                credential = "goog-key",
                baseUrl = "https://proxy.example.test/v1beta",
            )

            val body = capturedBody.orEmpty()
            assertTrue(body.contains(""""apiKey":"goog-key""""), body)
            assertTrue(!body.contains("baseUrl"), body)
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
    fun `fetchModel parses fal descriptor from providedFalModelCatalog for vaulted credential`() =
        runTest {
            val payload =
                """
                {
                  "models": [
                    {
                      "id": "fal-ai/nano-banana/edit",
                      "name": "Nano Banana Edit",
                      "isImageGenerationCapable": true,
                      "isVideoGenerationCapable": false,
                      "isAudioGenerationCapable": false,
                      "tasks": ["EDIT_IMAGE"],
                      "inputSchema": {
                        "aspectRatioOptions": ["1:1", "16:9"],
                        "resolutionOptions": ["1K", "2K"],
                        "videoDurationSeconds": [],
                        "videoDurationTokens": [],
                        "numImagesRange": {"min": 1, "max": 4},
                        "imageInput": "REQUIRED",
                        "referenceImageField": {
                          "name": "image_urls",
                          "nestedUrlObject": false,
                          "isArray": true
                        }
                      },
                      "outputSchema": {
                        "mediaUrlPaths": [
                          {"segments": ["images", "*", "url"], "kind": "IMAGE", "priority": 0}
                        ]
                      }
                    }
                  ]
                }
                """.trimIndent()
            val repo = repoWith(payload)

            val model =
                repo.fetchModel(
                    provider = ApiProvider.FAL,
                    credential = ByokVaultCredentialMarker.aliasFor("fal-cred-1"),
                    modelId = "fal-ai/nano-banana/edit",
                )

            assertEquals("https://example.test/providedFalModelCatalog", capturedRequest?.url.toString())
            val body = capturedBody.orEmpty()
            assertTrue(body.contains(""""credentialId":"fal-cred-1""""), body)
            assertTrue(body.contains(""""modelId":"fal-ai/nano-banana/edit""""), body)
            assertTrue(!body.contains("apiKey"), body)
            assertEquals("fal-ai/nano-banana/edit", model?.id)
            assertEquals(true, model?.isImageGenerationCapable)
            assertEquals(setOf(MediaTask.EDIT_IMAGE), model?.tasks)
            assertEquals(ImageInputRequirement.REQUIRED, model?.inputSchema?.imageInput)
            assertEquals(
                ReferenceImageField(name = "image_urls", nestedUrlObject = false, isArray = true),
                model?.inputSchema?.referenceImageField,
            )
            assertEquals(1..4, model?.inputSchema?.numImagesRange)
            assertEquals(
                listOf(OutputMediaUrlPath(listOf("images", "*", "url"), OutputMediaKind.IMAGE, 0)),
                model?.outputSchema?.mediaUrlPaths,
            )
        }

    private val capturedBodies = mutableListOf<String>()

    private fun repoWithPages(pages: List<String>): ApiModelCatalogRepositoryImpl {
        var pageIndex = 0
        val interceptor =
            Interceptor { chain ->
                val request = chain.request()
                capturedBodies +=
                    request.body?.let { requestBody ->
                        val buffer = Buffer()
                        requestBody.writeTo(buffer)
                        buffer.readUtf8()
                    }.orEmpty()
                val body = pages[pageIndex.coerceAtMost(pages.lastIndex)]
                pageIndex++
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
        return ApiModelCatalogRepositoryImpl(
            tokenPort = FakeProvidedInferenceTokenPort("test-id-token"),
            endpointsPort =
                FakeProvidedEndpointsPort(falModelCatalogUrl = "https://example.test/providedFalModelCatalog"),
            okHttpClient = OkHttpClient.Builder().addInterceptor(interceptor).build(),
        )
    }

    private fun falPage(
        vararg ids: String,
        hasMore: Boolean,
        nextCursor: String? = null,
    ): String =
        buildString {
            append("{\"models\":[")
            ids.forEachIndexed { index, id ->
                if (index > 0) append(",")
                append("{\"id\":\"$id\",\"name\":\"$id\",\"isImageGenerationCapable\":true,\"tasks\":[\"TEXT_TO_IMAGE\"]}")
            }
            append("],\"hasMore\":$hasMore")
            if (nextCursor != null) append(",\"nextCursor\":\"$nextCursor\"")
            append("}")
        }

    @Test
    fun `fetchFalCatalogPage sends category, query, and status in one request without cursor pagination`() =
        runTest {
            capturedBodies.clear()
            val repo =
                repoWithPages(
                    listOf(
                        """{"models":[{"id":"fal-ai/a","name":"Model A","category":"text-to-image","status":"active","isImageGenerationCapable":true,"tasks":["TEXT_TO_IMAGE"]}],"hasMore":true,"nextCursor":"ignored-cursor"}""",
                    ),
                )

            val result =
                repo.fetchFalCatalogPage(
                    credential = "",
                    category = "text-to-image",
                    query = "flux",
                    status = "active",
                )

            assertEquals(1, capturedBodies.size)
            val body = capturedBodies[0]
            assertTrue(body.contains(""""category":"text-to-image""""), body)
            assertTrue(body.contains(""""query":"flux""""), body)
            assertTrue(body.contains(""""status":"active""""), body)
            assertTrue(!body.contains("cursor"), body)
            assertEquals(listOf("fal-ai/a"), result.models.map { it.id })
            assertEquals("text-to-image", result.models[0].category)
            assertEquals("active", result.models[0].status)
        }

    @Test
    fun `fetchModels on Fal never loops over nextCursor (ENC-1328)`() =
        runTest {
            capturedBodies.clear()
            val repo =
                repoWithPages(
                    listOf(
                        falPage("fal-ai/a", "fal-ai/b", hasMore = true, nextCursor = "cur-1"),
                        falPage("fal-ai/c", hasMore = false),
                    ),
                )

            val result = repo.fetchModels(ApiProvider.FAL, credential = "")

            assertEquals(listOf("fal-ai/a", "fal-ai/b"), result.models.map { it.id })
            assertEquals(1, capturedBodies.size)
            assertTrue(!capturedBodies[0].contains("cursor"), capturedBodies[0])
        }

    @Test
    fun `fetchFalCatalogPage surfaces Retry-After millis on HTTP 429 rate_limited`() =
        runTest {
            val repo =
                repoWith(
                    responseBody = """{"error":{"code":"rate_limited","message":"Rate limit exceeded"}}""",
                    statusCode = 429,
                    responseHeaders = mapOf("Retry-After" to "12"),
                )

            val thrown =
                runCatching {
                    repo.fetchFalCatalogPage(credential = "", category = "text-to-image")
                }.exceptionOrNull() as? com.browntowndev.enclave.application.port.repository.ApiModelCatalogException

            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.RATE_LIMITED,
                thrown?.errorCode,
            )
            assertEquals(12_000L, thrown?.retryAfterMs)
        }

    @Test
    fun `fetchModels sends blank fal credential with no credentialId or apiKey for server key path`() =
        runTest {
            val payload =
                """
                {
                  "models": [
                    {
                      "id": "fal-ai/flux-pro/kontext",
                      "name": "Kontext",
                      "isImageGenerationCapable": true,
                      "isVideoGenerationCapable": false,
                      "isAudioGenerationCapable": false,
                      "tasks": ["EDIT_IMAGE"],
                      "inputSchema": {
                        "aspectRatioOptions": ["1:1"],
                        "resolutionOptions": [],
                        "videoDurationSeconds": [],
                        "videoDurationTokens": [],
                        "imageInput": "REQUIRED",
                        "referenceImageField": {
                          "name": "image_url",
                          "nestedUrlObject": false,
                          "isArray": false
                        }
                      },
                      "outputSchema": { "mediaUrlPaths": [] }
                    }
                  ]
                }
                """.trimIndent()
            val repo = repoWith(payload)

            val result = repo.fetchModels(ApiProvider.FAL, credential = "")

            assertEquals("https://example.test/providedFalModelCatalog", capturedRequest?.url.toString())
            val body = capturedBody.orEmpty()
            assertTrue(!body.contains("credentialId"), body)
            assertTrue(!body.contains("apiKey"), body)
            assertEquals(listOf("fal-ai/flux-pro/kontext"), result.models.map { it.id })
        }

    @Test
    fun `fetchModel sends typed fal key as apiKey and propagates 502 schema failures`() =
        runTest {
            val repo =
                repoWith(
                    responseBody = """{"error":{"code":"upstream_error","message":"fal returned no usable OpenAPI schema"}}""",
                    statusCode = 502,
                )

            val thrown =
                runCatching {
                    repo.fetchModel(ApiProvider.FAL, credential = "fal-typed", modelId = "fal-ai/no-schema")
                }.exceptionOrNull()

            assertTrue(thrown is com.browntowndev.enclave.application.port.repository.ApiModelCatalogException)
            val error = thrown as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.UPSTREAM_SERVER_ERROR,
                error.errorCode,
            )
            assertTrue(error.message.contains("no usable OpenAPI schema"))
            val body = capturedBody.orEmpty()
            assertTrue(body.contains(""""apiKey":"fal-typed""""), body)
            assertTrue(!body.contains("credentialId"), body)
        }

    @Test
    fun `fetchModels rejects providers without model discovery`() =
        runTest {
            val repo = repoWith("""{"models":[]}""")

            val thrown =
                runCatching { repo.fetchModels(ApiProvider.PROVIDED, credential = "key") }.exceptionOrNull()
            assertTrue(thrown is com.browntowndev.enclave.application.port.repository.ApiModelCatalogException)
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER,
                (thrown as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException).errorCode,
            )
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

    @Test
    fun `fetchModels classifies fal 401 upstream_error as UPSTREAM_CLIENT_ERROR`() =
        runTest {
            val repo =
                repoWith(
                    responseBody = """{"error":{"code":"upstream_error","message":"Upstream provider error."}}""",
                    statusCode = 401,
                )
            val err =
                runCatching { repo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.UPSTREAM_CLIENT_ERROR,
                err.errorCode,
            )
            assertTrue(err.message.contains("upstream_error"))
        }

    @Test
    fun `fetchModels classifies chat 500 upstream_error as UPSTREAM_SERVER_ERROR`() =
        runTest {
            val repo =
                repoWith(
                    responseBody = """{"error":{"code":"upstream_error","message":"boom"}}""",
                    statusCode = 500,
                )
            val err =
                runCatching { repo.fetchModels(ApiProvider.OPENAI, credential = "sk") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.UPSTREAM_SERVER_ERROR,
                err.errorCode,
            )
        }

    @Test
    fun `fetchModels classifies blank error body 401 as UNAUTHENTICATED`() =
        runTest {
            val repo = repoWith(responseBody = "", statusCode = 401)
            val err =
                runCatching { repo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.UNAUTHENTICATED,
                err.errorCode,
            )
        }

    @Test
    fun `fetchModels classifies credential_not_found as INVALID_CREDENTIAL`() =
        runTest {
            val repo =
                repoWith(
                    responseBody = """{"error":{"code":"credential_not_found","message":"BYOK credential not found."}}""",
                    statusCode = 404,
                )
            val err =
                runCatching { repo.fetchModels(ApiProvider.FAL, credential = "vaulted:missing") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.INVALID_CREDENTIAL,
                err.errorCode,
            )
        }

    @Test
    fun `fetchModels classifies byok_key_rejected as INVALID_CREDENTIAL`() =
        runTest {
            val repo =
                repoWith(
                    responseBody = """{"error":{"code":"byok_key_rejected","message":"Key rejected."}}""",
                    statusCode = 401,
                )
            val err =
                runCatching { repo.fetchModels(ApiProvider.FAL, credential = "vaulted:bad") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.INVALID_CREDENTIAL,
                err.errorCode,
            )
        }

    @Test
    fun `fetchModels classifies malformed fal json as MALFORMED_RESPONSE`() =
        runTest {
            val repo = repoWith(responseBody = "not-json", statusCode = 200)
            val err =
                runCatching { repo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                err.errorCode,
            )
        }

    @Test
    fun `fetchModels classifies malformed chat json as MALFORMED_RESPONSE`() =
        runTest {
            val repo = repoWith(responseBody = "not-json", statusCode = 200)
            val err =
                runCatching { repo.fetchModels(ApiProvider.OPENAI, credential = "sk") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                err.errorCode,
            )
        }

    @Test
    fun `fetchModels classifies missing token as UNAUTHENTICATED`() =
        runTest {
            val repo =
                ApiModelCatalogRepositoryImpl(
                    tokenPort = com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort(token = null),
                    endpointsPort = com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort(),
                    okHttpClient = OkHttpClient(),
                )
            val err =
                runCatching { repo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.UNAUTHENTICATED,
                err.errorCode,
            )
        }

    @Test
    fun `fetchModels wraps IOException token acquisition failure as NETWORK_ERROR`() =
        runTest {
            val failure = java.io.IOException("offline")
            val throwingTokenPort =
                object : com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort {
                    override suspend fun idToken(): String? = throw failure
                }
            val repo =
                ApiModelCatalogRepositoryImpl(
                    tokenPort = throwingTokenPort,
                    endpointsPort = com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort(),
                    okHttpClient = OkHttpClient(),
                )
            val err =
                runCatching { repo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.NETWORK_ERROR,
                err.errorCode,
            )
            assertTrue(err.cause is java.io.IOException)
            assertEquals("offline", err.cause?.message)
        }

    @Test
    fun `fetchModels wraps unexpected token acquisition failure as UPSTREAM_ERROR`() =
        runTest {
            val failure = IllegalStateException("token refresh failed")
            val throwingTokenPort =
                object : com.browntowndev.enclave.application.port.inference.ProvidedInferenceTokenPort {
                    override suspend fun idToken(): String? = throw failure
                }
            val repo =
                ApiModelCatalogRepositoryImpl(
                    tokenPort = throwingTokenPort,
                    endpointsPort = com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort(),
                    okHttpClient = OkHttpClient(),
                )
            val err =
                runCatching { repo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.UPSTREAM_ERROR,
                err.errorCode,
            )
            assertTrue(err.cause is IllegalStateException)
            assertEquals("token refresh failed", err.cause?.message)
        }

    @Test
    fun `fetchModels classifies missing fal endpoint as CATALOG_NOT_CONFIGURED`() =
        runTest {
            val repo =
                ApiModelCatalogRepositoryImpl(
                    tokenPort = com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort(token = "id-token"),
                    endpointsPort =
                        com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort(
                            byokDiscoveryUrl = null,
                            falModelCatalogUrl = null,
                        ),
                    okHttpClient = OkHttpClient(),
                )
            val err =
                runCatching { repo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED,
                err.errorCode,
            )
        }

    @Test
    fun `fetchModels classifies missing chat endpoint as CATALOG_NOT_CONFIGURED`() =
        runTest {
            val repo =
                ApiModelCatalogRepositoryImpl(
                    tokenPort = com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort(token = "id-token"),
                    endpointsPort =
                        com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort(
                            byokDiscoveryUrl = null,
                            falModelCatalogUrl = null,
                        ),
                    okHttpClient = OkHttpClient(),
                )
            val err =
                runCatching { repo.fetchModels(ApiProvider.OPENAI, credential = "sk") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED,
                err.errorCode,
            )
        }

    @Test
    fun `fetchModels classifies null models array for fal as MALFORMED_RESPONSE`() =
        runTest {
            val repo = repoWith(responseBody = """{"models":null}""", statusCode = 200)
            val err =
                runCatching { repo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                err.errorCode,
            )
        }

    @Test
    fun `fetchModels classifies null models array for chat as MALFORMED_RESPONSE`() =
        runTest {
            val repo = repoWith(responseBody = """{"models":null}""", statusCode = 200)
            val err =
                runCatching { repo.fetchModels(ApiProvider.OPENAI, credential = "sk") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                err.errorCode,
            )
        }

    @Test
    fun `fetchModels wraps IOException as NETWORK_ERROR with cause`() =
        runTest {
            val ioCause = java.io.IOException("connection reset")
            val ioRepo =
                ApiModelCatalogRepositoryImpl(
                    tokenPort = com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort(token = "id-token"),
                    endpointsPort = com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort(),
                    okHttpClient = OkHttpClient.Builder().addInterceptor { throw ioCause }.build(),
                )
            val typed =
                runCatching { ioRepo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.NETWORK_ERROR,
                typed.errorCode,
            )
            assertTrue(typed.cause is java.io.IOException)
            assertEquals("connection reset", typed.cause?.message)
        }

    @Test
    fun `fetchModels preserves server unauthenticated error code`() =
        runTest {
            val repo =
                repoWith(
                    responseBody = """{"error":{"code":"unauthenticated","message":"Sign in required."}}""",
                    statusCode = 401,
                )
            val err =
                runCatching { repo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.UNAUTHENTICATED,
                err.errorCode,
            )
        }

    @Test
    fun `fetchModels preserves server catalog_not_configured error code`() =
        runTest {
            val repo =
                repoWith(
                    responseBody = """{"error":{"code":"catalog_not_configured","message":"Not configured."}}""",
                    statusCode = 503,
                )
            val err =
                runCatching { repo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED,
                err.errorCode,
            )
        }

    @Test
    fun `fetchModels rejects malformed endpoint URL as CATALOG_NOT_CONFIGURED`() =
        runTest {
            val badUrlRepo =
                ApiModelCatalogRepositoryImpl(
                    tokenPort = com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort(token = "id-token"),
                    endpointsPort =
                        com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort(
                            falModelCatalogUrl = "not-a-valid-url",
                        ),
                    okHttpClient = OkHttpClient(),
                )
            val urlErr =
                runCatching { badUrlRepo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED,
                urlErr.errorCode,
            )
        }
}
