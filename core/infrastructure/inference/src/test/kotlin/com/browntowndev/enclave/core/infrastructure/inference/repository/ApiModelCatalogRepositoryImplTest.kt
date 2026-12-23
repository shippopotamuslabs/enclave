package com.browntowndev.enclave.core.infrastructure.inference.repository

import com.browntowndev.enclave.domain.model.inference.ApiProvider
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ApiModelCatalogRepositoryImplTest {
    private val repo = ApiModelCatalogRepositoryImpl()

    @Test
    fun `fetchModels serves the static OpenAI list with chat capability`() =
        runTest {
            val catalog = repo.fetchModels(ApiProvider.OPENAI, apiKey = "key")

            // ENC-1168 (F5): derived from ProvidedModelCatalog openai/ rows.
            assertEquals(listOf("gpt-5"), catalog.models.map { it.id })
            assertTrue(catalog.models.all { it.isChatCapable })
            assertTrue(!catalog.isTruncated)
        }

    @Test
    fun `fetchModels serves the Provided catalog for OpenRouter`() =
        runTest {
            val catalog = repo.fetchModels(ApiProvider.OPENROUTER, apiKey = "key")

            assertTrue(catalog.models.map { it.id }.contains("openai/gpt-5"))
            assertTrue(catalog.models.map { it.id }.contains("google/gemini-3-flash-preview"))
        }

    @Test
    fun `fetchModels serves no fal rows and fetchModel returns null for fal ids`() =
        runTest {
            // ENC-950: fal is discovery-only (no curated seed); the
            // configure UI falls back to manual model-ID entry, and
            // generation forwards only the user-selected ID.
            val catalog = repo.fetchModels(ApiProvider.FAL, apiKey = "key")

            assertTrue(catalog.models.isEmpty())
            assertNull(repo.fetchModel(ApiProvider.FAL, "key", "fal-ai/flux-pro/kontext"))
        }

    @Test
    fun `fetchModels marks google tts row non-chat`() =
        runTest {
            val catalog = repo.fetchModels(ApiProvider.GOOGLE, apiKey = "key")
            val ttsRow = catalog.models.single { it.id == "gemini-3.1-flash-tts-preview" }
            val chatRow = catalog.models.single { it.id == "gemini-3-flash-preview" }

            assertTrue(!ttsRow.isChatCapable)
            assertTrue(chatRow.isChatCapable)
        }

    @Test
    fun `fetchModels rejects providers without model discovery`() =
        runTest {
            val thrown = runCatching { repo.fetchModels(ApiProvider.PROVIDED, apiKey = "key") }.exceptionOrNull()
            assertTrue(thrown is IllegalArgumentException)
        }

    @Test
    fun `fetchModel resolves static rows and returns null for unknown ids`() =
        runTest {
            assertNotNull(repo.fetchModel(ApiProvider.XAI, "key", "grok-4.20"))
            assertNull(repo.fetchModel(ApiProvider.XAI, "key", "no-such-model"))
            assertNull(repo.fetchModel(ApiProvider.PROVIDED, "key", "gpt-5"))
        }
}
