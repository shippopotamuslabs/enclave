package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.application.usecase.byok.ByokEnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.EnabledModelsGuard
import com.browntowndev.enclave.application.usecase.byok.LocalEnabledModelsGuard
import com.browntowndev.enclave.core.testing.FakeApiModelPort
import com.browntowndev.enclave.core.testing.FakeByokEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeDefaultModelPort
import com.browntowndev.enclave.core.testing.FakeEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalEnabledModelsPort
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.domain.model.config.ApiCredentials
import com.browntowndev.enclave.domain.model.config.ApiCredentialsId
import com.browntowndev.enclave.domain.model.config.ApiModelConfiguration
import com.browntowndev.enclave.domain.model.config.ApiModelConfigurationId
import com.browntowndev.enclave.domain.model.config.DefaultModelAssignment
import com.browntowndev.enclave.domain.model.config.DefaultModelTarget
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.io.IOException
import kotlin.test.assertFailsWith

class LegacyThinkingSlotMigrationUseCasesTest {
    private class Fixture(
        val defaultPort: FakeDefaultModelPort = FakeDefaultModelPort(),
        val providedPort: FakeEnabledModelsPort = FakeEnabledModelsPort(),
        val byokPort: FakeByokEnabledModelsPort = FakeByokEnabledModelsPort(),
        val localPort: FakeLocalEnabledModelsPort = FakeLocalEnabledModelsPort(),
        val apiModelPort: FakeApiModelPort = FakeApiModelPort(),
    ) {
        val capture =
            CaptureLegacyThinkingTargetUseCase(
                setModelEnabled = SetModelEnabledUseCase(EnabledModelsGuard(providedPort), defaultPort),
                setByokModelEnabled = SetByokModelEnabledUseCase(ByokEnabledModelsGuard(byokPort), defaultPort, apiModelPort),
                setLocalModelEnabled = SetLocalModelEnabledUseCase(LocalEnabledModelsGuard(localPort), defaultPort, FakeLocalModelPort()),
                apiModelPort = apiModelPort,
            )
        val migrate = MigrateLegacyThinkingSlotUseCase(defaultPort, capture)
    }

    private fun seedThinking(
        port: FakeDefaultModelPort,
        target: DefaultModelTarget,
    ) {
        port.seed(DefaultModelAssignment.fromTarget(ModelType.THINKING, target))
    }

    @Test
    fun `provided thinking assignment is captured into provided enabled set and row deleted`() =
        runTest {
            val fixture = Fixture()
            seedThinking(fixture.defaultPort, DefaultModelTarget.Provided("catalog-thinking"))

            val outcome = fixture.migrate()

            assertEquals(LegacyThinkingSlotMigrationOutcome.CapturedAndDeleted, outcome)
            assertEquals(setOf("catalog-thinking"), fixture.providedPort.getState().enabledModelIds)
            assertNull(fixture.defaultPort.getDefault(ModelType.THINKING))
        }

    @Test
    fun `openrouter api thinking assignment is captured into byok enabled set and row deleted`() =
        runTest {
            val fixture = Fixture()
            fixture.apiModelPort.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("cred-or"),
                        displayName = "OpenRouter",
                        provider = ApiProvider.OPENROUTER,
                        credentialAlias = "openrouter",
                    ),
                ),
            )
            fixture.apiModelPort.seedConfigurations(
                listOf(
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("cfg-or-1"),
                        apiCredentialsId = ApiCredentialsId("cred-or"),
                        modelId = "openai/gpt-5",
                        displayName = "One",
                    ),
                ),
            )
            seedThinking(fixture.defaultPort, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-or-1")))

            val outcome = fixture.migrate()

            assertEquals(LegacyThinkingSlotMigrationOutcome.CapturedAndDeleted, outcome)
            assertEquals(setOf("cfg-or-1"), fixture.byokPort.getState().enabledConfigIds)
            assertNull(fixture.defaultPort.getDefault(ModelType.THINKING))
        }

    @Test
    fun `non-openrouter api thinking assignment needs no capture but row is still deleted`() =
        runTest {
            val fixture = Fixture()
            fixture.apiModelPort.seedCredentials(
                listOf(
                    ApiCredentials(
                        id = ApiCredentialsId("cred-oai"),
                        displayName = "OpenAI",
                        provider = ApiProvider.OPENAI,
                        credentialAlias = "openai",
                    ),
                ),
            )
            fixture.apiModelPort.seedConfigurations(
                listOf(
                    ApiModelConfiguration(
                        id = ApiModelConfigurationId("cfg-oai-1"),
                        apiCredentialsId = ApiCredentialsId("cred-oai"),
                        modelId = "gpt-4o",
                        displayName = "Other provider",
                    ),
                ),
            )
            seedThinking(fixture.defaultPort, DefaultModelTarget.Api(ApiModelConfigurationId("cfg-oai-1")))

            val outcome = fixture.migrate()

            assertEquals(LegacyThinkingSlotMigrationOutcome.CapturedAndDeleted, outcome)
            assertFalse(fixture.byokPort.getState().isSeeded)
            assertEquals(emptySet<String>(), fixture.byokPort.getState().enabledConfigIds)
            assertNull(fixture.defaultPort.getDefault(ModelType.THINKING))
        }

    @Test
    fun `local thinking assignment is captured into local enabled set and row deleted`() =
        runTest {
            val fixture = Fixture()
            seedThinking(fixture.defaultPort, DefaultModelTarget.Local(LocalModelConfigurationId("local-1")))

            val outcome = fixture.migrate()

            assertEquals(LegacyThinkingSlotMigrationOutcome.CapturedAndDeleted, outcome)
            assertEquals(setOf("local-1"), fixture.localPort.getState().enabledConfigIds)
            assertNull(fixture.defaultPort.getDefault(ModelType.THINKING))
        }

    @Test
    fun `second run with no thinking row is a no-op`() =
        runTest {
            val fixture = Fixture()
            seedThinking(fixture.defaultPort, DefaultModelTarget.Provided("catalog-thinking"))
            fixture.migrate()
            val stateAfterFirst = fixture.providedPort.getState()

            val outcome = fixture.migrate()

            assertEquals(LegacyThinkingSlotMigrationOutcome.NoThinkingRow, outcome)
            assertEquals(stateAfterFirst, fixture.providedPort.getState())
        }

    @Test
    fun `blank local config id leaves thinking row in place for retry`() =
        runTest {
            // A blank Provided catalog id cannot be constructed
            // (DefaultModelTarget.Provided requires non-blank), so the
            // blank-local-config path exercises the same InvalidModelId
            // mapping (m-2).
            val fixture = Fixture()
            seedThinking(fixture.defaultPort, DefaultModelTarget.Local(LocalModelConfigurationId(" ")))

            val outcome = fixture.migrate()

            assertEquals(LegacyThinkingSlotMigrationOutcome.NoTargetLeftInPlace, outcome)
            assertNotNull(fixture.defaultPort.getDefault(ModelType.THINKING))
        }

    @Test
    fun `capture failure leaves the thinking row in place for retry`() =
        runTest {
            val fixture = Fixture()
            fixture.providedPort.failure = IOException("allowlist store unavailable")
            seedThinking(fixture.defaultPort, DefaultModelTarget.Provided("catalog-thinking"))

            assertFailsWith<IOException> { fixture.migrate() }

            assertNotNull(fixture.defaultPort.getDefault(ModelType.THINKING))
        }
}
