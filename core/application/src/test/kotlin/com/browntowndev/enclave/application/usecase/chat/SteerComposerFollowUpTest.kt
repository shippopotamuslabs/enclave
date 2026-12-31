package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.DegradedSteerHandoff
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.SystemClock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private val followUpChatId = ChatId("chat")
private val followUpKey = ActiveChatTurnKey(followUpChatId, MessageId("assistant"))

class DegradedFollowUpPrepTest {
    @Test
    fun `ready when the degraded message is the latest user message with no assistant after it`() =
        runTest {
            val handoff = followUpHandoff("steer-1")
            val port = FakeMessagePort(
                listOf(
                    followUpMessage("user-1", Role.USER, 100L),
                    followUpMessage("assistant-1", Role.ASSISTANT, 150L),
                    followUpMessage("steer-1", Role.USER, 200L),
                ),
            )
            val prep = composerWithStash(port, listOf(handoff)).prepareDegradedFollowUp(followUpChatId)
            assertTrue(prep is DegradedFollowUpPrep.Ready)
            val ready = prep as DegradedFollowUpPrep.Ready
            assertEquals(handoff, ready.handoff)
            assertEquals(200L, ready.userMessageCreatedAtMillis)
        }

    @Test
    fun `stale when a later user message superseded the degraded one`() =
        runTest {
            val handoff = followUpHandoff("steer-1")
            val port = FakeMessagePort(
                listOf(
                    followUpMessage("steer-1", Role.USER, 200L),
                    followUpMessage("user-2", Role.USER, 300L),
                ),
            )
            val prep = composerWithStash(port, listOf(handoff)).prepareDegradedFollowUp(followUpChatId)
            assertTrue(prep is DegradedFollowUpPrep.Stale)
            assertEquals(handoff, (prep as DegradedFollowUpPrep.Stale).handoff)
        }

    @Test
    fun `stale when an assistant message was created after the degraded one`() =
        runTest {
            val handoff = followUpHandoff("steer-1")
            val port = FakeMessagePort(
                listOf(
                    followUpMessage("steer-1", Role.USER, 200L),
                    followUpMessage("assistant-2", Role.ASSISTANT, 250L),
                ),
            )
            val prep = composerWithStash(port, listOf(handoff)).prepareDegradedFollowUp(followUpChatId)
            assertTrue(prep is DegradedFollowUpPrep.Stale)
        }

    @Test
    fun `stale when the persisted plain message is gone`() =
        runTest {
            val handoff = followUpHandoff("steer-1")
            val prep = composerWithStash(FakeMessagePort(), listOf(handoff)).prepareDegradedFollowUp(followUpChatId)
            assertTrue(prep is DegradedFollowUpPrep.Stale)
        }

    @Test
    fun `none when nothing is stashed`() =
        runTest {
            val prep = SteerComposerUseCase(TurnSessionRegistry(), FakeMessagePort())
                .prepareDegradedFollowUp(followUpChatId)
            assertTrue(prep is DegradedFollowUpPrep.None)
        }

    @Test
    fun `skips handoffs that must not send immediately`() =
        runTest {
            val held = followUpHandoff("steer-0", sendImmediately = false)
            val ready = followUpHandoff("steer-1")
            val port = FakeMessagePort(listOf(followUpMessage("steer-1", Role.USER, 200L)))
            val prep = composerWithStash(port, listOf(held, ready)).prepareDegradedFollowUp(followUpChatId)
            assertTrue(prep is DegradedFollowUpPrep.Ready)
            assertEquals(ready, (prep as DegradedFollowUpPrep.Ready).handoff)
        }

    // ENC-1355 freshness batch: in a drained batch of three plains the
    // first two are Stale (acked into history by the drain loop) and only
    // the last one is Ready to start the one follow-up turn.
    @Test
    fun `batch of three plains makes the first two stale and the last ready`() =
        runTest {
            val first = followUpHandoff("steer-1")
            val second = followUpHandoff("steer-2")
            val third = followUpHandoff("steer-3")
            val port = FakeMessagePort(
                listOf(
                    followUpMessage("steer-1", Role.USER, 100L),
                    followUpMessage("steer-2", Role.USER, 200L),
                    followUpMessage("steer-3", Role.USER, 300L),
                ),
            )
            val composer = composerWithStash(port, listOf(first, second, third))

            val prepFirst = composer.prepareDegradedFollowUp(followUpChatId)
            assertTrue(prepFirst is DegradedFollowUpPrep.Stale)
            assertEquals(first, (prepFirst as DegradedFollowUpPrep.Stale).handoff)
            assertTrue(composer.acknowledgeDegradedHandoff(followUpChatId, first.id))

            val prepSecond = composer.prepareDegradedFollowUp(followUpChatId)
            assertTrue(prepSecond is DegradedFollowUpPrep.Stale)
            assertEquals(second, (prepSecond as DegradedFollowUpPrep.Stale).handoff)
            assertTrue(composer.acknowledgeDegradedHandoff(followUpChatId, second.id))

            val prepThird = composer.prepareDegradedFollowUp(followUpChatId)
            assertTrue(prepThird is DegradedFollowUpPrep.Ready)
            val ready = prepThird as DegradedFollowUpPrep.Ready
            assertEquals(third, ready.handoff)
            assertEquals(300L, ready.userMessageCreatedAtMillis)
        }

