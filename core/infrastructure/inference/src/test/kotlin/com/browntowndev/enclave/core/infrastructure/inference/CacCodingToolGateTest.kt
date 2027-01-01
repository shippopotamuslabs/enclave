package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationRequest
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("CacCodingToolGate")
class CacCodingToolGateTest {
    private lateinit var lifecycle: FakeCacSessionLifecyclePort
    private lateinit var confirmation: ScriptedConfirmationPort
    private lateinit var entitlement: FakeEntitlementPort
    private lateinit var gate: CacCodingToolGate

    private class ScriptedConfirmationPort(
        var approved: Boolean,
    ) : OutboundToolConfirmationPort {
        override val pendingRequest: StateFlow<OutboundToolConfirmationRequest?> =
            MutableStateFlow(null)

        var requestCount: Int = 0
            private set

        override suspend fun requestConfirmation(
            chatId: ChatId?,
            toolName: String,
        ): Boolean {
            requestCount++
            return approved
        }

        override fun resolve(
            requestId: String,
            approved: Boolean,
        ) = Unit
    }

    /** Mirrors SuspendedPromptCoordinator semantics: suspends until resolve(). */
    private class SuspendingConfirmationPort : OutboundToolConfirmationPort {
        override val pendingRequest: StateFlow<OutboundToolConfirmationRequest?> =
            MutableStateFlow(null)
        val requested = CompletableDeferred<Unit>()
        private val decision = CompletableDeferred<Boolean>()

        override suspend fun requestConfirmation(
            chatId: ChatId?,
            toolName: String,
        ): Boolean {
            requested.complete(Unit)
            return decision.await()
        }

        override fun resolve(
            requestId: String,
            approved: Boolean,
        ) {
            decision.complete(approved)
        }
    }

    @BeforeEach
    fun setup() {
        lifecycle = FakeCacSessionLifecyclePort()
        confirmation = ScriptedConfirmationPort(approved = true)
        entitlement = FakeEntitlementPort(EntitlementState.Entitled())
        gate = CacCodingToolGate(lifecycle, confirmation, entitlement)
    }

    private fun call(
        name: String,
        argumentsJson: String = "{}",
    ): AgentToolCall = AgentToolCall(callId = "call-1", name = name, argumentsJson = argumentsJson)

    private fun seedBinding(
        status: CacSessionStatus = CacSessionStatus.RUNNING,
        pendingStop: Boolean = false,
    ) {
        lifecycle.seed(
            CacChatBinding(
                chatId = "chat-1",
                sessionId = "session-1",
                daemonUrl = "https://daemon.example.com/mcp",
                environment = "stratum",
                project = "enclave",
                status = status,
                createdAtEpochMs = 100L,
                updatedAtEpochMs = 100L,
                pendingStop = pendingStop,
            ),
        )
    }

    private fun errorCodeOf(decision: CacCodingToolGate.Decision): String? {
        val softFail = decision as? CacCodingToolGate.Decision.SoftFail ?: return null
        return Json
            .parseToJsonElement(softFail.resultJson)
            .jsonObject["error"]
            ?.jsonPrimitive
            ?.contentOrNull
    }

    @Test
    fun `non-coding tools pass through untouched`() =
        runTest {
            val decision = gate.intercept(call("web_search"), ChatId("chat-1"))

            assertEquals(CacCodingToolGate.Decision.PassThrough, decision)
            assertTrue(lifecycle.calls.isEmpty())
        }

    @Test
    fun `first start denied soft-fails and creates nothing`() =
        runTest {
            confirmation.approved = false

            val decision =
                gate.intercept(
                    call("start_coding_session", """{"environment":"stratum"}"""),
                    ChatId("chat-1"),
                )

            assertEquals("coding_session_confirmation_declined", errorCodeOf(decision))
            assertEquals(1, confirmation.requestCount)
            assertFalse(lifecycle.calls.any { it.startsWith("createAndBind") })
        }

    @Test
    fun `malformed start arguments soft-fail invalid_argument and create nothing`() =
        runTest {
            val decision =
                gate.intercept(
                    call("start_coding_session", """{"environment":"""),
                    ChatId("chat-1"),
                )

            assertEquals("invalid_argument", errorCodeOf(decision))
            assertEquals(0, confirmation.requestCount)
            assertFalse(lifecycle.calls.any { it.startsWith("createAndBind") })
        }

    @Test
    fun `non-object start arguments soft-fail invalid_argument and create nothing`() =
        runTest {
            val decision =
                gate.intercept(
                    call("start_coding_session", """[]"""),
                    ChatId("chat-1"),
                )

            assertEquals("invalid_argument", errorCodeOf(decision))
            assertEquals(0, confirmation.requestCount)
            assertFalse(lifecycle.calls.any { it.startsWith("createAndBind") })
        }

