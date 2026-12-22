package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.inference.BuildXQueryUseCase
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

/**
 * Translated from MockK to hand-written fakes (ENC-28): the settings port
 * is the `:core:support:testing` fake seeded with the required [SettingsData], the
 * X search repository is a subclass fake over the production open seam,
 * and the query builder is the real no-arg [BuildXQueryUseCase].
 */
class XSearchToolExecutorImplTest {
    @Test
    fun `execute delegates to XSearchRepository when X Search is enabled`() =
        runTest {
            val settingsRepository = FakeSettingsPort(SettingsData(xSearchEnabled = true))
            val xSearchRepository = FakeXSearchRepository()
            xSearchRepository.defaultResult = """{"query":"AI news","result_count":1,"posts":[]}"""

            val executor =
                XSearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    xSearchRepository = xSearchRepository,
                    buildXQueryUseCase = BuildXQueryUseCase(),
                )

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "search_x_recent",
                        argumentsJson = """{"query":"AI news"}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                    ),
                )

            assertEquals("""{"query":"AI news","result_count":1,"posts":[]}""", result.resultJson)
        }

    @Test
    fun `execute throws IllegalStateException when X Search is disabled`() =
        runTest {
            val settingsRepository = FakeSettingsPort(SettingsData(xSearchEnabled = false))

            val executor =
                XSearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    xSearchRepository = FakeXSearchRepository(),
                    buildXQueryUseCase = BuildXQueryUseCase(),
                )

            assertFailsWith<IllegalStateException> {
                executor.execute(
                    ToolCallRequest(
                        toolName = "search_x_recent",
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
                XSearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = FakeSettingsPort(),
                    xSearchRepository = FakeXSearchRepository(),
                    buildXQueryUseCase = BuildXQueryUseCase(),
                )
            assertFailsWith<IllegalArgumentException> {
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
    fun `execute returns error JSON when search throws UpstreamProviderException`() =
        runTest {
            val settingsRepository = FakeSettingsPort(SettingsData(xSearchEnabled = true))
            val xSearchRepository = FakeXSearchRepository()
            xSearchRepository.searchFailure = UpstreamProviderException("Connection refused")

            val executor =
                XSearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    xSearchRepository = xSearchRepository,
                    buildXQueryUseCase = BuildXQueryUseCase(),
                )

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "search_x_recent",
                        argumentsJson = """{"query":"AI news"}""",
                        provider = "OPENAI",
                        modelType = ModelType.FAST,
                    ),
                )

            assertEquals("""{"success":false,"error":"Network error: Connection refused"}""", result.resultJson)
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

    @Test
    fun `execute routes to Provided proxy when assignment is Provided and no X BYOK key is present`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(xSearchEnabled = true, xApiKeyPresent = false))
            val xSearchRepository = FakeXSearchRepository()
            val providedSearchRepository = FakeProvidedSearchRepository()
            providedSearchRepository.xResult = """[{"id":"1","via":"proxy"}]"""
            val executor =
                XSearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    xSearchRepository = xSearchRepository,
                    buildXQueryUseCase = BuildXQueryUseCase(),
                    defaultModelPort = providedDefaultModelPort(),
                    providedSearchRepository = providedSearchRepository,
                )

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "search_x_recent",
                        argumentsJson = """{"query":"AI news"}""",
                        provider = "PROVIDED",
                        modelType = ModelType.FAST,
                    ),
                )

            assertEquals("""[{"id":"1","via":"proxy"}]""", result.resultJson)
            assertEquals(1, providedSearchRepository.xQueries.size)
            assertEquals(emptyList<String>(), xSearchRepository.searchQueries)
        }

    @Test
    fun `execute keeps direct X path when X BYOK key is present`() =
        runTest {
            val settingsRepository =
                FakeSettingsPort(SettingsData(xSearchEnabled = true, xApiKeyPresent = true))
            val xSearchRepository = FakeXSearchRepository()
            xSearchRepository.defaultResult = """[{"id":"1","via":"direct"}]"""
            val providedSearchRepository = FakeProvidedSearchRepository()
            val executor =
                XSearchToolExecutorImpl(
                    loggingPort = FakeLoggingPort(),
                    settingsRepository = settingsRepository,
                    xSearchRepository = xSearchRepository,
                    buildXQueryUseCase = BuildXQueryUseCase(),
                    defaultModelPort = providedDefaultModelPort(),
                    providedSearchRepository = providedSearchRepository,
                )

            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = "search_x_recent",
                        argumentsJson = """{"query":"AI news"}""",
                        provider = "PROVIDED",
                        modelType = ModelType.FAST,
                    ),
                )

            assertEquals("""[{"id":"1","via":"direct"}]""", result.resultJson)
            assertEquals(emptyList<String>(), providedSearchRepository.xQueries)
        }
}
