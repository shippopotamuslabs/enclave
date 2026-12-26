package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.core.testing.FakeLoggingPort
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
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(statusCode)
                    .message(if (statusCode in 200..299) "OK" else "Error")
                    .body(responseBody.toResponseBody("application/json".toMediaType()))
                    .build()
            }
        return ApiModelCatalogRepositoryImpl(
            tokenPort = FakeProvidedInferenceTokenPort("test-id-token"),
            endpointsPort =
                FakeProvidedEndpointsPort(
                    byokDiscoveryUrl = "https://example.test/byokModelDiscovery",
                    falModelCatalogUrl = "https://example.test/providedFalModelCatalog",
                ),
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
            assertEquals("upstream_error", (thrown as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException).code)
            assertTrue(thrown.message.contains("no usable OpenAPI schema"))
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
    fun `fetchModels throws ApiModelCatalogException for non-2xx fal and chat responses and malformed json`() =
        runTest {
            val fal401 =
                repoWith(
                    responseBody = """{"error":{"code":"upstream_error","message":"Upstream provider error."}}""",
                    statusCode = 401,
                )
            val falError = runCatching { fal401.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
            assertTrue(falError is com.browntowndev.enclave.application.port.repository.ApiModelCatalogException)
            assertEquals(
                "upstream_error",
                (falError as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException).code,
            )

            val chat500 =
                repoWith(
                    responseBody = """{"error":{"code":"upstream_error","message":"boom"}}""",
                    statusCode = 500,
                )
            val chatError = runCatching { chat500.fetchModels(ApiProvider.OPENAI, credential = "sk") }.exceptionOrNull()
            assertTrue(chatError is com.browntowndev.enclave.application.port.repository.ApiModelCatalogException)

            val badFalJson = repoWith(responseBody = "not-json", statusCode = 200)
            val falParseError = runCatching { badFalJson.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
            assertEquals(
                "malformed_response",
                (falParseError as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException).code,
            )

            val badChatJson = repoWith(responseBody = "not-json", statusCode = 200)
            val chatParseError = runCatching { badChatJson.fetchModels(ApiProvider.OPENAI, credential = "sk") }.exceptionOrNull()
            assertEquals(
                "malformed_response",
                (chatParseError as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException).code,
            )
        }

    @Test
    fun `fetchModels throws ApiModelCatalogException when token or endpoint is missing`() =
        runTest {
            val noTokenRepo =
                ApiModelCatalogRepositoryImpl(
                    tokenPort = com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort(token = null),
                    endpointsPort = com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort(),
                    loggingPort = com.browntowndev.enclave.core.testing.FakeLoggingPort(),
                    okHttpClient = OkHttpClient(),
                )
            val tokenError = runCatching { noTokenRepo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
            assertEquals(
                "unauthenticated",
                (tokenError as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException).code,
            )

            val noEndpointRepo =
                ApiModelCatalogRepositoryImpl(
                    tokenPort = com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort(token = "id-token"),
                    endpointsPort =
                        com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort(
                            byokDiscoveryUrl = null,
                            falModelCatalogUrl = null,
                        ),
                    loggingPort = com.browntowndev.enclave.core.testing.FakeLoggingPort(),
                    okHttpClient = OkHttpClient(),
                )
            val falEndpointError =
                runCatching { noEndpointRepo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
            assertEquals(
                "catalog_not_configured",
                (falEndpointError as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException).code,
            )
            val chatEndpointError =
                runCatching { noEndpointRepo.fetchModels(ApiProvider.OPENAI, credential = "sk") }.exceptionOrNull()
            assertEquals(
                "catalog_not_configured",
                (chatEndpointError as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException).code,
            )
        }

    @Test
    fun `fetchModels throws malformed_response for null models array and network_error for IOException`() =
        runTest {
            val nullModelsFal = repoWith(responseBody = """{"models":null}""", statusCode = 200)
            val falNullError = runCatching { nullModelsFal.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                (falNullError as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException).errorCode,
            )

            val nullModelsChat = repoWith(responseBody = """{"models":null}""", statusCode = 200)
            val chatNullError = runCatching { nullModelsChat.fetchModels(ApiProvider.OPENAI, credential = "sk") }.exceptionOrNull()
            assertEquals(
                com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
                (chatNullError as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException).errorCode,
            )

            val ioCause = java.io.IOException("connection reset")
            val ioRepo =
                ApiModelCatalogRepositoryImpl(
                    tokenPort = com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort(token = "id-token"),
                    endpointsPort = com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort(),
                    loggingPort = com.browntowndev.enclave.core.testing.FakeLoggingPort(),
                    okHttpClient = OkHttpClient.Builder().addInterceptor { throw ioCause }.build(),
                )
            val networkError = runCatching { ioRepo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
            val typed = networkError as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.NETWORK_ERROR, typed.errorCode)
            assertTrue(typed.cause is java.io.IOException)
            assertEquals("connection reset", typed.cause?.message)
        }

    @Test
    fun `fetchModels preserves server error codes and rejects malformed endpoint URLs`() =
        runTest {
            val unauthRepo =
                repoWith(
                    responseBody = """{"error":{"code":"unauthenticated","message":"Sign in required."}}""",
                    statusCode = 401,
                )
            val unauthErr =
                runCatching { unauthRepo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.UNAUTHENTICATED, unauthErr.errorCode)

            val notConfiguredRepo =
                repoWith(
                    responseBody = """{"error":{"code":"catalog_not_configured","message":"Not configured."}}""",
                    statusCode = 503,
                )
            val cfgErr =
                runCatching { notConfiguredRepo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED, cfgErr.errorCode)

            val badUrlRepo =
                ApiModelCatalogRepositoryImpl(
                    tokenPort = com.browntowndev.enclave.core.testing.FakeProvidedInferenceTokenPort(token = "id-token"),
                    endpointsPort =
                        com.browntowndev.enclave.core.testing.FakeProvidedEndpointsPort(
                            falModelCatalogUrl = "not-a-valid-url",
                        ),
                    loggingPort = com.browntowndev.enclave.core.testing.FakeLoggingPort(),
                    okHttpClient = OkHttpClient(),
                )
            val urlErr =
                runCatching { badUrlRepo.fetchModels(ApiProvider.FAL, credential = "") }.exceptionOrNull()
                    as com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
            assertEquals(com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED, urlErr.errorCode)
        }
}