    @Test
    fun `non-string environment argument soft-fails invalid_argument and creates nothing`() =
        runTest {
            val decision =
                gate.intercept(
                    call("start_coding_session", """{"environment":123}"""),
                    ChatId("chat-1"),
                )

            assertEquals("invalid_argument", errorCodeOf(decision))
            assertFalse(lifecycle.calls.any { it.startsWith("createAndBind") })
        }

    @Test
    fun `blank project argument soft-fails invalid_argument and creates nothing`() =
        runTest {
            val decision =
                gate.intercept(
                    call("start_coding_session", """{"project":"  "}"""),
                    ChatId("chat-1"),
                )

            assertEquals("invalid_argument", errorCodeOf(decision))
            assertFalse(lifecycle.calls.any { it.startsWith("createAndBind") })
        }

    @Test
    fun `first start approved creates the session and reports placement without session id`() =
        runTest {
            val decision =
                gate.intercept(
                    call("start_coding_session", """{"environment":"stratum","project":"enclave"}"""),
                    ChatId("chat-1"),
                )

            val handled = decision as CacCodingToolGate.Decision.Handled
            val result = Json.parseToJsonElement(handled.resultJson).jsonObject
            assertEquals("running", result["status"]?.jsonPrimitive?.contentOrNull)
            assertEquals("stratum", result["environment"]?.jsonPrimitive?.contentOrNull)
            assertEquals("enclave", result["project"]?.jsonPrimitive?.contentOrNull)
            assertEquals("/workspace", result["workdir"]?.jsonPrimitive?.contentOrNull)
            assertFalse(handled.resultJson.contains("session_id"))
            assertEquals(1, confirmation.requestCount)
            assertTrue(lifecycle.calls.contains("createAndBind:chat-1"))
        }

    @Test
    fun `first start forwards the daemon outbox placement into the result`() =
        runTest {
            lifecycle.createOutboxDir = "outbox"
            lifecycle.createOutboxGuidance = "Leave finished deliverables in outbox/."

            val decision =
                gate.intercept(
                    call("start_coding_session", """{"environment":"stratum","project":"enclave"}"""),
                    ChatId("chat-1"),
                )

            val handled = decision as CacCodingToolGate.Decision.Handled
            val result = Json.parseToJsonElement(handled.resultJson).jsonObject
            assertEquals("outbox", result["outbox_dir"]?.jsonPrimitive?.contentOrNull)
            assertEquals(
                "Leave finished deliverables in outbox/.",
                result["outbox_guidance"]?.jsonPrimitive?.contentOrNull,
            )
        }

    @Test
    fun `start passes living document edit context for the attached item`() =
        runTest {
            val context =
                com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext(
                    replacesItemId = "living-doc-1",
                    currentStateJson = """{"balance":10}""",
                    schemaJson = """{"version":1,"keys":{}}""",
                )
            val contextGate =
                CacCodingToolGate(
                    lifecycle,
                    confirmation,
                    entitlement,
                    livingDocumentEditContext = { context },
                )

            val decision = contextGate.intercept(call("start_coding_session"), ChatId("chat-1"))

            assertTrue(decision is CacCodingToolGate.Decision.Handled)
            assertEquals(context, lifecycle.lastLivingDocumentContext)
        }

    @Test
    fun `start with failing edit context resolver falls back to new document session`() =
        runTest {
            val failingGate =
                CacCodingToolGate(
                    lifecycle,
                    confirmation,
                    entitlement,
                    livingDocumentEditContext = { throw IllegalStateException("decrypt failed") },
                )

            val decision = failingGate.intercept(call("start_coding_session"), ChatId("chat-1"))

            assertTrue(decision is CacCodingToolGate.Decision.Handled)
            assertEquals(null, lifecycle.lastLivingDocumentContext)
        }

    @Test
    fun `later start with an existing binding skips confirmation`() =
        runTest {
            seedBinding(status = CacSessionStatus.STOPPED)

            val decision = gate.intercept(call("start_coding_session"), ChatId("chat-1"))

            assertTrue(decision is CacCodingToolGate.Decision.Handled)
            assertEquals(0, confirmation.requestCount)
        }

    @Test
    fun `other coding tools without a binding soft-fail no_active_coding_session`() =
        runTest {
            val decision = gate.intercept(call("run_command", """{"command":"ls"}"""), ChatId("chat-1"))

            assertEquals("no_active_coding_session", errorCodeOf(decision))
        }

