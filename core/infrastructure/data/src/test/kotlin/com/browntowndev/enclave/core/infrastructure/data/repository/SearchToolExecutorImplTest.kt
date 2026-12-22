package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.testing.FakeAllowedExtractUrlStore
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

/**
 * Translated from MockK to hand-written fakes (ENC-28): the settings port
 * is the `:core:support:testing` fake seeded with the required [SettingsData], and
 * the two search repositories are subclass fakes over the production open
 * seams returning canned payloads.
 */
class SearchToolExecutorImplTest {
    @Test
    fun `execute delegates to Tavily repository when search is enabled and Tavily is selected`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            val tavilySearchRepository = FakeTavilySearchRepository()
            val exaSearchRepository = FakeExaSearchRepository()
            tavilySearchRepository.resultsByQuery =
                mapOf("android 17 local network" to """{"query":"android 17 local network","results":[]}""")

            val executor =
                SearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    tavilySearchRepository = tavilySearchRepository,
                    exaSearchRepository = exaSearchRepository,
                )

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_search",
                        argumentsJson = """{"query":"android 17 local network"}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                    ),
                )

            assertEquals("""{"query":"android 17 local network","results":[]}""", result.resultJson)
        }

    @Test
    fun `execute delegates to Exa repository when search is enabled and Exa is selected`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.EXA))
            val tavilySearchRepository = FakeTavilySearchRepository()
            val exaSearchRepository = FakeExaSearchRepository()
            exaSearchRepository.resultsByQuery =
                mapOf("android 17 local network" to """{"query":"android 17 local network","results":[]}""")

            val executor =
                SearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    tavilySearchRepository = tavilySearchRepository,
                    exaSearchRepository = exaSearchRepository,
                )

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_search",
                        argumentsJson = """{"query":"android 17 local network"}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                    ),
                )

            assertEquals("""{"query":"android 17 local network","results":[]}""", result.resultJson)
        }

    @Test
    fun `execute throws IllegalStateException when search is disabled`() =
        runTest {
            val settingsRepository = FakeSettingsPort(SettingsData(searchEnabled = false))

            val executor =
                SearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    tavilySearchRepository = FakeTavilySearchRepository(),
                    exaSearchRepository = FakeExaSearchRepository(),
                )

            assertFailsWith<IllegalStateException> {
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_search",
                        argumentsJson = """{"query":"test"}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                    ),
                )
            }
        }

    @Test
    fun `execute rejects unsupported tool names`() =
        runTest {
            val executor =
                SearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = FakeSettingsPort(),
                    tavilySearchRepository = FakeTavilySearchRepository(),
                    exaSearchRepository = FakeExaSearchRepository(),
                )
            assertFailsWith<IllegalArgumentException> {
                executor.execute(
                    ToolCallRequest(
                        toolName = "weather_lookup",
                        argumentsJson = """{"query":"Boston"}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                    ),
                )
            }
        }

    @Test
    fun `execute rejects missing query arguments`() =
        runTest {
            val executor =
                SearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = FakeSettingsPort(),
                    tavilySearchRepository = FakeTavilySearchRepository(),
                    exaSearchRepository = FakeExaSearchRepository(),
                )
            assertFailsWith<IllegalArgumentException> {
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_search",
                        argumentsJson = "{}",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                    ),
                )
            }
        }

    @Test
    fun `execute preserves escaped quotes in query arguments`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            val tavilySearchRepository = FakeTavilySearchRepository()
            val exaSearchRepository = FakeExaSearchRepository()
            tavilySearchRepository.resultsByQuery =
                mapOf("""android "agent" news""" to """{"query":"android \"agent\" news","results":[]}""")

            val executor =
                SearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    tavilySearchRepository = tavilySearchRepository,
                    exaSearchRepository = exaSearchRepository,
                )

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_search",
                        argumentsJson = """{"query":"android \"agent\" news"}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                    ),
                )

            assertEquals("""{"query":"android \"agent\" news","results":[]}""", result.resultJson)
        }

    @Test
    fun `execute returns error JSON when Tavily repository throws UpstreamProviderException`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            val tavilySearchRepository = FakeTavilySearchRepository()
            val exaSearchRepository = FakeExaSearchRepository()
            tavilySearchRepository.searchFailure = UpstreamProviderException("Connection timed out")

            val executor =
                SearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    tavilySearchRepository = tavilySearchRepository,
                    exaSearchRepository = exaSearchRepository,
                )

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_search",
                        argumentsJson = """{"query":"test"}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                    ),
                )

            assertEquals("""{"success":false,"error":"Network error: Connection timed out"}""", result.resultJson)
        }

    @Test
    fun `execute registers returned search result urls in allowed extract url store`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            val tavilySearchRepository = FakeTavilySearchRepository()
            val allowedStore = FakeAllowedExtractUrlStore()
            val chatId = ChatId("chat-search-1")
            tavilySearchRepository.resultsByQuery =
                mapOf(
                    "enclave" to
                        """{"results":[{"title":"Doc","url":"https://docs.enclave.test/guide","content":"ok"}]}""",
                )
            val executor =
                SearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    tavilySearchRepository = tavilySearchRepository,
                    exaSearchRepository = FakeExaSearchRepository(),
                    allowedExtractUrlStore = allowedStore,
                )

            executor.execute(
                ToolCallRequest(
                    toolName = "web_search",
                    argumentsJson = """{"query":"enclave"}""",
                    provider = "OPENAI",
                    modelType = ModelType.FAST,
                    chatId = chatId,
                ),
            )

            assertEquals(true, allowedStore.isAllowed(chatId, "https://docs.enclave.test/guide"))
            assertEquals(false, allowedStore.isAllowed(chatId, "https://docs.enclave.test/guide?leak=1"))
        }

    private fun providedDefaultModelPort(): FakeDefaultModelPort =
        FakeDefaultModelPort().apply {
            seed(
                DefaultModelAssignment.fromTarget(
                    ModelType.FAST,
                    DefaultModelTarget.Provided("catalog/model-1"),
                ),
            )
        }

    private fun webSearchRequest() =
        ToolCallRequest(
            toolName = "web_search",
            argumentsJson = """{"query":"enclave"}""",
            provider = "PROVIDED",
            modelType = ModelType.FAST,
        )

    @Test
    fun `execute routes to Provided proxy when assignment is Provided and no BYOK key is present`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(
                    SettingsData(
                        searchEnabled = true,
                        searchProvider = SearchProvider.TAVILY,
                        tavilyKeyPresent = false,
                    ),
                )
            val tavilySearchRepository = FakeTavilySearchRepository()
            val providedSearchRepository = FakeProvidedSearchRepository()
            providedSearchRepository.tavilyResult = """{"query":"enclave","results":[],"via":"proxy"}"""
            val executor =
                SearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    tavilySearchRepository = tavilySearchRepository,
                    exaSearchRepository = FakeExaSearchRepository(),
                    defaultModelPort = providedDefaultModelPort(),
                    providedSearchRepository = providedSearchRepository,
                )

            val result = executor.execute(webSearchRequest())

            assertEquals("""{"query":"enclave","results":[],"via":"proxy"}""", result.resultJson)
            assertEquals(listOf("enclave"), providedSearchRepository.tavilyQueries)
            assertEquals(emptyList<String>(), tavilySearchRepository.searchQueries)
        }

    @Test
    fun `execute routes Exa search to Provided proxy when Exa key is absent`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(
                    SettingsData(
                        searchEnabled = true,
                        searchProvider = SearchProvider.EXA,
                        exaKeyPresent = false,
                    ),
                )
            val exaSearchRepository = FakeExaSearchRepository()
            val providedSearchRepository = FakeProvidedSearchRepository()
            providedSearchRepository.exaResult = """{"query":"enclave","results":[],"via":"proxy"}"""
            val executor =
                SearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    tavilySearchRepository = FakeTavilySearchRepository(),
                    exaSearchRepository = exaSearchRepository,
                    defaultModelPort = providedDefaultModelPort(),
                    providedSearchRepository = providedSearchRepository,
                )

            val result = executor.execute(webSearchRequest())

            assertEquals("""{"query":"enclave","results":[],"via":"proxy"}""", result.resultJson)
            assertEquals(listOf("enclave"), providedSearchRepository.exaQueries)
            assertEquals(emptyList<String>(), exaSearchRepository.searchQueries)
        }

    @Test
    fun `execute keeps direct Tavily path when BYOK key is present for a Provided assignment`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(
                    SettingsData(
                        searchEnabled = true,
                        searchProvider = SearchProvider.TAVILY,
                        tavilyKeyPresent = true,
                    ),
                )
            val tavilySearchRepository = FakeTavilySearchRepository()
            tavilySearchRepository.resultsByQuery =
                mapOf("enclave" to """{"query":"enclave","results":[],"via":"direct"}""")
            val providedSearchRepository = FakeProvidedSearchRepository()
            val executor =
                SearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    tavilySearchRepository = tavilySearchRepository,
                    exaSearchRepository = FakeExaSearchRepository(),
                    defaultModelPort = providedDefaultModelPort(),
                    providedSearchRepository = providedSearchRepository,
                )

            val result = executor.execute(webSearchRequest())

            assertEquals("""{"query":"enclave","results":[],"via":"direct"}""", result.resultJson)
            assertEquals(emptyList<String>(), providedSearchRepository.tavilyQueries)
        }

    @Test
    fun `execute does not use the proxy when signed out`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(
                    SettingsData(
                        searchEnabled = true,
                        searchProvider = SearchProvider.TAVILY,
                        tavilyKeyPresent = false,
                    ),
                )
            val tavilySearchRepository = FakeTavilySearchRepository()
            tavilySearchRepository.resultsByQuery =
                mapOf("enclave" to """{"query":"enclave","results":[],"via":"direct"}""")
            val providedSearchRepository = FakeProvidedSearchRepository()
            providedSearchRepository.available = false
            val executor =
                SearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    tavilySearchRepository = tavilySearchRepository,
                    exaSearchRepository = FakeExaSearchRepository(),
                    defaultModelPort = providedDefaultModelPort(),
                    providedSearchRepository = providedSearchRepository,
                )

            val result = executor.execute(webSearchRequest())

            assertEquals("""{"query":"enclave","results":[],"via":"direct"}""", result.resultJson)
            assertEquals(emptyList<String>(), providedSearchRepository.tavilyQueries)
        }

    @Test
    fun `execute maps a Provided proxy allowance failure distinctly`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(
                    SettingsData(
                        searchEnabled = true,
                        searchProvider = SearchProvider.TAVILY,
                        tavilyKeyPresent = false,
                    ),
                )
            val tavilySearchRepository = FakeTavilySearchRepository()
            val providedSearchRepository = FakeProvidedSearchRepository()
            providedSearchRepository.failure =
                ProvidedSearchProxyException(
                    ProvidedSearchProxyException.CODE_ALLOWANCE_EXHAUSTED,
                    "Monthly allowance exhausted.",
                )
            val executor =
                SearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    tavilySearchRepository = tavilySearchRepository,
                    exaSearchRepository = FakeExaSearchRepository(),
                    defaultModelPort = providedDefaultModelPort(),
                    providedSearchRepository = providedSearchRepository,
                )

            val result = executor.execute(webSearchRequest())

            assertEquals(
                """{"success":false,"error":"allowance_exhausted","message":"Monthly allowance exhausted."}""",
                result.resultJson,
            )
            assertEquals(emptyList<String>(), tavilySearchRepository.searchQueries)
        }
}
