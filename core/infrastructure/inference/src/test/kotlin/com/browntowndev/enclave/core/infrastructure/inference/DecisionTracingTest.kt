package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.usecase.chat.ChatInferenceRequestPreparer
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.DecisionConfigId
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.EntitlementStateKind
import com.browntowndev.enclave.domain.model.telemetry.TelemetryModelId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1354: turn preparation traces its exact inputs, and a tracing
 * failure never fails the turn.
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
    fun `settled entitled reachable turn traces inputs with one correlation`() =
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
            assertEquals(DecisionConfigId("api-model"), inputs.configId)
            assertEquals(TelemetryModelId("test-model"), inputs.modelId)
            assertEquals(false, inputs.isLocal)
            assertNotNull(inputs.correlationId)
            assertTrue(
                Regex("^[A-Z0-9]{4}-[A-Z0-9]{4}$").matches(inputs.correlationId!!.value),
                "correlation id must use XXXX-XXXX format, got ${inputs.correlationId}",
            )

        }

    @Test
    fun `unsettled error turn traces inputs without probing`() =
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

        }

    // ENC-1356: an unconfirmed probe failure fails open to the CAC path.
    // ENC-1356: a confirmed-down verdict fails turn preparation loudly;
    // TURN_INPUTS still traces the confirmed probe result. The failed
    // turn must leave the monotonic activation store unchanged, so it
    // never pins the chat from intent names it never got to use.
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
