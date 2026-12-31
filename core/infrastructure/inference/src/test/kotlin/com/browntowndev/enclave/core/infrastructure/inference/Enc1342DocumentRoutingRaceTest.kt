package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.usecase.chat.ChatInferenceRequestPreparer
import com.browntowndev.enclave.application.usecase.chat.PreparedChatInferenceRequest
import com.browntowndev.enclave.core.testing.FakeEntitlementPort
import com.browntowndev.enclave.core.testing.FakeMonotonicToolActivationPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1342: turn preparation must never consume a transient
 * [EntitlementState.Checking] read to pick (and pin) a document path.
 * Entitled routes CAC; a settled Error routes docgen and may pin.
 * A stuck Checking state times out to the unsettled docgen route and pins nothing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Enc1342DocumentRoutingRaceTest {
    private suspend fun prepare(
        preparer: ChatInferenceRequestPreparer,
        prompt: String,
    ): PreparedChatInferenceRequest =
        preparer(
            prompt = prompt,
            chatId = ChatId("chat-1"),
            userMessageId = MessageId("user"),
            assistantMessageId = MessageId("assistant"),
            modelType = ModelType.DEFAULT,
        )

    private fun catalogNames(result: PreparedChatInferenceRequest): Set<String> =
        result.options.toolCatalog.map { it.name }.toSet()

    @Test
    fun `entitled reachable turn routes the cac document path`() =
        runTest {
            val monotonic = FakeMonotonicToolActivationPort()
            val result =
                prepare(
                    chatInferencePreparer(
                        ChatInferencePreparerCoreParams(
                            entitlementPort = FakeEntitlementPort(EntitlementState.Entitled()),
                            monotonicToolActivation = monotonic,
                        ),
                    ),
                    "export this conversation as a markdown artifact",
                )

            val names = catalogNames(result)
            assertTrue(names.contains(ToolDefinition.START_CODING_SESSION.name))
            assertFalse(names.contains(ToolDefinition.START_ARTIFACT.name))
        }

    @Test
    fun `error turn routes docgen and may pin the artifact path`() =
        runTest {
            val monotonic = FakeMonotonicToolActivationPort()
            val result =
                prepare(
                    chatInferencePreparer(
                        ChatInferencePreparerCoreParams(
                            entitlementPort = FakeEntitlementPort(EntitlementState.Error),
                            monotonicToolActivation = monotonic,
                        ),
                    ),
                    "export this conversation as a markdown artifact",
                )

            val names = catalogNames(result)
            assertTrue(names.contains(ToolDefinition.START_ARTIFACT.name))
            assertFalse(names.contains(ToolDefinition.START_CODING_SESSION.name))
            assertTrue(
                monotonic.activatedNames(ChatId("chat-1")).contains(ToolDefinition.START_ARTIFACT.name),
            )
        }

    @Test
    fun `local model keeps the docgen path even when entitled and reachable`() =
        runTest {
            val result =
                prepare(
                    chatInferencePreparer(
                        ChatInferencePreparerCoreParams(
                            entitlementPort = FakeEntitlementPort(EntitlementState.Entitled()),
                            monotonicToolActivation = FakeMonotonicToolActivationPort(),
                            config = localModelConfig(),
                        ),
                    ),
                    "export this conversation as a markdown artifact",
                )

            val names = catalogNames(result)
            assertTrue(names.contains(ToolDefinition.START_ARTIFACT.name))
            assertFalse(names.contains(ToolDefinition.START_CODING_SESSION.name))
        }

    @Test
    fun `checking turn takes no routing decision until the state settles entitled`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Checking)
            val monotonic = FakeMonotonicToolActivationPort()
            val pending =
                async {
                    prepare(
                        chatInferencePreparer(
                            ChatInferencePreparerCoreParams(
                                entitlementPort = entitlementPort,
                                monotonicToolActivation = monotonic,
                            ),
                        ),
                        "export this conversation as a markdown artifact",
                    )
                }
            runCurrent()

            assertFalse(pending.isCompleted, "turn must not decide from a transient Checking state")
            assertEquals(emptySet<String>(), monotonic.activatedNames(ChatId("chat-1")))

            entitlementPort.setEntitlementState(EntitlementState.Entitled())
            advanceUntilIdle()
            val names = catalogNames(pending.await())

            assertTrue(names.contains(ToolDefinition.START_CODING_SESSION.name))
            assertFalse(names.contains(ToolDefinition.START_ARTIFACT.name))
        }

    @Test
    fun `checking turn settles to error and routes docgen without a premature pin`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Checking)
            val monotonic = FakeMonotonicToolActivationPort()
            val pending =
                async {
                    prepare(
                        chatInferencePreparer(
                            ChatInferencePreparerCoreParams(
                                entitlementPort = entitlementPort,
                                monotonicToolActivation = monotonic,
                            ),
                        ),
                        "export this conversation as a markdown artifact",
                    )
                }
            runCurrent()

            assertFalse(pending.isCompleted)
            assertEquals(emptySet<String>(), monotonic.activatedNames(ChatId("chat-1")))

            entitlementPort.setEntitlementState(EntitlementState.Error)
            advanceUntilIdle()
            val names = catalogNames(pending.await())

            assertTrue(names.contains(ToolDefinition.START_ARTIFACT.name))
            assertFalse(names.contains(ToolDefinition.START_CODING_SESSION.name))
            assertTrue(
                monotonic.activatedNames(ChatId("chat-1")).contains(ToolDefinition.START_ARTIFACT.name),
            )
        }

    @Test
    fun `stuck checking turn completes by timeout on docgen route and pins nothing`() =
        runTest {
            val entitlementPort = FakeEntitlementPort(EntitlementState.Checking)
            val monotonic = FakeMonotonicToolActivationPort()
            val pending =
                async {
                    prepare(
                        chatInferencePreparer(
                            ChatInferencePreparerCoreParams(
                                entitlementPort = entitlementPort,
                                monotonicToolActivation = monotonic,
                            ),
                        ),
                        "export this conversation as a markdown artifact",
                    )
                }
            runCurrent()

            assertFalse(pending.isCompleted)
            advanceTimeBy(10_000L)
            advanceUntilIdle()
            val names = catalogNames(pending.await())

            assertTrue(names.contains(ToolDefinition.START_ARTIFACT.name))
            assertFalse(names.contains(ToolDefinition.START_CODING_SESSION.name))
            assertEquals(emptySet<String>(), monotonic.activatedNames(ChatId("chat-1")))
        }
}
