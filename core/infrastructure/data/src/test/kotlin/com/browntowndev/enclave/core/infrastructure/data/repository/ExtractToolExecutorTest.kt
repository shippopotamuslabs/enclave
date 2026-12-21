package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.infrastructure.data.FakeApiKeyManager
import com.browntowndev.enclave.core.infrastructure.data.FakeChatDao
import com.browntowndev.enclave.core.infrastructure.data.FakeMessageDaos
import com.browntowndev.enclave.core.infrastructure.data.FakeWebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceEntity
import com.browntowndev.enclave.core.infrastructure.data.security.ApiKeyManager
import com.browntowndev.enclave.core.testing.FakeAllowedExtractUrlStore
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.Date
import kotlin.test.assertFailsWith

@Tag("slow")
class ExtractToolExecutorTest {
    private lateinit var chatDao: FakeChatDao
    private lateinit var messageDao: MessageDao
    private lateinit var webSearchSourceDao: FakeWebSearchSourceDao
    private lateinit var apiKeyManager: FakeApiKeyManager
    private lateinit var allowedExtractUrlStore: FakeAllowedExtractUrlStore

    @BeforeEach
    fun setup() {
        allowedExtractUrlStore = FakeAllowedExtractUrlStore()
        chatDao = FakeChatDao()
        messageDao = FakeMessageDaos().dao
        webSearchSourceDao = FakeWebSearchSourceDao()
        apiKeyManager = FakeApiKeyManager()
    }

    private fun executor(
        settingsRepository: FakeSettingsPort,
        tavilySearchRepository: TavilySearchRepository,
        exaSearchRepository: ExaSearchRepository,
    ) = ExtractToolExecutorImpl(
        loggingPort = FakeLoggingPort(),
        settingsRepository = settingsRepository,
        tavilySearchRepository = tavilySearchRepository,
        exaSearchRepository = exaSearchRepository,
        webSearchSourceDao = webSearchSourceDao,
        eventBus = ToolExecutionEventBus(),
        extractedUrlTracker = FakeExtractedUrlTracker(),
        allowedExtractUrlStore = allowedExtractUrlStore,
    )

    private suspend fun seedSource(url: String) {
        allowedExtractUrlStore.registerUrls(null, listOf(url))
        allowedExtractUrlStore.registerUrls(ChatId("chat-1"), listOf(url))
        val chatId = ChatId("chat-1")
        chatDao.upsert(
            ChatEntity(id = chatId, name = "Chat", created = Date(), lastModified = Date(), pinned = false),
        )
        messageDao.upsert(
            MessageEntity(
                id = MessageId("msg-1"),
                chatId = chatId,
                role = Role.USER,
                messageState = MessageState.COMPLETE,
                content = "hi",
                createdAt = 1000L,
            ),
        )
        webSearchSourceDao.upsert(
            WebSearchSourceEntity(
                id = "src-1",
                messageId = MessageId("msg-1"),
                title = "Example",
                url = url,
                content = "",
                score = 0.5,
            ),
        )
    }

    @Test
    fun `execute delegates to TavilySearchRepository extract when search is enabled and Tavily is selected`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            val tavilySearchRepository = FakeTavilySearchRepository(apiKeyManager)
            tavilySearchRepository.extractResult = """{"results":[]}"""
            val exaSearchRepository = FakeExaSearchRepository(apiKeyManager)
            seedSource("https://example.com")