    @Test
    fun `other coding tools with a terminal binding soft-fail no_active_coding_session`() =
        runTest {
            seedBinding(status = CacSessionStatus.DONE)

            val decision = gate.intercept(call("read_file", """{"path":"a.kt"}"""), ChatId("chat-1"))

            assertEquals("no_active_coding_session", errorCodeOf(decision))
        }

    @Test
    fun `other coding tools with a tombstoned binding soft-fail no_active_coding_session`() =
        runTest {
            seedBinding(pendingStop = true)

            val decision = gate.intercept(call("list_processes"), ChatId("chat-1"))

            assertEquals("no_active_coding_session", errorCodeOf(decision))
        }

    @Test
    fun `other coding tools while provisioning soft-fail retryably`() =
        runTest {
            seedBinding(status = CacSessionStatus.PROVISIONING)

            val decision = gate.intercept(call("run_command", """{"command":"ls"}"""), ChatId("chat-1"))

            assertEquals("coding_session_provisioning", errorCodeOf(decision))
        }

    @Test
    fun `coding_session_status passes through while provisioning`() =
        runTest {
            seedBinding(status = CacSessionStatus.PROVISIONING)

            val decision = gate.intercept(call("coding_session_status"), ChatId("chat-1"))

            assertEquals(CacCodingToolGate.Decision.PassThrough, decision)
        }

    @Test
    fun `coding_session_status with a terminal binding soft-fails no_active_coding_session`() =
        runTest {
            seedBinding(status = CacSessionStatus.DONE)

            val decision = gate.intercept(call("coding_session_status"), ChatId("chat-1"))

            assertEquals("no_active_coding_session", errorCodeOf(decision))
        }

    @Test
    fun `coding_session_status without a binding soft-fails no_active_coding_session`() =
        runTest {
            val decision = gate.intercept(call("coding_session_status"), ChatId("chat-1"))

            assertEquals("no_active_coding_session", errorCodeOf(decision))
        }

    @Test
    fun `list_coding_environments passes through with no binding and never asks confirmation`() =
        runTest {
            val decision = gate.intercept(call("list_coding_environments"), ChatId("chat-1"))

            assertEquals(CacCodingToolGate.Decision.PassThrough, decision)
            assertEquals(0, confirmation.requestCount)
        }

    @Test
    fun `list_coding_environments passes through while provisioning`() =
        runTest {
            seedBinding(status = CacSessionStatus.PROVISIONING)

            val decision = gate.intercept(call("list_coding_environments"), ChatId("chat-1"))

            assertEquals(CacCodingToolGate.Decision.PassThrough, decision)
            assertEquals(0, confirmation.requestCount)
        }

    @Test
    fun `list_coding_environments passes through with a terminal binding`() =
        runTest {
            seedBinding(status = CacSessionStatus.DONE)

            val decision = gate.intercept(call("list_coding_environments"), ChatId("chat-1"))

            assertEquals(CacCodingToolGate.Decision.PassThrough, decision)
            assertEquals(0, confirmation.requestCount)
        }

    @Test
    fun `stop during provisioning is handled and records completeAndStop`() =
        runTest {
            seedBinding(status = CacSessionStatus.PROVISIONING)

            val decision = gate.intercept(call("stop_coding_session"), ChatId("chat-1"))

            assertTrue(decision is CacCodingToolGate.Decision.Handled)
            assertTrue(lifecycle.calls.contains("completeAndStop:chat-1"), lifecycle.calls.toString())
        }

    @Test
    fun `other coding tools with an active binding pass through`() =
        runTest {
            seedBinding()

            val decision = gate.intercept(call("run_command", """{"command":"ls"}"""), ChatId("chat-1"))

            assertEquals(CacCodingToolGate.Decision.PassThrough, decision)
        }

    @Test
    fun `stop completes and stops the active session`() =
        runTest {
            seedBinding()

            val decision = gate.intercept(call("stop_coding_session"), ChatId("chat-1"))

            val handled = decision as CacCodingToolGate.Decision.Handled
            val result = Json.parseToJsonElement(handled.resultJson).jsonObject
            assertEquals(true, result["ok"]?.jsonPrimitive?.contentOrNull?.toBoolean())
            assertEquals(true, result["stopped"]?.jsonPrimitive?.contentOrNull?.toBoolean())
            assertTrue(lifecycle.calls.contains("completeAndStop:chat-1"))
        }

