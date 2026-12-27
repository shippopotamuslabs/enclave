package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.repository.SteerHandoffPort
import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ReconcileDeadTurnsSteerTest {
    private val chatId = ChatId("chat")
    private val assistantMessageId = MessageId("assistant")

    @Test
    fun `reconcile degrades an orphaned pending steer exactly once into a plain user message`() =
        runTest {
            val steerId = SteerId("steer-1")
            val verbatim = "still here\nplease"
            val port = FakeTurnSteerPort()
            assertTrue(port.insertPending(pendingRow(steerId, verbatim)))
            val messages = FakeMessagePort()
            val useCase = useCase(port, messages)

            assertEquals(1, useCase(chatId))

            val saved = messages.messages().single()
            assertEquals(MessageId(steerId.value), saved.id)
            assertEquals(chatId, saved.chatId)
            assertEquals(verbatim, saved.content.text)
            assertEquals(Role.USER, saved.role)
            assertEquals(MessageState.COMPLETE, saved.messageState)
            assertFalse(saved.content.text.contains(SteeringEnvelope.MARKER))
            val handoff = useCase.degradedHandoffs.single()
            assertEquals(verbatim, handoff.plainUserText)
            assertEquals(MessageId(steerId.value), handoff.userMessageId)
            assertTrue(handoff.sendImmediately)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)

            assertEquals(0, useCase(chatId))
            assertEquals(1, messages.messages().size)
            assertTrue(useCase.degradedHandoffs.isEmpty())
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)
        }

    @Test
    fun `reconcile leaves a pending steer owned by a live session pending`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messages = FakeMessagePort()
            val chatPort = FakeChatPort()
            val registry = TurnSessionRegistry()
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
            factory.steerPort = port
            val session =
                factory.start(
                    mode = Mode.DEFAULT,
                    key = ActiveChatTurnKey(chatId, assistantMessageId),
                    userMessageId = MessageId("user"),
                    primaryModelType = ModelType.DEFAULT,
                )
            session.start()
            registry.register(session)
            val submitted = session.submitSteer("stay pending")
            check(submitted is SteerSubmitResult.Accepted)
            val useCase =
                ReconcileDeadTurnsUseCase(
                    chatPort = chatPort,
                    turnSessionRegistry = registry,
                    steerPort = port,
                    steerHandoff = MessagePortSteerHandoffWriter(messages, TestClock()),
                )

            assertEquals(0, useCase(chatId))

            assertEquals(SteerPhase.PENDING, port.load(submitted.row.id)?.phase)
            assertTrue(messages.messages().isEmpty())
            assertEquals(MessageState.PROCESSING, chatPort.messages().single().messageState)
            assertTrue(chatPort.updateMessageStateCalls.isEmpty())
        }

    @Test
    fun `reconcile of one chat leaves another chat's orphaned steer pending`() =
        runTest {
            val otherChat = ChatId("other")
            val steerId = SteerId("steer-other")
            val port = FakeTurnSteerPort()
            assertTrue(
                port.insertPending(
                    pendingRow(
                        id = steerId,
                        verbatim = "belongs elsewhere",
                        rowChatId = otherChat,
                        rowAssistantMessageId = MessageId("other-assistant"),
                    ),
                ),
            )
            val messages = FakeMessagePort()
            val useCase = useCase(port, messages)

            assertEquals(0, useCase(chatId))

            assertEquals(SteerPhase.PENDING, port.load(steerId)?.phase)
            assertTrue(messages.messages().isEmpty())
            assertTrue(useCase.degradedHandoffs.isEmpty())
        }

    @Test
    fun `app start reconcile degrades an orphan whose chat is not the open chat`() =
        runTest {
            val otherChat = ChatId("other")
            val steerId = SteerId("steer-other")
            val verbatim = "belongs elsewhere"
            val port = FakeTurnSteerPort()
            assertTrue(
                port.insertPending(
                    pendingRow(
                        id = steerId,
                        verbatim = verbatim,
                        rowChatId = otherChat,
                        rowAssistantMessageId = MessageId("other-assistant"),
                    ),
                ),
            )
            val messages = FakeMessagePort()
            val useCase = useCase(port, messages)

            assertEquals(1, useCase(null))

            val saved = messages.messages().single()
            assertEquals(otherChat, saved.chatId)
            assertEquals(verbatim, saved.content.text)
            assertEquals(Role.USER, saved.role)
            assertFalse(saved.content.text.contains(SteeringEnvelope.MARKER))
            assertTrue(useCase.degradedHandoffs.single().sendImmediately)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)
        }

    // Chomp F1: a claim whose save never landed (process death between the
    // DEGRADED claim and the plain save) is presented by reconcile through
    // the production path and resumes exactly once.
    @Test
    fun `reconcile resumes a degraded row whose plain save never landed`() =
        runTest {
            val steerId = SteerId("steer-1")
            val port = FakeTurnSteerPort()
            val row = pendingRow(steerId, "claimed then crashed")
            assertTrue(port.insertPending(row))
            assertTrue(port.transition(row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN), SteerPhase.PENDING))
            val messages = FakeMessagePort()
            val useCase = useCase(port, messages)

            assertEquals(1, useCase(chatId))

            val saved = messages.messages().single()
            assertEquals("claimed then crashed", saved.content.text)
            assertEquals(Role.USER, saved.role)
            assertEquals(MessageState.COMPLETE, saved.messageState)
            val handoff = useCase.degradedHandoffs.single()
            assertEquals("claimed then crashed", handoff.plainUserText)
            assertTrue(handoff.sendImmediately)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)

            assertEquals(0, useCase(chatId))
            assertTrue(useCase.degradedHandoffs.isEmpty())
            assertEquals(1, messages.messages().size)
        }

    @Test
    fun `reconcile leaves a degraded row owned by a live session for that session`() =
        runTest {
            val steerId = SteerId("steer-live")
            val port = FakeTurnSteerPort()
            val row = pendingRow(steerId, "still owned")
            assertTrue(port.insertPending(row))
            assertTrue(port.transition(row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN), SteerPhase.PENDING))
            val messages = FakeMessagePort()
            val chatPort = FakeChatPort()
            val registry = TurnSessionRegistry()
            val factory =
                TurnSessionFactory(
                    chatPort = chatPort,
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    clock = TestClock(),
                    embeddingEngine = FakeEmbeddingEngine(),
                    messagePort = messages,
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                )
            factory.steerPort = port
            val session =
                factory.start(
                    mode = Mode.DEFAULT,
                    key = ActiveChatTurnKey(chatId, assistantMessageId),
                    userMessageId = MessageId("user"),
                    primaryModelType = ModelType.DEFAULT,
                )
            session.start()
            registry.register(session)
            val useCase =
                ReconcileDeadTurnsUseCase(
                    chatPort = chatPort,
                    turnSessionRegistry = registry,
                    steerPort = port,
                    steerHandoff = MessagePortSteerHandoffWriter(messages, TestClock()),
                )

            assertEquals(0, useCase(chatId))

            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(steerId)?.phase)
            assertTrue(messages.messages().isEmpty())
            assertTrue(useCase.degradedHandoffs.isEmpty())
        }

    // ENC-1252: the ticket scenario against the ENC-1223 claim-first
    // degrade. The liveness check has already passed when a session
    // registers, adopts, and consumes; exactly one delivery must result.
    @Test
    fun `a session that registers and consumes between the liveness check and the claim saves no plain message`() =
        runTest {
            val steerId = SteerId("steer-race-consume")
            val verbatim = "steer me in place"
            val gated = ReconcileGatedSteerPort()
            assertTrue(gated.insertPending(pendingRow(steerId, verbatim)))
            val messages = FakeMessagePort()
            val chatPort = FakeChatPort()
            val registry = TurnSessionRegistry()
            gated.gateNextClaim = true
            val useCase =
                ReconcileDeadTurnsUseCase(
                    chatPort = chatPort,
                    turnSessionRegistry = registry,
                    steerPort = gated,
                    steerHandoff = MessagePortSteerHandoffWriter(messages, TestClock()),
                )
            val reconciling = async { useCase(chatId) }
            gated.claimEntered.await()

            val session = started(gated, chatPort, messages)
            registry.register(session)
            session.start()
            val consumed = session.consumePendingAtBoundary()
            assertEquals(steerId, consumed?.id)
            assertEquals(SteeringEnvelope.modelFacing(verbatim), consumed?.modelFacingText)

            gated.releaseClaim.complete(Unit)

            assertEquals(0, reconciling.await())
            assertTrue(useCase.degradedHandoffs.isEmpty())
            assertTrue(messages.messages().isEmpty())
            assertEquals(SteerPhase.CONSUMED, gated.load(steerId)?.phase)
            assertEquals(
                listOf(SteeringEnvelope.modelFacing(verbatim)),
                session.sessionSteerMessages().map { it.content },
            )
        }

    // Same interleaving, claim wins: the plain save is held open after the
    // claim lands and the session consumes inside that window. Claim-first
    // makes the consume lose, so only the plain message delivers. The old
    // save-then-claim ordering lets the consume win while the save is held
    // and still lands the plain message, failing the assertions below.
    @Test
    fun `a consume inside the claim-to-save window cannot add the envelope on top of the plain message`() =
        runTest {
            val steerId = SteerId("steer-race-claim")
            val verbatim = "degrade instead"
            val gated = ReconcileGatedSteerPort()
            assertTrue(gated.insertPending(pendingRow(steerId, verbatim)))
            val messages = FakeMessagePort()
            val chatPort = FakeChatPort()
            val registry = TurnSessionRegistry()
            val handoff =
                ReconcileGatedSteerHandoffPort(MessagePortSteerHandoffWriter(messages, TestClock()))
            handoff.gateNextSave = true
            val useCase =
                ReconcileDeadTurnsUseCase(
                    chatPort = chatPort,
                    turnSessionRegistry = registry,
                    steerPort = gated,
                    steerHandoff = handoff,
                )
            val reconciling = async { useCase(chatId) }
            handoff.saveEntered.await()

            val session = started(gated, chatPort, messages)
            registry.register(session)
            session.start()

            // Consume inside the claim-to-save window, before the release.
            assertNull(session.consumePendingAtBoundary())
            assertTrue(session.consumedSteers().isEmpty())
            assertTrue(session.sessionSteerMessages().isEmpty())

            handoff.releaseSave.complete(Unit)

            assertEquals(1, reconciling.await())
            assertEquals(verbatim, messages.messages().single().content.text)
            assertEquals(Role.USER, messages.messages().single().role)
            assertFalse(messages.messages().single().content.text.contains(SteeringEnvelope.MARKER))
            assertEquals(verbatim, useCase.degradedHandoffs.single().plainUserText)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, gated.load(steerId)?.phase)
            assertNull(session.consumePendingAtBoundary())
            assertTrue(session.consumedSteers().isEmpty())
            assertTrue(session.sessionSteerMessages().isEmpty())
            assertEquals(1, messages.messages().size)
        }

    // Degraded-row analogue: the claim already landed and reconcile is
    // resuming the save when a session registers. Adoption reads PENDING
    // only, so the session can never add the envelope on top of the plain
    // message the resume saves.
    @Test
    fun `a session registering during a degraded resume cannot consume the row reconcile saves`() =
        runTest {
            val steerId = SteerId("steer-race-resume")
            val verbatim = "claimed then raced"
            val gated = ReconcileGatedSteerPort()
            val row = pendingRow(steerId, verbatim)
            assertTrue(gated.insertPending(row))
            assertTrue(gated.transition(row.copy(phase = SteerPhase.DEGRADED_TO_NEXT_TURN), SteerPhase.PENDING))
            val messages = FakeMessagePort()
            val chatPort = FakeChatPort()
            val registry = TurnSessionRegistry()
            gated.gateNextLoad = true
            val useCase =
                ReconcileDeadTurnsUseCase(
                    chatPort = chatPort,
                    turnSessionRegistry = registry,
                    steerPort = gated,
                    steerHandoff = MessagePortSteerHandoffWriter(messages, TestClock()),
                )
            val reconciling = async { useCase(chatId) }
            gated.loadEntered.await()

            val session = started(gated, chatPort, messages)
            registry.register(session)
            session.start()

            gated.releaseLoad.complete(Unit)

            assertEquals(1, reconciling.await())
            assertEquals(verbatim, messages.messages().single().content.text)
            assertFalse(messages.messages().single().content.text.contains(SteeringEnvelope.MARKER))
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, gated.load(steerId)?.phase)
            assertNull(session.consumePendingAtBoundary())
            assertTrue(session.sessionSteerMessages().isEmpty())
            assertEquals(1, messages.messages().size)
        }

    // ENC-1253: the plain save throws on row 2. Rows 1 and 3 still degrade
    // and report in this invoke, row 2 stays resumable with its cause
    // recorded, and a retry with the fault cleared degrades it exactly once.
    @Test
    fun `a row 2 save failure reports rows 1 and 3, keeps row 2 resumable, and retries clean`() =
        runTest {
            val first = SteerId("steer-1")
            val second = SteerId("steer-2")
            val third = SteerId("steer-3")
            val port = FakeTurnSteerPort()
            assertTrue(
                port.insertPending(
                    pendingRow(first, "first", rowAssistantMessageId = MessageId("assistant-1")),
                ),
            )
            assertTrue(
                port.insertPending(
                    pendingRow(second, "second", rowAssistantMessageId = MessageId("assistant-2")),
                ),
            )
            assertTrue(
                port.insertPending(
                    pendingRow(third, "third", rowAssistantMessageId = MessageId("assistant-3")),
                ),
            )
            val messages = FakeMessagePort()
            val diskError = IllegalStateException("disk full")
            val handoff = FailingSaveSteerHandoffPort(MessagePortSteerHandoffWriter(messages, TestClock()))
            handoff.failingIds += second
            handoff.failure = diskError
            val useCase =
                ReconcileDeadTurnsUseCase(
                    chatPort = FakeChatPort(),
                    turnSessionRegistry = TurnSessionRegistry(),
                    steerPort = port,
                    steerHandoff = handoff,
                )

            assertEquals(2, useCase(chatId))

            assertEquals(listOf(first, third), useCase.degradedHandoffs.map { it.id })
            val failure = useCase.steerHandoffFailures.single()
            assertEquals(second, failure.steerId)
            assertSame(diskError, failure.cause)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(first)?.phase)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(second)?.phase)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(third)?.phase)
            val savedById = messages.messages().associate { it.id to it.content.text }
            assertEquals("first", savedById[MessageId(first.value)])
            assertEquals("third", savedById[MessageId(third.value)])
            assertFalse(savedById.containsKey(MessageId(second.value)))

            handoff.failingIds.clear()

            assertEquals(1, useCase(chatId))

            assertEquals(listOf(second), useCase.degradedHandoffs.map { it.id })
            assertTrue(useCase.steerHandoffFailures.isEmpty())
            assertEquals(3, messages.messages().size)
            assertEquals("second", messages.messages().single { it.id == MessageId(second.value) }.content.text)
        }

    // ENC-1253: when every save fails, no handoffs are reported and the
    // prior invoke's list is not retained. Every cause is recorded, every
    // row stays resumable, and a clean retry degrades them all.
    @Test
    fun `an all-fail sweep clears prior handoffs, records every failure, and retries clean`() =
        runTest {
            val seeded = SteerId("steer-seed")
            val first = SteerId("steer-1")
            val second = SteerId("steer-2")
            val port = FakeTurnSteerPort()
            assertTrue(
                port.insertPending(
                    pendingRow(seeded, "seed", rowAssistantMessageId = MessageId("assistant-0")),
                ),
            )
            val messages = FakeMessagePort()
            val diskError = IllegalStateException("disk full")
            val handoff = FailingSaveSteerHandoffPort(MessagePortSteerHandoffWriter(messages, TestClock()))
            val useCase =
                ReconcileDeadTurnsUseCase(
                    chatPort = FakeChatPort(),
                    turnSessionRegistry = TurnSessionRegistry(),
                    steerPort = port,
                    steerHandoff = handoff,
                )

            assertEquals(1, useCase(chatId))
            assertEquals(listOf(seeded), useCase.degradedHandoffs.map { it.id })

            assertTrue(
                port.insertPending(
                    pendingRow(first, "first", rowAssistantMessageId = MessageId("assistant-1")),
                ),
            )
            assertTrue(
                port.insertPending(
                    pendingRow(second, "second", rowAssistantMessageId = MessageId("assistant-2")),
                ),
            )
            handoff.failingIds += first
            handoff.failingIds += second
            handoff.failure = diskError

            assertEquals(0, useCase(chatId))

            assertTrue(useCase.degradedHandoffs.isEmpty())
            assertEquals(listOf(first, second), useCase.steerHandoffFailures.map { it.steerId })
            useCase.steerHandoffFailures.forEach { failure -> assertSame(diskError, failure.cause) }
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(first)?.phase)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(second)?.phase)
            assertEquals(1, messages.messages().size)

            handoff.failingIds.clear()

            assertEquals(2, useCase(chatId))
            assertEquals(listOf(first, second), useCase.degradedHandoffs.map { it.id })
            assertTrue(useCase.steerHandoffFailures.isEmpty())
            assertEquals(3, messages.messages().size)
        }

    @Test
    fun `an all-success sweep degrades every row and reports no failures`() =
        runTest {
            val first = SteerId("steer-1")
            val second = SteerId("steer-2")
            val third = SteerId("steer-3")
            val port = FakeTurnSteerPort()
            assertTrue(
                port.insertPending(
                    pendingRow(first, "first", rowAssistantMessageId = MessageId("assistant-1")),
                ),
            )
            assertTrue(
                port.insertPending(
                    pendingRow(second, "second", rowAssistantMessageId = MessageId("assistant-2")),
                ),
            )
            assertTrue(
                port.insertPending(
                    pendingRow(third, "third", rowAssistantMessageId = MessageId("assistant-3")),
                ),
            )
            val messages = FakeMessagePort()
            val useCase = useCase(port, messages)

            assertEquals(3, useCase(chatId))

            assertEquals(listOf(first, second, third), useCase.degradedHandoffs.map { it.id })
            assertTrue(useCase.steerHandoffFailures.isEmpty())
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(first)?.phase)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(second)?.phase)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(third)?.phase)
            assertEquals(
                mapOf(
                    MessageId(first.value) to "first",
                    MessageId(second.value) to "second",
                    MessageId(third.value) to "third",
                ),
                messages.messages().associate { it.id to it.content.text },
            )
        }

    // ENC-1253: cancellation mirrors the turn-end path. It propagates
    // unchanged, records no failure, still reports the rows degraded
    // before it, and leaves later rows untouched.
    @Test
    fun `cancellation during a save propagates, records no failure, and keeps earlier handoffs`() =
        runTest {
            val first = SteerId("steer-1")
            val second = SteerId("steer-2")
            val third = SteerId("steer-3")
            val port = FakeTurnSteerPort()
            assertTrue(
                port.insertPending(
                    pendingRow(first, "first", rowAssistantMessageId = MessageId("assistant-1")),
                ),
            )
            assertTrue(
                port.insertPending(
                    pendingRow(second, "second", rowAssistantMessageId = MessageId("assistant-2")),
                ),
            )
            assertTrue(
                port.insertPending(
                    pendingRow(third, "third", rowAssistantMessageId = MessageId("assistant-3")),
                ),
            )
            val messages = FakeMessagePort()
            val handoff = FailingSaveSteerHandoffPort(MessagePortSteerHandoffWriter(messages, TestClock()))
            handoff.failingIds += second
            handoff.failure = CancellationException("cancelled")
            val useCase =
                ReconcileDeadTurnsUseCase(
                    chatPort = FakeChatPort(),
                    turnSessionRegistry = TurnSessionRegistry(),
                    steerPort = port,
                    steerHandoff = handoff,
                )
            val reconciling = async { useCase(chatId) }

            assertThrows<CancellationException> { reconciling.await() }

            assertEquals(listOf(first), useCase.degradedHandoffs.map { it.id })
            assertTrue(useCase.steerHandoffFailures.isEmpty())
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(first)?.phase)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(second)?.phase)
            assertEquals(SteerPhase.PENDING, port.load(third)?.phase)
            assertEquals(1, messages.messages().size)
        }

    private fun pendingRow(
        id: SteerId,
        verbatim: String,
        rowChatId: ChatId = chatId,
        rowAssistantMessageId: MessageId = assistantMessageId,
    ): SteerRow =
        SteerRow(
            id = id,
            assistantMessageId = rowAssistantMessageId,
            chatId = rowChatId,
            phase = SteerPhase.PENDING,
            verbatim = verbatim,
            ordinal = SteerRowText.UNPLACED_ORDINAL,
        )

    private fun useCase(
        port: FakeTurnSteerPort,
        messages: FakeMessagePort,
    ): ReconcileDeadTurnsUseCase =
        ReconcileDeadTurnsUseCase(
            chatPort = FakeChatPort(),
            turnSessionRegistry = TurnSessionRegistry(),
            steerPort = port,
            steerHandoff = MessagePortSteerHandoffWriter(messages, TestClock()),
        )
}