    // ENC-1355 freshness batch: an assistant message after the last plain
    // makes even the last handoff Stale, so the batch starts no turn.
    @Test
    fun `assistant message after the last plain makes the whole batch stale`() =
        runTest {
            val first = followUpHandoff("steer-1")
            val second = followUpHandoff("steer-2")
            val third = followUpHandoff("steer-3")
            val port = FakeMessagePort(
                listOf(
                    followUpMessage("steer-1", Role.USER, 100L),
                    followUpMessage("steer-2", Role.USER, 200L),
                    followUpMessage("steer-3", Role.USER, 300L),
                    followUpMessage("assistant-9", Role.ASSISTANT, 400L),
                ),
            )
            val composer = composerWithStash(port, listOf(first, second, third))

            val prepFirst = composer.prepareDegradedFollowUp(followUpChatId)
            assertTrue(prepFirst is DegradedFollowUpPrep.Stale)
            assertEquals(first, (prepFirst as DegradedFollowUpPrep.Stale).handoff)
            assertTrue(composer.acknowledgeDegradedHandoff(followUpChatId, first.id))

            val prepSecond = composer.prepareDegradedFollowUp(followUpChatId)
            assertTrue(prepSecond is DegradedFollowUpPrep.Stale)
            assertEquals(second, (prepSecond as DegradedFollowUpPrep.Stale).handoff)
            assertTrue(composer.acknowledgeDegradedHandoff(followUpChatId, second.id))

            val prepThird = composer.prepareDegradedFollowUp(followUpChatId)
            assertTrue(prepThird is DegradedFollowUpPrep.Stale)
            assertEquals(third, (prepThird as DegradedFollowUpPrep.Stale).handoff)
        }

    private fun composerWithStash(
        port: FakeMessagePort,
        handoffs: List<DegradedSteerHandoff>,
    ): SteerComposerUseCase {
        val registry = TurnSessionRegistry()
        registry.stashDegradedHandoffs(followUpChatId, handoffs)
        return SteerComposerUseCase(registry, port)
    }
}

class DegradedStashRegistryTest {
    @Test
    fun `stash dedups and ack then stash recreates the entry`() {
        val registry = TurnSessionRegistry()
        val first = followUpHandoff("steer-1")
        val second = followUpHandoff("steer-2")
        registry.stashDegradedHandoffs(followUpChatId, listOf(first))
        registry.stashDegradedHandoffs(followUpChatId, listOf(first, second))
        assertEquals(listOf(first, second), registry.pendingDegradedHandoffs(followUpChatId))
        assertTrue(registry.acknowledgeDegradedHandoff(followUpChatId, first.id))
        assertFalse(registry.acknowledgeDegradedHandoff(followUpChatId, first.id))
        assertTrue(registry.acknowledgeDegradedHandoff(followUpChatId, second.id))
        assertTrue(registry.pendingDegradedHandoffs(followUpChatId).isEmpty())
        val third = followUpHandoff("steer-3")
        registry.stashDegradedHandoffs(followUpChatId, listOf(third))
        assertEquals(listOf(third), registry.pendingDegradedHandoffs(followUpChatId))
    }

