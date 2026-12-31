package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.testing.FakeAllowedExtractUrlStore
import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.settings.SearchProvider
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.TelemetrySeverity
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import java.net.SocketTimeoutException
import kotlin.test.assertFailsWith
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1165: every search routes through [FakeProvidedSearchRepository]
 * (the Provided functions); there is no direct device-key path. A
 * vaulted marker in settings sends the credential id (BYOK branch);
 * otherwise the Provided branch runs with a null credential id.
 */
class SearchToolExecutorImplTest {
    private fun executor(
        settings: SettingsData,
        provided: FakeProvidedSearchRepository = FakeProvidedSearchRepository(),
        allowedStore: FakeAllowedExtractUrlStore = FakeAllowedExtractUrlStore(),
        telemetry: FakeTelemetry = FakeTelemetry(),
    ): Pair<SearchToolExecutorImpl, FakeProvidedSearchRepository> =
        SearchToolExecutorImpl(
            telemetry = telemetry,
            settingsRepository = FakeSettingsPort(settings),
            allowedExtractUrlStore = allowedStore,
            providedSearchRepository = provided,
            authManager = FakeAuthManager(AuthState.Authenticated(UserProfile("uid", null, null, null))),
        ) to provided

    @Test
    fun `no account refuses search even when enabled in settings`() =
        runTest {
            val settingsPort =
                FakeSettingsPort(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            val executor =
                SearchToolExecutorImpl(
                    settingsRepository = settingsPort,
                    authManager = FakeAuthManager(),
                )

            assertFailsWith<IllegalStateException> { executor.execute(webSearchRequest()) }
            assertTrue(settingsPort.settingsFlow.first().searchEnabled)
        }

    private fun webSearchRequest(argumentsJson: String = """{"query":"enclave"}""") =
        ToolCallRequest(
            toolName = "web_search",
            argumentsJson = argumentsJson,
            provider = "OPENAI",
            modelType = ModelType.DEFAULT,
        )

    @Test
    fun `execute delegates to Provided proxy for Tavily when enabled`() =
        runTest {
            val (executor, provided) =
                executor(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            provided.tavilyResult = """{"query":"android 17 local network","results":[]}"""

            val result =
                executor.execute(
                    webSearchRequest("""{"query":"android 17 local network"}"""),
                )

            assertEquals("""{"query":"android 17 local network","results":[]}""", result.resultJson)
            assertEquals(listOf("android 17 local network"), provided.tavilyQueries)
            assertEquals(listOf<String?>(null), provided.credentialIds)
        }

    @Test
    fun `execute delegates to Provided proxy for Exa when enabled`() =
        runTest {
            val (executor, provided) =
                executor(SettingsData(searchEnabled = true, searchProvider = SearchProvider.EXA))
            provided.exaResult = """{"query":"android 17 local network","results":[]}"""

            val result =
                executor.execute(
                    webSearchRequest("""{"query":"android 17 local network"}"""),
                )

            assertEquals("""{"query":"android 17 local network","results":[]}""", result.resultJson)
            assertEquals(listOf("android 17 local network"), provided.exaQueries)
            assertEquals(listOf<String?>(null), provided.credentialIds)
        }

    @Test
    fun `execute sends vault credential id when a vault marker is stored`() =
        runTest {
            val (executor, provided) =
                executor(
                    SettingsData(
                        searchEnabled = true,
                        searchProvider = SearchProvider.TAVILY,
                        tavilyKeyPresent = true,
                        tavilyVaultCredentialId = "cred-42",
                    ),
                )
            provided.tavilyResult = """{"query":"enclave","results":[],"via":"byok"}"""

            val result = executor.execute(webSearchRequest())

            assertEquals("""{"query":"enclave","results":[],"via":"byok"}""", result.resultJson)
            assertEquals(listOf("cred-42"), provided.credentialIds)
        }

    @Test
    fun `execute throws IllegalStateException when search is disabled`() =
        runTest {
            val (executor, _) = executor(SettingsData(searchEnabled = false))

            assertFailsWith<IllegalStateException> {
                executor.execute(webSearchRequest("""{"query":"test"}"""))
            }
        }

    @Test
    fun `execute rejects unsupported tool names`() =
        runTest {
            val (executor, _) = executor(SettingsData())
            assertFailsWith<IllegalArgumentException> {
                executor.execute(
                    ToolCallRequest(
                        toolName = "weather_lookup",
                        argumentsJson = """{"query":"Boston"}""",
                        provider = "OPENAI",
                        modelType = ModelType.DEFAULT,
                    ),
                )
            }
        }

    @Test
    fun `execute rejects missing query arguments`() =
        runTest {
            val (executor, _) = executor(SettingsData())
            assertFailsWith<IllegalArgumentException> {
                executor.execute(webSearchRequest("{}"))
            }
        }

    @Test
    fun `execute preserves escaped quotes in query arguments`() =
        runTest {
            val (executor, provided) =
                executor(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            provided.tavilyResult = """{"query":"android \"agent\" news","results":[]}"""

            val result =
                executor.execute(
                    webSearchRequest("""{"query":"android \"agent\" news"}"""),
                )

            assertEquals("""{"query":"android \"agent\" news","results":[]}""", result.resultJson)
            assertEquals(listOf("""android "agent" news"""), provided.tavilyQueries)
        }

    @Test
    fun `execute returns error JSON when the proxy throws UpstreamProviderException`() =
        runTest {
            val (executor, provided) =
                executor(SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY))
            provided.failure = UpstreamProviderException("Connection timed out")

            val result = executor.execute(webSearchRequest("""{"query":"test"}"""))

            assertEquals("""{"success":false,"error":"network_error","message":"Connection timed out"}""", result.resultJson)
        }

    @Test
    fun `execute registers returned search result urls in allowed extract url store`() =
        runTest {
            val allowedStore = FakeAllowedExtractUrlStore()
            val chatId = ChatId("chat-search-1")
            val (executor, provided) =
                executor(
                    SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY),
                    allowedStore = allowedStore,
                )
            provided.tavilyResult =
                """{"results":[{"title":"Doc","url":"https://docs.enclave.test/guide","content":"ok"}]}"""

            executor.execute(
                ToolCallRequest(
                    toolName = "web_search",
                    argumentsJson = """{"query":"enclave"}""",
                    provider = "OPENAI",
                    modelType = ModelType.DEFAULT,
                    chatId = chatId,
                ),
            )

            assertTrue(allowedStore.isAllowed(chatId, "https://docs.enclave.test/guide"))
            assertEquals(false, allowedStore.isAllowed(chatId, "https://docs.enclave.test/guide?leak=1"))
        }

    @Test
    fun `execute returns unauthenticated error JSON when signed out`() =
        runTest {
            val provided = FakeProvidedSearchRepository().apply { available = false }
            val (executor, _) =
                executor(
                    SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY),
                    provided = provided,
                )

            val result = executor.execute(webSearchRequest())

            assertEquals(
                """{"success":false,"error":"unauthenticated","message":"Web search runs through Enclave functions and requires sign-in."}""",
                result.resultJson,
            )
            assertTrue(provided.tavilyQueries.isEmpty())
        }