/**
 * [TurnSteerPort] gate for the ENC-1252 interleavings: one-shot holds the
 * reconcile claim (the DEGRADED transition) or the resume load until the
 * test has registered a session in between.
 */
private class ReconcileGatedSteerPort(
    private val inner: FakeTurnSteerPort = FakeTurnSteerPort(),
) : TurnSteerPort {
    var gateNextClaim: Boolean = false
    val claimEntered = CompletableDeferred<Unit>()
    val releaseClaim = CompletableDeferred<Unit>()
    var gateNextLoad: Boolean = false
    val loadEntered = CompletableDeferred<Unit>()
    val releaseLoad = CompletableDeferred<Unit>()

    override suspend fun insertPending(row: SteerRow): Boolean = inner.insertPending(row)

    override suspend fun transition(
        row: SteerRow,
        from: SteerPhase,
    ): Boolean {
        if (gateNextClaim && row.phase == SteerPhase.DEGRADED_TO_NEXT_TURN && from == SteerPhase.PENDING) {
            gateNextClaim = false
            claimEntered.complete(Unit)
            releaseClaim.await()
        }
        return inner.transition(row, from)
    }

    override suspend fun load(id: SteerId): SteerRow? {
        if (gateNextLoad) {
            gateNextLoad = false
            loadEntered.complete(Unit)
            releaseLoad.await()
        }
        return inner.load(id)
    }

    override suspend fun pending(): List<SteerRow> = inner.pending()

    override suspend fun degraded(): List<SteerRow> = inner.degraded()
}