            val executor = executor(settingsRepository, tavilySearchRepository, exaSearchRepository)

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://example.com"]}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                    ),
                )

            assertEquals("""{"results":[]}""", result.resultJson)
            assertTrue(webSearchSourceDao.getById("src-1")!!.extracted)
        }

    @Test
    fun `execute delegates to ExaSearchRepository extract when search is enabled and Exa is selected`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.EXA))
            val tavilySearchRepository = FakeTavilySearchRepository(apiKeyManager)
            val exaSearchRepository = FakeExaSearchRepository(apiKeyManager)
            exaSearchRepository.extractResult = """{"results":[]}"""
            seedSource("https://example.com")

            val executor = executor(settingsRepository, tavilySearchRepository, exaSearchRepository)

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://example.com"]}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                    ),
                )

            assertEquals("""{"results":[]}""", result.resultJson)
            assertTrue(webSearchSourceDao.getById("src-1")!!.extracted)
        }

    @Test
    fun `execute throws IllegalStateException when search is disabled`() =
        runTest {
            val settingsRepository = FakeSettingsPort(SettingsData(searchEnabled = false))

            val executor =
                executor(
                    settingsRepository,
                    FakeTavilySearchRepository(apiKeyManager),
                    FakeExaSearchRepository(apiKeyManager),
                )

            assertFailsWith<IllegalStateException> {
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://example.com"]}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                    ),
                )
            }
        }

    @Test
    fun `execute returns error JSON when Tavily repository throws UpstreamProviderException`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            val tavilySearchRepository = FakeTavilySearchRepository(apiKeyManager)
            tavilySearchRepository.extractFailure = UpstreamProviderException("DNS resolution failed")
            val exaSearchRepository = FakeExaSearchRepository(apiKeyManager)
            allowedExtractUrlStore.registerUrls(null, listOf("https://example.com"))

            val executor = executor(settingsRepository, tavilySearchRepository, exaSearchRepository)

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://example.com"]}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                    ),
                )

            assertEquals("""{"success":false,"error":"Network error: DNS resolution failed"}""", result.resultJson)
        }

    @Test
    fun `execute blocks arbitrary unapproved and query tampered urls without calling search repositories`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            var tavilyCalled = false
            val tavilySearchRepository =
                object : TavilySearchRepository(OkHttpClient(), apiKeyManager) {
                    override fun extract(
                        urls: List<String>,
                        extractDepth: String,
                        format: String,
                    ): String {
                        tavilyCalled = true
                        return """{"results":[]}"""
                    }
                }
            val exaSearchRepository = FakeExaSearchRepository(apiKeyManager)
            val chatId = ChatId("chat-1")
            allowedExtractUrlStore.registerUrls(chatId, listOf("https://example.com/article"))
            val executor = executor(settingsRepository, tavilySearchRepository, exaSearchRepository)

            val fabricatedResult =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://attacker.example.net/leak?secret=123"]}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                        chatId = chatId,
                    ),
                )
            val queryTamperedResult =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://example.com/article?leak=secret"]}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                        chatId = chatId,
                    ),
                )

            assertTrue(fabricatedResult.resultJson.contains("url_not_allowed"))
            assertTrue(queryTamperedResult.resultJson.contains("url_not_allowed"))
            assertEquals(false, tavilyCalled)
        }

    @Test
    fun `execute routes extract to Provided proxy when assignment is Provided and no BYOK key`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(
                    SettingsData(
                        searchEnabled = true,
                        searchProvider = SearchProvider.TAVILY,
                        tavilyKeyPresent = false,
                    ),
                )
            val tavilySearchRepository = FakeTavilySearchRepository(apiKeyManager)
            tavilySearchRepository.extractResult = """{"results":[],"via":"direct"}"""
            val exaSearchRepository = FakeExaSearchRepository(apiKeyManager)
            seedSource("https://example.com")
            val providedSearchRepository = FakeProvidedSearchRepository()
            providedSearchRepository.tavilyExtractResult = """{"results":[],"via":"proxy"}"""
            val defaultModelPort =
                FakeDefaultModelPort().apply {
                    seed(
                        DefaultModelAssignment.fromTarget(
                            ModelType.FAST,
                            DefaultModelTarget.Provided("catalog/model-1"),
                        ),
                    )
                }
            val executor =
                ExtractToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    tavilySearchRepository = tavilySearchRepository,
                    exaSearchRepository = exaSearchRepository,
                    webSearchSourceDao = webSearchSourceDao,
                    eventBus = ToolExecutionEventBus(),
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                    allowedExtractUrlStore = allowedExtractUrlStore,
                    defaultModelPort = defaultModelPort,
                    providedSearchRepository = providedSearchRepository,
                )

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://example.com"]}""",
                        provider = "PROVIDED",
                        modelType = ModelType.FAST,
                    ),
                )

            assertEquals("""{"results":[],"via":"proxy"}""", result.resultJson)
            assertEquals(
                listOf(listOf("https://example.com")),
                providedSearchRepository.tavilyExtractCalls,
            )
        }

    /** Scripted [TavilySearchRepository] over the behavior-preserving `open` seam (ENC-28). */
    private class FakeTavilySearchRepository(
        apiKeyManager: ApiKeyManager,
    ) : TavilySearchRepository(OkHttpClient(), apiKeyManager) {
        var extractResult: String = ""
        var extractFailure: Throwable? = null

        override fun extract(
            urls: List<String>,
            extractDepth: String,
            format: String,
        ): String {
            extractFailure?.let { throw it }
            return extractResult
        }
    }

    /** Scripted [ExaSearchRepository] over the behavior-preserving `open` seam (ENC-28). */
    private class FakeExaSearchRepository(
        apiKeyManager: ApiKeyManager,
    ) : ExaSearchRepository(OkHttpClient(), apiKeyManager) {
        var extractResult: String = ""
        var extractFailure: Throwable? = null

        override fun extract(urls: List<String>): String {
            extractFailure?.let { throw it }
            return extractResult
        }
    }
}
