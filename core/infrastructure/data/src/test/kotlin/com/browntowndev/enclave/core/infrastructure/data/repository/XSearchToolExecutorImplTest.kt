package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.testing.FakeAuthManager
import com.browntowndev.enclave.application.port.auth.UserProfile
import com.browntowndev.enclave.application.port.auth.AuthState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.inference.BuildXQueryUseCase
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

/**
 * ENC-1165: X recent search always routes through the Provided
 * `providedXSearch` function; a vaulted marker sends the credential id
 * (BYOK branch), otherwise the Provided branch runs.
 */
class XSearchToolExecutorImplTest {
    private fun executor(
        settings: SettingsData,
        provided: FakeProvidedSearchRepository = FakeProvidedSearchRepository(),
    ) = XSearchToolExecutorImpl(
        loggingPort = FakeLoggingPort(),
        settingsRepository = FakeSettingsPort(settings),
        buildXQueryUseCase = BuildXQueryUseCase(),
        providedSearchRepository = provided,
        authManager = FakeAuthManager(AuthState.Authenticated(UserProfile("uid", null, null, null))),
    )

    @Test
    fun `no account refuses X search even when enabled in settings`() =
        runTest {
            val settingsPort = FakeSettingsPort(SettingsData(xSearchEnabled = true))
            val executor =
                XSearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsPort,
                    buildXQueryUseCase = BuildXQueryUseCase(),
                    authManager = FakeAuthManager(),
                )

            assertFailsWith<IllegalStateException> { executor.execute(request()) }
            assertTrue(settingsPort.settingsFlow.first().xSearchEnabled)
        }

    private fun request() =
        ToolCallRequest(
            toolName = "search_x_recent",
            argumentsJson = """{"query":"AI news"}""",
            provider = "OPENAI",
            modelType = ModelType.DEFAULT,
        )

    @Test
    fun `execute delegates to Provided proxy when X Search is enabled`() =
        runTest {
            val provided = FakeProvidedSearchRepository()
            provided.xResult = """{"query":"AI news","result_count":1,"posts":[]}"""

            val result = executor(SettingsData(xSearchEnabled = true), provided).execute(request())

            assertEquals("""{"query":"AI news","result_count":1,"posts":[]}""", result.resultJson)
            assertEquals(1, provided.xQueries.size)
            assertEquals(listOf<String?>(null), provided.credentialIds)
        }

    @Test
    fun `execute sends vault credential id when X vault marker is stored`() =
        runTest {
            val provided = FakeProvidedSearchRepository()
            provided.xResult = """[{"id":"1","via":"byok"}]"""

            val result =
                executor(
                    SettingsData(xSearchEnabled = true, xApiKeyPresent = true, xVaultCredentialId = "cred-x"),
                    provided,
                ).execute(request())

            assertEquals("""[{"id":"1","via":"byok"}]""", result.resultJson)
            assertEquals(listOf("cred-x"), provided.credentialIds)
        }

    @Test
    fun `execute throws IllegalStateException when X Search is disabled`() =
        runTest {
            assertFailsWith<IllegalStateException> {
                executor(SettingsData(xSearchEnabled = false)).execute(request())
            }
        }

    @Test
    fun `execute rejects unsupported tool names`() =
        runTest {
            val executor = executor(SettingsData(xSearchEnabled = true))
            assertFailsWith<IllegalArgumentException> {
                executor.execute(
                    ToolCallRequest(
                        toolName = "web_search",
                        argumentsJson = """{"query":"test"}""",
                        provider = "OPENAI",
                        modelType = ModelType.DEFAULT,
                    ),
                )
            }
        }

    @Test
    fun `execute returns error JSON when the proxy throws UpstreamProviderException`() =
        runTest {
            val provided = FakeProvidedSearchRepository()
            provided.failure = UpstreamProviderException("Connection refused")

            val result = executor(SettingsData(xSearchEnabled = true), provided).execute(request())

            assertEquals("""{"success":false,"error":"network_error","message":"Connection refused"}""", result.resultJson)
        }

    @Test
    fun `execute returns unauthenticated error JSON when signed out`() =
        runTest {
            val provided = FakeProvidedSearchRepository().apply { available = false }

            val result = executor(SettingsData(xSearchEnabled = true), provided).execute(request())

            assertTrue(result.resultJson.contains("\"unauthenticated\""), result.resultJson)
            assertTrue(provided.xQueries.isEmpty())
        }
}