/**
 * [SteerHandoffPort] gate for the ENC-1252 claim-wins pin: one-shot holds
 * the plain save open so the test can consume inside the claim-to-save
 * window. Delegates everything else to the production writer.
 */
private class ReconcileGatedSteerHandoffPort(
    private val inner: SteerHandoffPort,
) : SteerHandoffPort {
    var gateNextSave: Boolean = false
    val saveEntered = CompletableDeferred<Unit>()
    val releaseSave = CompletableDeferred<Unit>()

    override suspend fun savePlainUserMessage(
        chatId: ChatId,
        steerId: SteerId,
        verbatim: String,
    ) {
        if (gateNextSave) {
            gateNextSave = false
            saveEntered.complete(Unit)
            releaseSave.await()
        }
        inner.savePlainUserMessage(chatId, steerId, verbatim)
    }

    override suspend fun plainMessageExists(steerId: SteerId): Boolean = inner.plainMessageExists(steerId)
}

/**
 * [SteerHandoffPort] fault for ENC-1253: saves for ids in [failingIds]
 * throw [failure] instead of delegating, so one row fails mid-sweep while
 * the rows around it still degrade through the production writer.
 */
private class FailingSaveSteerHandoffPort(
    private val inner: SteerHandoffPort,
) : SteerHandoffPort {
    val failingIds = mutableSetOf<SteerId>()
    var failure: Throwable = IllegalStateException("disk full")

    override suspend fun savePlainUserMessage(
        chatId: ChatId,
        steerId: SteerId,
        verbatim: String,
    ) {
        if (steerId in failingIds) throw failure
        inner.savePlainUserMessage(chatId, steerId, verbatim)
    }

    override suspend fun plainMessageExists(steerId: SteerId): Boolean = inner.plainMessageExists(steerId)
}
