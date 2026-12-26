package com.browntowndev.enclave.application.usecase.byok

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogResult
import com.browntowndev.enclave.application.port.repository.resolveCatalogCredential
import com.browntowndev.enclave.core.testing.FakeApiModelCatalogPort
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.DiscoveredApiModel

class FetchApiProviderModelsUseCaseTest {
    private val apiModelCatalog = FakeApiModelCatalogPort()
    private val useCase =
        FetchApiProviderModelsUseCaseImpl(
            apiModelCatalog = apiModelCatalog,
        )

    @Test
    fun `uses in-memory api key when present`() =
        runTest {
            apiModelCatalog.modelsResult =
                ApiModelCatalogResult(listOf(DiscoveredApiModel(id = "gpt-5")))

            val catalog =
                useCase(
                    provider = ApiProvider.OPENAI,
                    currentApiKey = "live-key",
                    credentialAlias = "saved-alias",
                    baseUrl = null,
                )

            assertEquals(listOf(DiscoveredApiModel(id = "gpt-5")), catalog.models)
            assertEquals(
                listOf(FakeApiModelCatalogPort.FetchModelsCall(ApiProvider.OPENAI, "live-key", null)),
                apiModelCatalog.fetchModelsCalls,
            )
        }

    @Test
    fun `legacy non-vault alias resolves to blank instead of reading device key store`() {
        assertEquals(
            "",
            resolveCatalogCredential(
                currentApiKey = "",
                credentialAlias = "media-1234",
            ),
        )
    }

    @Test
    fun `fal discovery forwards blank credential for legacy non-vault alias`() =
        runTest {
            apiModelCatalog.modelsResult =
                ApiModelCatalogResult(listOf(DiscoveredApiModel(id = "fal-ai/flux/dev")))

            val catalog =
                useCase(
                    provider = ApiProvider.FAL,
                    currentApiKey = "",
                    credentialAlias = "media-1234",
                    baseUrl = null,
                )

            assertEquals(listOf(DiscoveredApiModel(id = "fal-ai/flux/dev")), catalog.models)
            assertEquals(
                listOf(FakeApiModelCatalogPort.FetchModelsCall(provider = ApiProvider.FAL, credential = "", baseUrl = null)),
                apiModelCatalog.fetchModelsCalls,
            )
        }

    @Test
    fun `malformed vaulted alias throws instead of falling back to blank`() {
        assertFailsWith<com.browntowndev.enclave.application.port.repository.ApiModelCatalogException> {
            resolveCatalogCredential(currentApiKey = "", credentialAlias = "vaulted:")
        }
        assertFailsWith<com.browntowndev.enclave.application.port.repository.ApiModelCatalogException> {
            resolveCatalogCredential(currentApiKey = "", credentialAlias = "vaulted:   ")
        }
        assertEquals(
            "vaulted:cred-1",
            resolveCatalogCredential(currentApiKey = "", credentialAlias = " vaulted:cred-1 "),
        )
    }

    @Test
    fun `non-fal model detail rejects legacy non-vault alias without calling catalog`() =
        runTest {
            val detailUseCase = FetchApiProviderModelDetailUseCaseImpl(apiModelCatalog = apiModelCatalog)

            assertFailsWith<IllegalArgumentException> {
                detailUseCase(
                    provider = ApiProvider.OPENAI,
                    modelId = "gpt-5",
                    currentApiKey = "",
                    credentialAlias = "legacy-alias",
                    baseUrl = null,
                )
            }
            assertEquals(emptyList(), apiModelCatalog.fetchModelCalls)
        }

    @Test
    fun `fal model detail forwards blank credential for legacy non-vault alias`() =
        runTest {
            val detailUseCase = FetchApiProviderModelDetailUseCaseImpl(apiModelCatalog = apiModelCatalog)
            apiModelCatalog.modelResult = DiscoveredApiModel(id = "fal-ai/flux/dev")

            val model =
                detailUseCase(
                    provider = ApiProvider.FAL,
                    modelId = "fal-ai/flux/dev",
                    currentApiKey = "",
                    credentialAlias = "media-1234",
                    baseUrl = null,
                )

            assertEquals("fal-ai/flux/dev", model?.id)
            assertEquals("", apiModelCatalog.fetchModelCalls.single().credential)
        }

    @Test
    fun `supports openrouter discovery with default base url`() =
        runTest {
            apiModelCatalog.modelsResult =
                ApiModelCatalogResult(listOf(DiscoveredApiModel(id = "openai/gpt-5.2")))

            val catalog =
                useCase(
                    provider = ApiProvider.OPENROUTER,
                    currentApiKey = "router-key",
                    credentialAlias = "router-alias",
                    baseUrl = "https://openrouter.ai/api/v1",
                )

            assertEquals(listOf(DiscoveredApiModel(id = "openai/gpt-5.2")), catalog.models)
            assertEquals(
                listOf(
                    FakeApiModelCatalogPort.FetchModelsCall(
                        ApiProvider.OPENROUTER,
                        "router-key",
                        "https://openrouter.ai/api/v1",
                    ),
                ),
                apiModelCatalog.fetchModelsCalls,
            )
        }

    @Test
    fun `supports anthropic discovery with default base url`() =
        runTest {
            apiModelCatalog.modelsResult =
                ApiModelCatalogResult(listOf(DiscoveredApiModel(id = "claude-sonnet-4-20250514")))

            val catalog =
                useCase(
                    provider = ApiProvider.ANTHROPIC,
                    currentApiKey = "anthropic-key",
                    credentialAlias = "anthropic-alias",
                    baseUrl = null,
                )

            assertEquals(listOf(DiscoveredApiModel(id = "claude-sonnet-4-20250514")), catalog.models)
            assertEquals(
                listOf(FakeApiModelCatalogPort.FetchModelsCall(ApiProvider.ANTHROPIC, "anthropic-key", null)),
                apiModelCatalog.fetchModelsCalls,
            )
        }

    @Test
    fun `vaulted alias resolves to the marker without a device key lookup`() =
        runTest {
            // Vaulted rows hold no device key (ENC-1159): discovery must
            // still proceed, carrying the marker alias to the port.
            apiModelCatalog.modelsResult =
                ApiModelCatalogResult(listOf(DiscoveredApiModel(id = "acme/special-model")))

            val catalog =
                useCase(
                    provider = ApiProvider.OPENROUTER,
                    currentApiKey = "",
                    credentialAlias = "vaulted:cred-9",
                    baseUrl = null,
                )

            assertEquals(listOf(DiscoveredApiModel(id = "acme/special-model")), catalog.models)
            assertEquals(
                listOf(FakeApiModelCatalogPort.FetchModelsCall(ApiProvider.OPENROUTER, "vaulted:cred-9", null)),
                apiModelCatalog.fetchModelsCalls,
            )
        }

    @Test
    fun `fails when no api key is available`() =
        runTest {
            assertFailsWith<IllegalArgumentException> {
                useCase(
                    provider = ApiProvider.OPENAI,
                    currentApiKey = "",
                    credentialAlias = "saved-alias",
                    baseUrl = null,
                )
            }
        }
}
