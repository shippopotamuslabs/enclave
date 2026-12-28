package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private val routeChatId = ChatId("chat")

/**
 * ENC-1251: [RouteChatSendUseCase] send-press routing against a real
 * registry/session graph — the same accept, attachment, startup-join, and
 * not-active paths the orchestrator tests pin end to end.
 */
class RouteChatSendUseCaseTest {
    @Test
    fun `live turn accepts the press as a steer`() =
        runTest {
            val harness = routeHarness()
            harness.session.start()
            harness.registry.register(harness.session)
            val route =
                harness.useCase.route(
                    chatIdProvider = { routeChatId },
                    text = "steer this",
                    hasAttachments = false,
                    previousSend = null,
                    isInferenceActive = { false },
                )
            assertEquals(ChatSendRoute.Steered, route)
            assertEquals("steer this", harness.port.pending().single().verbatim)
        }

    @Test
    fun `attachments during a live turn keep the draft`() =
        runTest {
            val harness = routeHarness()
            harness.session.start()
            harness.registry.register(harness.session)
            val route =
                harness.useCase.route(
                    chatIdProvider = { routeChatId },
                    text = "with a photo",
                    hasAttachments = true,
                    previousSend = null,
                    isInferenceActive = { false },
                )
            assertEquals(ChatSendRoute.KeptDraft, route)
            assertTrue(harness.port.pending().isEmpty())
        }

    @Test
    fun `press during startup joins the previous send and steers on the retry`() =
        runTest {
            val harness = routeHarness()
            val gate = CompletableDeferred<Unit>()
            val previousSend =
                async {
                    gate.await()
                    harness.session.start()
                    harness.registry.register(harness.session)
                }
            val routing =
                async {
                    harness.useCase.route(
                        chatIdProvider = { routeChatId },
                        text = "steer this",
                        hasAttachments = false,
                        previousSend = previousSend,
                        isInferenceActive = { false },
                    )
                }
            runCurrent()
            assertFalse(routing.isCompleted)
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(ChatSendRoute.Steered, routing.await())
            assertEquals("steer this", harness.port.pending().single().verbatim)
        }

    @Test
    fun `retry after the join re-resolves the chat instead of steering the stale one`() =
        runTest {
            val harness = routeHarness()
            val chatA = ChatId("chat-a")
            val chatB = ChatId("chat-b")
            // Only chat-b has a live session; chat-a has none.
            val sessionB = routeSession(harness.port, chatB)
            sessionB.start()
            harness.registry.register(sessionB)
            var providerCalls = 0
            val gate = CompletableDeferred<Unit>()
            val previousSend = async { gate.await() }
            val routing =
                async {
                    harness.useCase.route(
                        chatIdProvider = {
                            providerCalls++
                            if (providerCalls == 1) chatA else chatB
                        },
                        text = "steer this",
                        hasAttachments = false,
                        previousSend = previousSend,
                        isInferenceActive = { false },
                    )
                }
            runCurrent()
            assertFalse(routing.isCompleted)
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(ChatSendRoute.Steered, routing.await())
            val pending = harness.port.pending().single()
            assertEquals("steer this", pending.verbatim)
            assertEquals(chatB, pending.chatId)
        }

    @Test
    fun `registered but not active session starts a new turn`() =
        runTest {
            val harness = routeHarness()
            harness.registry.register(harness.session)
            val route =
                harness.useCase.route(
                    chatIdProvider = { routeChatId },
                    text = "next",
                    hasAttachments = false,
                    previousSend = null,
                    isInferenceActive = { false },
                )
            assertEquals(ChatSendRoute.StartNewTurn, route)
            assertTrue(harness.port.pending().isEmpty())
        }

    @Test
    fun `no live session while inference runs drops the press`() =
        runTest {
            val harness = routeHarness()
            val route =
                harness.useCase.route(
                    chatIdProvider = { routeChatId },
                    text = "next",
                    hasAttachments = false,
                    previousSend = null,
                    isInferenceActive = { true },
                )
            assertEquals(ChatSendRoute.DroppedWhileGenerating, route)
        }

    @Test
    fun `null chat skips the steer and follows the inference check`() =
        runTest {
            val harness = routeHarness()
            assertEquals(
                ChatSendRoute.StartNewTurn,
                harness.useCase.route(
                    chatIdProvider = { null },
                    text = "next",
                    hasAttachments = false,
                    previousSend = null,
                    isInferenceActive = { false },
                ),
            )
            assertEquals(
                ChatSendRoute.DroppedWhileGenerating,
                harness.useCase.route(
                    chatIdProvider = { null },
                    text = "next",
                    hasAttachments = false,
                    previousSend = null,
                    isInferenceActive = { true },
                ),
            )
        }
}

private data class RouteHarness(
    val useCase: RouteChatSendUseCase,
    val registry: TurnSessionRegistry,
    val session: TurnSession,
    val port: FakeTurnSteerPort,
)

private fun routeSession(
    port: FakeTurnSteerPort,
    chatId: ChatId,
): TurnSession {
    val factory =
        TurnSessionFactory(
            chatPort = FakeChatPort(),
            snapshotPort = FakeActiveChatTurnSnapshotPort(),
            clock = SystemClock(),
            embeddingEngine = FakeEmbeddingEngine(),
            messagePort = FakeMessagePort(),
            extractedUrlTracker = FakeExtractedUrlTracker(),
        )
    factory.steerPort = port
    return factory.start(
        mode = Mode.DEFAULT,
        key = ActiveChatTurnKey(chatId, MessageId("assistant")),
        userMessageId = MessageId("user"),
        primaryModelType = ModelType.DEFAULT,
    )
}

private fun routeHarness(): RouteHarness {
    val registry = TurnSessionRegistry()
    val port = FakeTurnSteerPort()
    val session = routeSession(port, routeChatId)
    return RouteHarness(RouteChatSendUseCase(SteerComposerUseCase(registry)), registry, session, port)
}