    @Test
    fun `concurrent stashes of the same handoffs leave exactly one copy of each`() {
        val registry = TurnSessionRegistry()
        val handoffs = (1..20).map { number -> followUpHandoff("steer-$number") }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        try {
            repeat(8) {
                pool.submit {
                    start.await()
                    registry.stashDegradedHandoffs(followUpChatId, handoffs)
                }
            }
            start.countDown()
        } finally {
            pool.shutdown()
        }
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS))
        val peeked = registry.pendingDegradedHandoffs(followUpChatId)
        assertEquals(20, peeked.size)
        assertEquals(handoffs.map { it.id }.toSet(), peeked.map { it.id }.toSet())
    }

    @Test
    fun `await returns at once when the key is already removed`() =
        runTest {
            SteerComposerUseCase(TurnSessionRegistry(), FakeMessagePort()).awaitSessionRemoved(followUpKey)
        }

    @Test
    fun `await waits for removal and gives up after the bound`() =
        runTest {
            val registry = TurnSessionRegistry()
            val composer = SteerComposerUseCase(registry, FakeMessagePort())
            val session = followUpSession(FakeMessagePort())
            registry.register(session)
            val waiting = async { composer.awaitSessionRemoved(followUpKey) }
            runCurrent()
            assertFalse(waiting.isCompleted)
            registry.remove(followUpKey, session)
            advanceUntilIdle()
            assertTrue(waiting.isCompleted)
            registry.register(session)
            val timedOut = async { composer.awaitSessionRemoved(followUpKey) }
            runCurrent()
            assertFalse(timedOut.isCompleted)
            advanceTimeBy(DEGRADED_STASH_WAIT_TIMEOUT_MS + 1)
            runCurrent()
            assertTrue(timedOut.isCompleted)
        }

    @Test
    fun `a fence during degrade drops the handoff and skips the stash`() =
        runTest {
            val inner = FakeMessagePort()
            val entered = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val session = followUpSession(GatedSaveMessagePort(inner, entered, gate))
            val registry = TurnSessionRegistry()
            val running = async {
                registry.runRegistered(session) {
                    applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
                    submitSteer("steer this")
                }
            }
            entered.await()
            session.fence()
            gate.complete(Unit)
            running.await()
            assertTrue(session.degradedHandoffs().isEmpty())
            assertTrue(registry.pendingDegradedHandoffs(followUpChatId).isEmpty())
            assertEquals("steer this", inner.messages().single { it.role == Role.USER }.content.text)
        }

    // ENC-1223: the degrade claims the row before it saves the plain message,
    // so a replacement session starting mid-save cannot adopt and consume the
    // same steer. The outcome is the plain message alone, never plain plus
    // consumed envelope.
    @Test
    fun `a fence during degrade stops the replacement session from consuming the same steer`() =
        runTest {
            val steerPort = FakeTurnSteerPort()
            val inner = FakeMessagePort()
            val entered = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val first =
                followUpFactory(GatedSaveMessagePort(inner, entered, gate), steerPort)
                    .start(
                        mode = Mode.DEFAULT,
                        key = followUpKey,
                        userMessageId = MessageId("user"),
                        primaryModelType = ModelType.DEFAULT,
                    )
            val registry = TurnSessionRegistry()
            val running = async {
                registry.runRegistered(first) {
                    applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
                    submitSteer("steer this")
                }
            }
            entered.await()
            first.fence()
            val replacement =
                followUpFactory(inner, steerPort)
                    .start(
                        mode = Mode.DEFAULT,
                        key = followUpKey,
                        userMessageId = MessageId("user-2"),
                        primaryModelType = ModelType.DEFAULT,
                    )
            replacement.start()
            assertNull(replacement.consumePendingAtBoundary())
            gate.complete(Unit)
            running.await()
            assertTrue(first.degradedHandoffs().isEmpty())
            assertTrue(replacement.consumedSteers().isEmpty())
            assertEquals(1, inner.messages().size)
            assertEquals("steer this", inner.messages().single { it.role == Role.USER }.content.text)
        }
}

private fun followUpHandoff(
    id: String,
    sendImmediately: Boolean = true,
): DegradedSteerHandoff =
    DegradedSteerHandoff(
        id = SteerId(id),
        plainUserText = "steer text",
        userMessageId = SteerId(id).toMessageId(),
        sendImmediately = sendImmediately,
    )

private fun followUpMessage(
    id: String,
    role: Role,
    createdAt: Long,
): Message =
    Message(
        id = MessageId(id),
        chatId = followUpChatId,
        content = Content(text = "message $id"),
        role = role,
        messageState = MessageState.COMPLETE,
        createdAt = createdAt,
        updatedAt = createdAt,
    )

private fun followUpFactory(
    messagePort: MessagePort,
    steerPort: TurnSteerPort = FakeTurnSteerPort(),
): TurnSessionFactory {
    val factory =
        TurnSessionFactory(
            chatPort = FakeChatPort(),
            snapshotPort = FakeActiveChatTurnSnapshotPort(),
            clock = SystemClock(),
            embeddingEngine = FakeEmbeddingEngine(),
            messagePort = messagePort,
            extractedUrlTracker = FakeExtractedUrlTracker(),
        )
    factory.steerPort = steerPort
    return factory
}

private fun followUpSession(messagePort: MessagePort): TurnSession =
    followUpFactory(messagePort).start(
        mode = Mode.DEFAULT,
        key = followUpKey,
        userMessageId = MessageId("user"),
        primaryModelType = ModelType.DEFAULT,
    )

private class GatedSaveMessagePort(
    private val delegate: FakeMessagePort,
    private val entered: CompletableDeferred<Unit>,
    private val gate: CompletableDeferred<Unit>,
) : MessagePort by delegate {
    override suspend fun saveMessage(message: Message): MessageId {
        if (message.role == Role.USER) {
            entered.complete(Unit)
            gate.await()
        }
        return delegate.saveMessage(message)
    }
}