    @Test
    fun `stop without a binding soft-fails as no active session`() =
        runTest {
            val decision = gate.intercept(call("stop_coding_session"), ChatId("chat-1"))

            assertEquals("no_active_coding_session", errorCodeOf(decision))
            assertFalse(lifecycle.calls.contains("completeAndStop:chat-1"))
        }

    @Test
    fun `stop failure surfaces the typed soft failure`() =
        runTest {
            seedBinding()
            lifecycle.completeAndStopFailure = CacRemoteException.Unauthorized

            val decision = gate.intercept(call("stop_coding_session"), ChatId("chat-1"))

            assertEquals("cac_unauthorized", errorCodeOf(decision))
        }

    @Test
    fun `start soft-fails when the user is signed out`() =
        runTest {
            entitlement.setEntitlementState(EntitlementState.SignedOut)

            val decision = gate.intercept(call("start_coding_session"), ChatId("chat-1"))

            assertEquals("cac_not_configured", errorCodeOf(decision))
            assertEquals(0, confirmation.requestCount)
            assertFalse(lifecycle.calls.any { it.startsWith("createAndBind") })
        }

    @Test
    fun `start soft-fails when the user is not entitled`() =
        runTest {
            entitlement.setEntitlementState(EntitlementState.NotEntitled)

            val decision = gate.intercept(call("start_coding_session"), ChatId("chat-1"))

            assertEquals("cac_not_configured", errorCodeOf(decision))
            assertEquals(0, confirmation.requestCount)
            assertFalse(lifecycle.calls.any { it.startsWith("createAndBind") })
        }

    @Test
    fun `start soft-fails when entitlement is unknown`() =
        runTest {
            entitlement.setEntitlementState(EntitlementState.Checking)

            val decision = gate.intercept(call("start_coding_session"), ChatId("chat-1"))

            assertEquals("cac_not_configured", errorCodeOf(decision))
            assertEquals(0, confirmation.requestCount)
            assertFalse(lifecycle.calls.any { it.startsWith("createAndBind") })
        }

    @Test
    fun `chat end completes and stops the session`() =
        runTest {
            seedBinding()

            gate.onChatEnd(ChatId("chat-1"))

            assertTrue(lifecycle.calls.contains("completeAndStop:chat-1"))
        }

    @Test
    fun `terminal error fails and stops the session`() =
        runTest {
            seedBinding()

            gate.onTerminalError(ChatId("chat-1"))

            assertTrue(lifecycle.calls.contains("failAndStop:chat-1"))
        }

    // ENC-1319 regression suite (converted from the phase-1 probe): an
    // approved start whose createAndBind fails must soft-fail like deny,
    // never throw out of intercept and kill the turn.

    @Test
    fun `approve then createAndBind unauthorized soft-fails instead of throwing`() =
        runTest {
            val suspending = SuspendingConfirmationPort()
            val approvingGate = CacCodingToolGate(lifecycle, suspending, entitlement)
            lifecycle.createAndBindFailure = CacRemoteException.Unauthorized

            val pending =
                async {
                    approvingGate.intercept(
                        call("start_coding_session", """{"environment":"python-documents-data"}"""),
                        ChatId("chat-1"),
                    )
                }
            suspending.requested.await()
            suspending.resolve("req-1", approved = true)

            val decision = pending.await()
            assertEquals("cac_unauthorized", errorCodeOf(decision))
            assertTrue(lifecycle.calls.contains("createAndBind:chat-1"), lifecycle.calls.toString())
        }

    @Test
    fun `approve then createAndBind unreachable soft-fails instead of throwing`() =
        runTest {
            lifecycle.createAndBindFailure = CacRemoteException.Unreachable()

            val decision =
                gate.intercept(call("start_coding_session"), ChatId("chat-1"))

            assertEquals("cac_unreachable", errorCodeOf(decision))
            assertTrue(lifecycle.calls.contains("createAndBind:chat-1"), lifecycle.calls.toString())
        }

    @Test
    fun `stop during the approval wait cancels cleanly with no soft-fail conversion`() =
        runTest {
            val suspending = SuspendingConfirmationPort()
            val waitingGate = CacCodingToolGate(lifecycle, suspending, entitlement)

            val pending =
                async {
                    waitingGate.intercept(
                        call("start_coding_session", """{"environment":"python-documents-data"}"""),
                        ChatId("chat-1"),
                    )
                }
            suspending.requested.await()

            pending.cancel()
            val outcome = runCatching { pending.await() }

            assertTrue(
                outcome.exceptionOrNull() is CancellationException,
                "expected CancellationException, got $outcome",
            )
            assertTrue(pending.isCancelled)
            assertFalse(lifecycle.calls.any { it.startsWith("createAndBind") })
        }
}