    @Test
    fun `execute emits one unauthenticated failure outcome when signed out`() =
        runTest {
            val telemetry = FakeTelemetry()
            val provided = FakeProvidedSearchRepository().apply { available = false }
            val (executor, _) =
                executor(
                    SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY),
                    provided = provided,
                    telemetry = telemetry,
                )

            val result = executor.execute(webSearchRequest())

            assertEquals(
                """{"success":false,"error":"unauthenticated","message":"Web search runs through Enclave functions and requires sign-in."}""",
                result.resultJson,
            )
            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertEquals(1, telemetry.emittedEvents.size)
            assertEquals(false, outcome.success)
            assertEquals(TelemetrySeverity.WARNING, outcome.severity)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
            assertEquals("OPENAI", outcome.provider?.value)
            assertEquals(ModelType.DEFAULT.name, outcome.modelId?.value)
            assertEquals("search", outcome.toolName.value)
        }

    @Test
    fun `execute maps a Provided proxy allowance failure distinctly`() =
        runTest {
            val provided = FakeProvidedSearchRepository()
            provided.failure =
                ProvidedSearchProxyException(
                    ProvidedSearchProxyException.CODE_ALLOWANCE_EXHAUSTED,
                    "Monthly allowance exhausted.",
                )
            val (executor, _) =
                executor(
                    SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY),
                    provided = provided,
                )

            val result = executor.execute(webSearchRequest())

            assertEquals(
                """{"success":false,"error":"allowance_exhausted","message":"Monthly allowance exhausted."}""",
                result.resultJson,
            )
        }

    // ENC-1186: a proxy network failure emits WARNING with the bounded type
    // plus the provider/model context the request already carries.
    @Test
    fun `execute emits failure telemetry with bounded error type and provider context`() =
        runTest {
            val telemetry = FakeTelemetry()
            val (executor, provided) =
                executor(
                    SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY),
                    telemetry = telemetry,
                )
            provided.failure = UpstreamProviderException("Connection timed out")

            executor.execute(webSearchRequest("""{"query":"test"}"""))

            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertEquals(false, outcome.success)
            assertEquals(TelemetrySeverity.WARNING, outcome.severity)
            assertEquals(OperationErrorType.NETWORK_OFFLINE, outcome.errorType)
            assertEquals("OPENAI", outcome.provider?.value)
            assertEquals(ModelType.DEFAULT.name, outcome.modelId?.value)
        }

    @Test
    fun `execute emits timeout telemetry when the upstream cause is a socket timeout`() =
        runTest {
            val telemetry = FakeTelemetry()
            val (executor, provided) =
                executor(
                    SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY),
                    telemetry = telemetry,
                )
            provided.failure =
                UpstreamProviderException("Connection timed out", SocketTimeoutException("timed out"))

            executor.execute(webSearchRequest("""{"query":"test"}"""))

            assertEquals(
                OperationErrorType.NETWORK_TIMEOUT,
                telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single().errorType,
            )
        }

    @Test
    fun `execute emits rate limited telemetry for a proxy rate limit failure`() =
        runTest {
            val telemetry = FakeTelemetry()
            val (executor, provided) =
                executor(
                    SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY),
                    telemetry = telemetry,
                )
            provided.failure =
                ProvidedSearchProxyException(
                    ProvidedSearchProxyException.CODE_RATE_LIMITED,
                    "Rate limit exceeded.",
                )

            executor.execute(webSearchRequest("""{"query":"test"}"""))

            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertEquals(false, outcome.success)
            assertEquals(OperationErrorType.RATE_LIMITED, outcome.errorType)
            assertEquals("OPENAI", outcome.provider?.value)
        }

    // ENC-1186: the success emit stays unchanged (no error type, no context).
    @Test
    fun `execute emits success telemetry without error type`() =
        runTest {
            val telemetry = FakeTelemetry()
            val (executor, provided) =
                executor(
                    SettingsData(searchEnabled = true, searchProvider = SearchProvider.TAVILY),
                    telemetry = telemetry,
                )
            provided.tavilyResult = """{"query":"enclave","results":[]}"""

            executor.execute(webSearchRequest("""{"query":"enclave"}"""))

            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertEquals(true, outcome.success)
            assertEquals(null, outcome.errorType)
            assertEquals(null, outcome.provider)
            assertEquals(null, outcome.modelId)
        }
}
