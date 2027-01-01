package com.browntowndev.enclave.application.services.cac

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.usecase.cac.CacCodingToolExecutor
import com.browntowndev.enclave.application.usecase.cac.CacProgressOutcome
import com.browntowndev.enclave.application.usecase.cac.CacSessionProgressUseCase
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacEffectiveEndpointPort
import com.browntowndev.enclave.core.testing.FakeCacPendingStopSchedulerPort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacToolOutcome
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.RunCommandParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.core.testing.FakeEntitlementPort

/**
 * Acceptance pin for ENC-973: a session still PROVISIONING when the
 * lifecycle service's initial poll window expires is usable again through
 * background progress write-back — no reattach, no reopen.
 */
@DisplayName("CacProvisioningContinuation")
class CacProvisioningContinuationTest {
    @Test
    fun `usable after the initial provisioning window via progress write-back`() =
        runTest {
            val store = FakeCacChatBindingStorePort()
            val sessionPort = FakeCacSessionPort()
            val settingsPort = FakeSettingsPort()
            settingsPort.seed(
                SettingsData(
                    cacConfig = CacConfig(),
                    cacPasswordPresent = true,
                ),
            )
            sessionPort.createStatus = CacSessionStatus.PROVISIONING
            // Five getState responses report PROVISIONING — exactly the
            // short-lived poll budget below — then the fake settles RUNNING.
            sessionPort.provisioningGetStateResponses = 5
            sessionPort.settledStatus = CacSessionStatus.RUNNING
            val lifecycle =
                CacSessionLifecycleService(
                    sessionPort,
                    store,
                    FakeCacEffectiveEndpointPort(endpointUrl = "https://daemon.example.com/mcp"),
                    FakeCacPendingStopSchedulerPort(),
                    CacSessionArtifactPull(
                        scheduler = com.browntowndev.enclave.core.testing.FakeCacArtifactIngestSchedulerPort(),
                        ingestArtifacts = testIngestArtifactsUseCase(),
                        messagePort = com.browntowndev.enclave.core.testing.FakeMessagePort(),
                    ),
                    LivingContractWriter(
                        sessionPort,
                        emptyEditContextUseCase(),
                        com.browntowndev.enclave.core.testing.FakeTelemetry(),
                        com.browntowndev.enclave.domain.util.SystemClock(),
                    ),
                    pollIntervalMs = 10L,
                    pollTimeoutMs = 50L,
                ) { TEST_NOW }

            val created = lifecycle.createAndBind("chat-1", environment = "stratum", project = "enclave")

            assertEquals(CacSessionStatus.PROVISIONING, created.status)
            assertEquals(CacSessionStatus.PROVISIONING, store.stored("chat-1")!!.status)

            // Background progress polling observes the live daemon state and
            // writes the refresh back onto the stored binding.
            val progress =
                CacSessionProgressUseCase(store, sessionPort, lifecycle, TestClock(initialTime = TEST_NOW + 2_000L))
            val outcome = progress.checkOnce("chat-1")

            assertEquals(CacProgressOutcome.Ongoing(detail = "Session running"), outcome)
            assertEquals(CacSessionStatus.RUNNING, store.stored("chat-1")!!.status)

            // The coding tools now run against the same session: no
            // reattach and no second create.
            val executor =
                CacCodingToolExecutor(
                    sessionPort,
                    store,
                    settingsPort,
                    lifecycle,
                    FakeEntitlementPort(
                        com.browntowndev.enclave.domain.model.entitlement.EntitlementState.Entitled(),
                    ),
                )
            val result =
                executor.execute(
                    ToolCallRequest(
                        toolName = ToolDefinition.RUN_COMMAND.name,
                        argumentsJson = """{"command":"ls"}""",
                        provider = "test",
                        modelType = ModelType.DEFAULT,
                        chatId = ChatId("chat-1"),
                        parameters = RunCommandParams(command = "ls"),
                    ),
                )

            assertTrue(result is CacToolOutcome.CommandCompleted, result.toString())
            assertEquals(1, sessionPort.calls.count { it == "createSession" }, sessionPort.calls.toString())
        }

    private fun emptyEditContextUseCase() =
        com.browntowndev.enclave.application.usecase.library.BuildLivingDocumentEditContextUseCase(
            com.browntowndev.enclave.application.usecase.library.GetAttachedLibraryDocumentUseCase(
                com.browntowndev.enclave.core.testing.FakeLibraryItemPort(),
            ),
            com.browntowndev.enclave.core.testing.FakeLibraryItemStatePort(),
        )

    private companion object {
        const val TEST_NOW = 1_000L
    }
}
