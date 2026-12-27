package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.infrastructure.data.FakeChatDao
import com.browntowndev.enclave.core.infrastructure.data.FakeMessageDaos
import com.browntowndev.enclave.core.infrastructure.data.FakeWebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.local.ChatEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.WebSearchSourceEntity
import com.browntowndev.enclave.core.testing.FakeAllowedExtractUrlStore
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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
    private lateinit var allowedExtractUrlStore: FakeAllowedExtractUrlStore

    @BeforeEach
    fun setup() {
        allowedExtractUrlStore = FakeAllowedExtractUrlStore()
        chatDao = FakeChatDao()
        messageDao = FakeMessageDaos().dao
        webSearchSourceDao = FakeWebSearchSourceDao()
    }

    private fun executor(
        settingsRepository: FakeSettingsPort,
        providedSearchRepository: FakeProvidedSearchRepository = FakeProvidedSearchRepository(),
    ) = ExtractToolExecutorImpl(
        loggingPort = FakeLoggingPort(),
        settingsRepository = settingsRepository,
        webSearchSourceDao = webSearchSourceDao,
        eventBus = ToolExecutionEventBus(),
        extractedUrlTracker = FakeExtractedUrlTracker(),
        allowedExtractUrlStore = allowedExtractUrlStore,
        providedSearchRepository = providedSearchRepository,
        authManager = FakeAuthManager(AuthState.Authenticated(UserProfile("uid", null, null, null))),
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
    fun `no account refuses extract even when search is enabled in settings`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            val executor =
                ExtractToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    webSearchSourceDao = webSearchSourceDao,
                    eventBus = ToolExecutionEventBus(),
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                    allowedExtractUrlStore = allowedExtractUrlStore,
                    authManager = FakeAuthManager(),
                )

            assertFailsWith<IllegalStateException> {
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://example.com"]}""",
                        provider = "OPENAI",
                        modelType = ModelType.DEFAULT,
                    ),
                )
            }
            assertTrue(settingsRepository.settingsFlow.first().searchEnabled)
        }

    @Test
    fun `execute delegates to Provided proxy Tavily extract when search is enabled and Tavily is selected`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            val providedSearchRepository = FakeProvidedSearchRepository()
            providedSearchRepository.tavilyExtractResult = """{"results":[]}"""
            seedSource("https://example.com")

            val executor = executor(settingsRepository, providedSearchRepository)

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://example.com"]}""",
                        provider = "OPENAI",
                        modelType = ModelType.DEFAULT,
                    ),
                )

            assertEquals("""{"results":[]}""", result.resultJson)
            assertTrue(webSearchSourceDao.getById("src-1")!!.extracted)
        }

    @Test
    fun `execute delegates to Provided proxy Exa extract when search is enabled and Exa is selected`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.EXA))
            val providedSearchRepository = FakeProvidedSearchRepository()
            providedSearchRepository.exaExtractResult = """{"results":[]}"""
            seedSource("https://example.com")

            val executor = executor(settingsRepository, providedSearchRepository)

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://example.com"]}""",
                        provider = "OPENAI",
                        modelType = ModelType.DEFAULT,
                    ),
                )

            assertEquals("""{"results":[]}""", result.resultJson)
            assertTrue(webSearchSourceDao.getById("src-1")!!.extracted)
        }

    @Test
    fun `execute throws IllegalStateException when search is disabled`() =
        runTest {
            val settingsRepository = FakeSettingsPort(SettingsData(searchEnabled = false))

            val executor = executor(settingsRepository)

            assertFailsWith<IllegalStateException> {
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://example.com"]}""",
                        provider = "OPENAI",
                        modelType = ModelType.DEFAULT,
                    ),
                )
            }
        }

    @Test
    fun `execute returns error JSON when the proxy throws UpstreamProviderException`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            val providedSearchRepository = FakeProvidedSearchRepository()
            providedSearchRepository.failure = UpstreamProviderException("DNS resolution failed")
            allowedExtractUrlStore.registerUrls(null, listOf("https://example.com"))

            val executor = executor(settingsRepository, providedSearchRepository)

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://example.com"]}""",
                        provider = "OPENAI",
                        modelType = ModelType.DEFAULT,
                    ),
                )

            assertEquals("""{"success":false,"error":"network_error","message":"DNS resolution failed"}""", result.resultJson)
        }

    @Test
    fun `execute blocks arbitrary unapproved and query tampered urls without calling search repositories`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            val providedSearchRepository = FakeProvidedSearchRepository()
            val chatId = ChatId("chat-1")
            allowedExtractUrlStore.registerUrls(chatId, listOf("https://example.com/article"))
            val executor = executor(settingsRepository, providedSearchRepository)

            val fabricatedResult =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://attacker.example.net/leak?secret=123"]}""",
                        provider = "OPENAI",
                        modelType = ModelType.DEFAULT,
                        chatId = chatId,
                    ),
                )
            val queryTamperedResult =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://example.com/article?leak=secret"]}""",
                        provider = "OPENAI",
                        modelType = ModelType.DEFAULT,
                        chatId = chatId,
                    ),
                )

            assertTrue(fabricatedResult.resultJson.contains("url_not_allowed"))
            assertTrue(queryTamperedResult.resultJson.contains("url_not_allowed"))
            assertTrue(providedSearchRepository.tavilyExtractCalls.isEmpty() && providedSearchRepository.exaExtractCalls.isEmpty())
        }

    @Test
    fun `execute routes extract to Provided proxy with vault credential id when marker stored`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(
                    SettingsData(
                        searchEnabled = true,
                        searchProvider = SearchProvider.TAVILY,
                        tavilyKeyPresent = true,
                        tavilyVaultCredentialId = "cred-9",
                    ),
                )
            seedSource("https://example.com")
            val providedSearchRepository = FakeProvidedSearchRepository()
            providedSearchRepository.tavilyExtractResult = """{"results":[],"via":"proxy"}"""
            val executor = executor(settingsRepository, providedSearchRepository)

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_extract",
                        argumentsJson = """{"urls":["https://example.com"]}""",
                        provider = "PROVIDED",
                        modelType = ModelType.DEFAULT,
                    ),
                )

            assertEquals("""{"results":[],"via":"proxy"}""", result.resultJson)
            assertEquals(
                listOf(listOf("https://example.com")),
                providedSearchRepository.tavilyExtractCalls,
            )
            assertEquals(listOf("cred-9"), providedSearchRepository.credentialIds)
        }
}
