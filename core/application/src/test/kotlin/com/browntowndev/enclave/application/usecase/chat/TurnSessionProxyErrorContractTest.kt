package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.TurnFailureKind
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1305: every code in the inference-proxy error contract (server source
 * of truth: `INFERENCE_PROXY_ERROR_CODES` in
 * `functions/src/inference/inferenceProxyContract.ts`) must terminate the
 * turn as Failed carrying that code's classified kind — never Finished,
 * never a silent settle with no visible failure kind. A code added to the
 * server contract must be added here or this enumeration fails loudly.
 */
class TurnSessionProxyErrorContractTest {
    private data class ContractCase(
        val status: Int,
        val code: String,
        val expectedKind: ChatInferenceFailureKind,
    )

    private val contractCases =
        listOf(
            ContractCase(401, "unauthenticated", ChatInferenceFailureKind.UNAUTHENTICATED),
            ContractCase(403, "entitlement_required", ChatInferenceFailureKind.ENTITLEMENT_REQUIRED),
            ContractCase(403, "provided_key_not_provisioned", ChatInferenceFailureKind.KEY_NOT_PROVISIONED),
            ContractCase(429, "rate_limited", ChatInferenceFailureKind.RATE_LIMITED),
            ContractCase(400, "invalid_request", ChatInferenceFailureKind.INVALID_REQUEST),
            ContractCase(404, "provided_model_not_found", ChatInferenceFailureKind.PROVIDED_MODEL_NOT_FOUND),
            ContractCase(404, "byok_model_not_found", ChatInferenceFailureKind.BYOK_MODEL_NOT_FOUND),
            ContractCase(500, "byok_key_unreadable", ChatInferenceFailureKind.BYOK_KEY_UNREADABLE),
            ContractCase(401, "byok_key_rejected", ChatInferenceFailureKind.BYOK_KEY_REJECTED),
            ContractCase(405, "method_not_allowed", ChatInferenceFailureKind.INVALID_REQUEST),
            ContractCase(502, "provided_upstream_error", ChatInferenceFailureKind.PROVIDED_UPSTREAM_ERROR),
            ContractCase(502, "byok_upstream_error", ChatInferenceFailureKind.BYOK_UPSTREAM_ERROR),
            ContractCase(500, "internal", ChatInferenceFailureKind.AGENT_INTERNAL),
            ContractCase(402, "allowance_exceeded", ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED),
            ContractCase(404, "credential_not_found", ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED),
        )

    @Test
    fun `every proxy contract code settles Failed with its classified kind visible`() =
        runTest {
            contractCases.forEach { case ->
                val session = started(MemoryTurnSteerPort())
                session.start()
                session.execute {
                    applyGenerationState(
                        MessageGenerationState.Failed(
                            ProvidedInferenceException.Upstream(case.status, case.code),
                            ModelType.DEFAULT,
                        ),
                    )
                }
                val outcome = (session.phaseFor(defaultAssistantMessageId) as TurnPhase.Terminal).outcome
                assertTrue(outcome is TurnOutcome.Failed, "code=${case.code} outcome=$outcome")
                assertEquals(
                    TurnFailureKind.Classified(case.expectedKind),
                    (outcome as TurnOutcome.Failed).failureKind,
                    "code=${case.code}",
                )
                val snapshot = session.currentSnapshot().messages.getValue(defaultAssistantMessageId)
                assertEquals(MessageState.FAILED, snapshot.messageState, "code=${case.code}")
                assertEquals(case.expectedKind, snapshot.failureKind, "code=${case.code}")
            }
        }

    @Test
    fun `provided_model_not_found through the agent-loop wrapper settles Failed with its kind`() =
        runTest {
            // The real Rust-loop chain shape: AgentLoopEvent.Failed carries an
            // AgentFailureException (PROVIDER_UNAVAILABLE for a permanent
            // ModelApiUnavailable terminal) wrapping the typed proxy error.
            val session = started(MemoryTurnSteerPort())
            session.start()
            val error =
                AgentFailureException(
                    kind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
                    message = "Model API unavailable",
                    cause = ProvidedInferenceException.Upstream(404, "provided_model_not_found"),
                )
            session.execute {
                applyGenerationState(MessageGenerationState.Failed(error, ModelType.DEFAULT))
            }
            val outcome = (session.phaseFor(defaultAssistantMessageId) as TurnPhase.Terminal).outcome
            assertEquals(
                TurnOutcome.Failed(
                    TurnFailureKind.Classified(ChatInferenceFailureKind.PROVIDED_MODEL_NOT_FOUND),
                    (outcome as TurnOutcome.Failed).correlationId,
                ),
                outcome,
            )
            val snapshot = session.currentSnapshot().messages.getValue(defaultAssistantMessageId)
            assertEquals(ChatInferenceFailureKind.PROVIDED_MODEL_NOT_FOUND, snapshot.failureKind)
            assertEquals("PROVIDED_MODEL_NOT_FOUND", snapshot.failureKindCode)
        }

    @Test
    fun `unknown proxy code still settles Failed with a generic visible kind`() =
        runTest {
            val session = started(MemoryTurnSteerPort())
            session.start()
            session.execute {
                applyGenerationState(
                    MessageGenerationState.Failed(
                        ProvidedInferenceException.Upstream(500, "some_future_code"),
                        ModelType.DEFAULT,
                    ),
                )
            }
            val outcome = (session.phaseFor(defaultAssistantMessageId) as TurnPhase.Terminal).outcome
            assertTrue(outcome is TurnOutcome.Failed, "outcome=$outcome")
            val snapshot = session.currentSnapshot().messages.getValue(defaultAssistantMessageId)
            assertEquals(MessageState.FAILED, snapshot.messageState)
            assertEquals(ChatInferenceFailureKind.UNKNOWN, snapshot.failureKind)
        }

    @Test
    fun `clean stream end without terminal state settles Failed with visible transport kind`() =
        runTest {
            val session = started(MemoryTurnSteerPort())
            session.start()
            session.execute {
                applyGenerationState(MessageGenerationState.Processing(ModelType.DEFAULT))
            }
            val outcome = (session.phaseFor(defaultAssistantMessageId) as TurnPhase.Terminal).outcome
            assertEquals(
                TurnOutcome.Failed(TurnFailureKind.StreamEndedWithoutTerminal),
                outcome,
            )
            val snapshot = session.currentSnapshot().messages.getValue(defaultAssistantMessageId)
            assertEquals(MessageState.FAILED, snapshot.messageState)
            assertEquals(ChatInferenceFailureKind.TRANSPORT_FAILURE, snapshot.failureKind)
            assertEquals("TRANSPORT_FAILURE", snapshot.failureKindCode)
        }
}
