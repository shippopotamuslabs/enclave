package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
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
    private lateinit var entitlement: FakeEntitlementPort
    private lateinit var gate: CacCodingToolGate

    @BeforeEach
    fun setup() {
        lifecycle = FakeCacSessionLifecyclePort()
        entitlement = FakeEntitlementPort(EntitlementState.Entitled())
        gate = CacCodingToolGate(lifecycle, entitlement)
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
    fun `malformed start arguments soft-fail invalid_argument and create nothing`() =
        runTest {
            val decision =
                gate.intercept(
                    call("start_coding_session", """{"environment":"""),
                    ChatId("chat-1"),
                )

            assertEquals("invalid_argument", errorCodeOf(decision))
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
    fun `first start creates the session and reports placement without session id`() =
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
                    entitlement,
                    livingDocumentEditContext = { throw IllegalStateException("decrypt failed") },
                )

            val decision = failingGate.intercept(call("start_coding_session"), ChatId("chat-1"))

            assertTrue(decision is CacCodingToolGate.Decision.Handled)
            assertEquals(null, lifecycle.lastLivingDocumentContext)
        }

    @Test
    fun `later start with an existing binding still creates the session`() =
        runTest {
            seedBinding(status = CacSessionStatus.STOPPED)

            val decision = gate.intercept(call("start_coding_session"), ChatId("chat-1"))

            assertTrue(decision is CacCodingToolGate.Decision.Handled)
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
    fun `list_coding_environments passes through with no binding`() =
        runTest {
            val decision = gate.intercept(call("list_coding_environments"), ChatId("chat-1"))

            assertEquals(CacCodingToolGate.Decision.PassThrough, decision)
        }

    @Test
    fun `list_coding_environments passes through while provisioning`() =
        runTest {
            seedBinding(status = CacSessionStatus.PROVISIONING)

            val decision = gate.intercept(call("list_coding_environments"), ChatId("chat-1"))

            assertEquals(CacCodingToolGate.Decision.PassThrough, decision)
        }

    @Test
    fun `list_coding_environments passes through with a terminal binding`() =
        runTest {
            seedBinding(status = CacSessionStatus.DONE)

            val decision = gate.intercept(call("list_coding_environments"), ChatId("chat-1"))

            assertEquals(CacCodingToolGate.Decision.PassThrough, decision)
        }

    @Test
    fun `list_session_checkpoints passes through without binding, while provisioning, or terminal`() =
        runTest {
            assertEquals(
                CacCodingToolGate.Decision.PassThrough,
                gate.intercept(call("list_session_checkpoints"), ChatId("chat-1")),
            )
            seedBinding(status = CacSessionStatus.PROVISIONING)
            assertEquals(
                CacCodingToolGate.Decision.PassThrough,
                gate.intercept(call("list_session_checkpoints"), ChatId("chat-1")),
            )
            seedBinding(status = CacSessionStatus.STOPPED)
            assertEquals(
                CacCodingToolGate.Decision.PassThrough,
                gate.intercept(call("list_session_checkpoints"), ChatId("chat-1")),
            )
        }

    @Test
    fun `start forwards branch and checkpoint_id and rejects malformed values`() =
        runTest {
            val bad =
                gate.intercept(
                    call("start_coding_session", """{"checkpoint_id":123}"""),
                    ChatId("chat-1"),
                )
            assertEquals("invalid_argument", errorCodeOf(bad))
            assertFalse(lifecycle.calls.any { it.startsWith("createAndBind") })

            val ok =
                gate.intercept(
                    call(
                        "start_coding_session",
                        """{"environment":"stratum","project":"enclave","branch":"feat/a","checkpoint_id":"chk-7"}""",
                    ),
                    ChatId("chat-1"),
                )
            assertTrue(ok is CacCodingToolGate.Decision.Handled)
            assertEquals("feat/a", lifecycle.lastBranch)
            assertEquals("chk-7", lifecycle.lastCheckpointId)
        }

    @Test
    fun `start surfaces checkpoint_expired with expiry date and checkpoint_restore_failed without fallback`() =
        runTest {
            lifecycle.createAndBindFailure =
                CacRemoteException.CheckpointExpired(
                    checkpointId = "chk-exp",
                    expiresAt = "2027-01-01T00:00:00Z",
                )
            val expiredDecision =
                gate.intercept(
                    call("start_coding_session", """{"checkpoint_id":"chk-exp"}"""),
                    ChatId("chat-1"),
                )
            assertEquals("checkpoint_expired", errorCodeOf(expiredDecision))
            assertTrue((expiredDecision as CacCodingToolGate.Decision.SoftFail).resultJson.contains("2027-01-01T00:00:00Z"))

            lifecycle.createAndBindFailure =
                CacRemoteException.CheckpointRestoreFailed(
                    checkpointId = "chk-fail",
                    detail = "fork unavailable",
                )
            val failedDecision =
                gate.intercept(
                    call("start_coding_session", """{"checkpoint_id":"chk-fail"}"""),
                    ChatId("chat-1"),
                )
            assertEquals("checkpoint_restore_failed", errorCodeOf(failedDecision))
            assertTrue((failedDecision as CacCodingToolGate.Decision.SoftFail).resultJson.contains("fork unavailable"))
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
            lifecycle.stopResult =
                com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult(
                    checkpointId = "chk-gate-1",
                    expiresAt = "2027-02-01T00:00:00Z",
                )

            val decision = gate.intercept(call("stop_coding_session"), ChatId("chat-1"))

            val handled = decision as CacCodingToolGate.Decision.Handled
            val result = Json.parseToJsonElement(handled.resultJson).jsonObject
            assertEquals(true, result["ok"]?.jsonPrimitive?.contentOrNull?.toBoolean())
            assertEquals(true, result["stopped"]?.jsonPrimitive?.contentOrNull?.toBoolean())
            assertEquals("chk-gate-1", result["checkpoint_id"]?.jsonPrimitive?.contentOrNull)
            assertEquals("2027-02-01T00:00:00Z", result["expires_at"]?.jsonPrimitive?.contentOrNull)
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
    fun `stop checkpoint DaemonError surfaces coding_daemon_error`() =
        runTest {
            seedBinding()
            // Stop-stage knob (ENC-1492): the real DaemonError leaves DONE recorded.
            lifecycle.completeAndStopStopFailure = CacRemoteException.DaemonError("checkpoint_capture_failed")

            val decision = gate.intercept(call("stop_coding_session"), ChatId("chat-1"))

            assertEquals("coding_daemon_error", errorCodeOf(decision))
        }

    @Test
    fun `start soft-fails when the user is signed out`() =
        runTest {
            entitlement.setEntitlementState(EntitlementState.SignedOut)

            val decision = gate.intercept(call("start_coding_session"), ChatId("chat-1"))

            assertEquals("cac_not_configured", errorCodeOf(decision))
            assertFalse(lifecycle.calls.any { it.startsWith("createAndBind") })
        }

    @Test
    fun `start soft-fails when the user is not entitled`() =
        runTest {
            entitlement.setEntitlementState(EntitlementState.NotEntitled)

            val decision = gate.intercept(call("start_coding_session"), ChatId("chat-1"))

            assertEquals("cac_not_configured", errorCodeOf(decision))
            assertFalse(lifecycle.calls.any { it.startsWith("createAndBind") })
        }

    @Test
    fun `start soft-fails when entitlement is unknown`() =
        runTest {
            entitlement.setEntitlementState(EntitlementState.Checking)

            val decision = gate.intercept(call("start_coding_session"), ChatId("chat-1"))

            assertEquals("cac_not_configured", errorCodeOf(decision))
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

    // ENC-1319 regression suite (converted from the phase-1 probe): a
    // start whose createAndBind fails must soft-fail, never throw out
    // of intercept and kill the turn.

    @Test
    fun `createAndBind unauthorized soft-fails instead of throwing`() =
        runTest {
            lifecycle.createAndBindFailure = CacRemoteException.Unauthorized

            val decision =
                gate.intercept(
                    call("start_coding_session", """{"environment":"python-documents-data"}"""),
                    ChatId("chat-1"),
                )
            assertEquals("cac_unauthorized", errorCodeOf(decision))
            assertTrue(lifecycle.calls.contains("createAndBind:chat-1"), lifecycle.calls.toString())
        }

    @Test
    fun `createAndBind unreachable soft-fails instead of throwing`() =
        runTest {
            lifecycle.createAndBindFailure = CacRemoteException.Unreachable()

            val decision =
                gate.intercept(call("start_coding_session"), ChatId("chat-1"))

            assertEquals("cac_unreachable", errorCodeOf(decision))
            assertTrue(lifecycle.calls.contains("createAndBind:chat-1"), lifecycle.calls.toString())
        }

}
