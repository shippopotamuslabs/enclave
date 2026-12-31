package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.usecase.chat.ChatInferenceRequestPreparer
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.EndpointProbeResult
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.DecisionConfigId
import com.browntowndev.enclave.domain.model.telemetry.DecisionPinning
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.DocumentPathVerdict
import com.browntowndev.enclave.domain.model.telemetry.EntitlementStateKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1354: turn preparation traces the exact inputs that routed the
 * document path, and a tracing failure never fails the turn.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DecisionTracingTest {
    private suspend fun prepare(preparer: ChatInferenceRequestPreparer) =
        preparer(
            prompt = "export this conversation as a markdown artifact",
            chatId = ChatId("chat-1"),
            userMessageId = MessageId("user"),
            assistantMessageId = MessageId("assistant"),
            modelType = ModelType.DEFAULT,
        )

    @Test
    fun `settled entitled reachable turn traces inputs and verdict with one correlation`() =
        runTest {
            val telemetry = FakeTelemetry()
            prepare(
                chatInferencePreparer(
                    ChatInferencePreparerCoreParams(
                        entitlementPort = FakeEntitlementPort(EntitlementState.Entitled()),
                        monotonicToolActivation = FakeMonotonicToolActivationPort(),
                    ),
                    ChatInferencePreparerOptionalParams(telemetry = telemetry),
                ),
            )

            val inputs =
                telemetry.emittedDecisionTraceOutcomes.single { it.point == DecisionTracePoint.TURN_INPUTS }
            assertEquals(true, inputs.settled)
            assertEquals(EntitlementStateKind.ENTITLED, inputs.entitlementStateKind)
            assertEquals(CacAccess.Live, inputs.cacAccess)
            assertEquals(EndpointProbeResult.REACHABLE_LIVE, inputs.probeResult)
            assertEquals(DecisionConfigId("api-model"), inputs.configId)
            assertEquals(TelemetryModelId("test-model"), inputs.modelId)
            assertEquals(false, inputs.isLocal)
            assertNotNull(inputs.correlationId)
            assertTrue(
                Regex("^[A-Z0-9]{4}-[A-Z0-9]{4}$").matches(inputs.correlationId!!.value),
                "correlation id must use XXXX-XXXX format, got ${inputs.correlationId}",
            )

            val verdict =
                telemetry.emittedDecisionTraceOutcomes.single { it.point == DecisionTracePoint.TURN_VERDICT }
            assertEquals(DocumentPathVerdict.CAC_DOCUMENT_PATH, verdict.verdict)
            assertEquals(DecisionPinning.NONE, verdict.pinning)
            assertEquals(inputs.correlationId, verdict.correlationId)
        }

    @Test
    fun `unsettled error turn traces the docgen verdict`() =
        runTest {
            val telemetry = FakeTelemetry()
            prepare(
                chatInferencePreparer(
                    ChatInferencePreparerCoreParams(
                        entitlementPort = FakeEntitlementPort(EntitlementState.Error),
                        monotonicToolActivation = FakeMonotonicToolActivationPort(),
                    ),
                    ChatInferencePreparerOptionalParams(telemetry = telemetry),
                ),
            )

            val inputs =
                telemetry.emittedDecisionTraceOutcomes.single { it.point == DecisionTracePoint.TURN_INPUTS }
            assertNull(inputs.probeResult, "non-Live turns must not probe the endpoint")

            val verdict =
                telemetry.emittedDecisionTraceOutcomes.single { it.point == DecisionTracePoint.TURN_VERDICT }
            assertEquals(DocumentPathVerdict.DOCGEN_PATH, verdict.verdict)
        }

    // ENC-1356: an unconfirmed probe failure fails open to the CAC path.
    @Test
    fun `unconfirmed probe failure fails open to the cac verdict`() =
        runTest {
            val telemetry = FakeTelemetry()
            prepare(
                chatInferencePreparer(
                    ChatInferencePreparerCoreParams(
                        entitlementPort = FakeEntitlementPort(EntitlementState.Entitled()),
                        monotonicToolActivation = FakeMonotonicToolActivationPort(),
                    ),
                    ChatInferencePreparerOptionalParams(
                        telemetry = telemetry,
                        probeResultOverride = EndpointProbeResult.UNREACHABLE_LIVE,
                    ),
                ),
            )

            val inputs =
                telemetry.emittedDecisionTraceOutcomes.single { it.point == DecisionTracePoint.TURN_INPUTS }
            assertEquals(EndpointProbeResult.UNREACHABLE_LIVE, inputs.probeResult)
            val verdict =
                telemetry.emittedDecisionTraceOutcomes.single { it.point == DecisionTracePoint.TURN_VERDICT }
            assertEquals(DocumentPathVerdict.CAC_DOCUMENT_PATH, verdict.verdict)
        }

    // ENC-1356: a confirmed-down verdict fails turn preparation loudly;
    // TURN_INPUTS still traces the confirmed probe result. The failed
    // turn must leave the monotonic activation store unchanged, so it
    // never pins the chat from intent names it never got to use.
    @Test
    fun `confirmed down probe verdict fails turn preparation`() =
        runTest {
            val telemetry = FakeTelemetry()
            val store = FakeMonotonicToolActivationPort()
            org.junit.jupiter.api.assertThrows<com.browntowndev.enclave.domain.model.cac.CacEnvironmentUnconfirmedException> {
                prepare(
                    chatInferencePreparer(
                        ChatInferencePreparerCoreParams(
                            entitlementPort = FakeEntitlementPort(EntitlementState.Entitled()),
                            monotonicToolActivation = store,
                        ),
                        ChatInferencePreparerOptionalParams(
                            telemetry = telemetry,
                            probeResultOverride = EndpointProbeResult.UNREACHABLE_CONFIRMED_LIVE,
                        ),
                    ),
                )
            }

            assertTrue(store.activatedNames(ChatId("chat-1")).isEmpty())
            val inputs =
                telemetry.emittedDecisionTraceOutcomes.single { it.point == DecisionTracePoint.TURN_INPUTS }
            assertEquals(EndpointProbeResult.UNREACHABLE_CONFIRMED_LIVE, inputs.probeResult)
        }

    @Test
    fun `emission failure does not fail turn preparation`() =
        runTest {
            val telemetry = FakeTelemetry().apply { emitFailure = RuntimeException("telemetry down") }
            val result =
                prepare(
                    chatInferencePreparer(
                        ChatInferencePreparerCoreParams(
                            entitlementPort = FakeEntitlementPort(EntitlementState.Entitled()),
                            monotonicToolActivation = FakeMonotonicToolActivationPort(),
                        ),
                        ChatInferencePreparerOptionalParams(telemetry = telemetry),
                    ),
                )

            assertTrue(result.options.toolCatalog.isNotEmpty())
        }
}
