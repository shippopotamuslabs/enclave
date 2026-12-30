package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.usecase.chat.TurnSession
import com.browntowndev.enclave.application.usecase.chat.TurnSessionFactory
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.chat.consumePendingAtBoundary
import com.browntowndev.enclave.application.usecase.chat.pendingSteer
import com.browntowndev.enclave.application.usecase.chat.sessionSteerMessages
import com.browntowndev.enclave.application.usecase.chat.submitSteer
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CloudTurnSteerFeedTest {
    private val chatId = ChatId("chat")
    private val assistantMessageId = MessageId("assistant")
    private val key = ActiveChatTurnKey(chatId, assistantMessageId)
    private val verbatim = "line one\nplease keep this"

    @Test
    fun `folded steer is consumed once as the envelope`() =
        runTest {
            val harness = harness()
            val submitted = harness.session.submitSteer(verbatim) as SteerSubmitResult.Accepted
            val feed = CloudTurnSteerFeed(harness.registry)

            val peeked = feed.peek(key)
            assertEquals(submitted.row.id.value, peeked?.id)
            assertEquals(verbatim, peeked?.verbatim)

            feed.consumeFolded(key, "someone-else")
            assertEquals(SteerPhase.PENDING, harness.session.pendingSteer()?.phase)

            feed.consumeFolded(key, submitted.row.id.value)
            val facing = harness.session.sessionSteerMessages().single()
            assertEquals(Role.USER, facing.role)
            assertEquals(SteeringEnvelope.modelFacing(verbatim), facing.content)
            assertEquals(1, facing.content.split(SteeringEnvelope.MARKER).size - 1)
            assertTrue(facing.content.endsWith(verbatim))
            assertNull(harness.session.pendingSteer())

            feed.consumeFolded(key, submitted.row.id.value)
            assertEquals(1, harness.session.sessionSteerMessages().size)
        }

    // ENC-1355: the folded id is not the slot's pending steer (a newer submit
    // holds the slot, the first steer pending again in the store), so the
    // host consume resolves by id to consumed, exactly once.
    @Test
    fun `consumeFolded with a non-slot id resolves to consumed`() =
        runTest {
            val harness = harness()
            val feed = CloudTurnSteerFeed(harness.registry)
            val first = harness.session.submitSteer("first verdict") as SteerSubmitResult.Accepted
            harness.session.consumePendingAtBoundary()
            val second = harness.session.submitSteer(verbatim) as SteerSubmitResult.Accepted
            assertTrue(feed.rollbackFolded(key, first.row.id.value))
            assertEquals(second.row.id.value, feed.peek(key)?.id)

            assertTrue(feed.consumeFolded(key, first.row.id.value))

            val facing = harness.session.sessionSteerMessages()
            assertEquals(1, facing.size)
            assertEquals(SteeringEnvelope.modelFacing("first verdict"), facing.single().content)
            assertEquals(second.row.id, harness.session.pendingSteer()?.id)
            assertFalse(feed.consumeFolded(key, first.row.id.value))
            assertEquals(1, harness.session.sessionSteerMessages().size)
        }

    // ENC-1232: a folded steer whose provider call failed rolls back to pending,
    // so the turn-end settle degrades it plain instead of losing it consumed.
    @Test
    fun `rolled back fold returns to pending and settle degrades plain once`() =
        runTest {
            val harness = harness()
            val submitted = harness.session.submitSteer(verbatim) as SteerSubmitResult.Accepted
            val feed = CloudTurnSteerFeed(harness.registry)

            feed.consumeFolded(key, submitted.row.id.value)
            assertNull(feed.peek(key))

            assertTrue(feed.rollbackFolded(key, submitted.row.id.value))
            assertEquals(verbatim, feed.peek(key)?.verbatim)
            assertFalse(feed.rollbackFolded(key, submitted.row.id.value))

            harness.session.cancel()

            val saved = harness.messages.messages().filter { it.role == Role.USER }
            assertEquals(1, saved.size)
            assertEquals(verbatim, saved.single().content.text)
            assertFalse(saved.single().content.text.contains(SteeringEnvelope.MARKER))
            assertTrue(harness.session.sessionSteerMessages().isEmpty())
        }

    @Test
    fun `steer still pending when the turn stops degrades to plain text`() =
        runTest {
            val harness = harness()
            harness.session.submitSteer(verbatim)
            val feed = CloudTurnSteerFeed(harness.registry)
            assertEquals(verbatim, feed.peek(key)?.verbatim)

            harness.session.cancel()

            val saved = harness.messages.messages().filter { it.role == Role.USER }
            assertEquals(1, saved.size)
            assertEquals(verbatim, saved.single().content.text)
            assertFalse(saved.single().content.text.contains(SteeringEnvelope.MARKER))
            assertNull(feed.peek(key))
        }

    private suspend fun harness(): Harness {
        val messages = FakeMessagePort()
        val chatPort = FakeChatPort()
        chatPort.seedMessages(
            listOf(
                Message(
                    id = assistantMessageId,
                    chatId = chatId,
                    content = Content("partial"),
                    role = Role.ASSISTANT,
                    messageState = MessageState.PROCESSING,
                ),
            ),
        )
        val factory =
            TurnSessionFactory(
                chatPort = chatPort,
                snapshotPort = FakeActiveChatTurnSnapshotPort(),
                clock = TestClock(),
                embeddingEngine = FakeEmbeddingEngine(),
                messagePort = messages,
                extractedUrlTracker = FakeExtractedUrlTracker(),
            )
        val session =
            factory.start(
                mode = Mode.DEFAULT,
                key = ActiveChatTurnKey(chatId, assistantMessageId),
                userMessageId = MessageId("user"),
                primaryModelType = ModelType.DEFAULT,
            )
        val registry = TurnSessionRegistry()
        registry.register(session)
        session.start()
        return Harness(session, registry, messages)
    }

    private class Harness(
        val session: TurnSession,
        val registry: TurnSessionRegistry,
        val messages: FakeMessagePort,
    )
}
