package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.ConsumedSteer
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.chat.TurnFailureKind
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class TurnSessionSteeringTest {
    private val assistantMessageId = defaultAssistantMessageId

    // ENC-1355: the single slot is a FIFO queue now. A second submit queues
    // behind the first instead of rejecting as occupied.
    @Test
    fun `second submit while one steer is pending queues behind the first steer`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val first = session.submitSteer("first").accepted()
            val second = session.submitSteer("second").accepted()
            assertEquals("first", port.load(first.id)?.verbatim)
            assertEquals(listOf(first.id, second.id), port.pending().map { it.id })
            assertEquals(listOf(first.id, second.id), session.pendingSteers().map { it.id })
            assertEquals(first.id, session.pendingSteer()?.id)
            assertEquals(
                listOf(false, false),
                session.observeQueue().value.map { queued -> queued.held },
            )
        }

    // ENC-1355: three submits during one turn stay in submission order in the
    // store, the session queue, and the queue observation flow.
    @Test
    fun `multi submit keeps FIFO order in the store and the queue observation`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val first = session.submitSteer("one").accepted()
            val second = session.submitSteer("two").accepted()
            val third = session.submitSteer("three").accepted()

            assertEquals(listOf(first.id, second.id, third.id), port.pending().map { it.id })
            assertEquals(
                listOf("one", "two", "three"),
                session.observeQueue().value.map { queued -> queued.row.verbatim },
            )
            assertEquals("one", session.firstDeliverableVerbatim())
        }

    // ENC-1355: boundary consumes take the queue head each time, in order,
    // with strictly increasing transcript ordinals and one segment per steer.
    @Test
    fun `boundary consumes take queued steers in FIFO order with increasing ordinals`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("visible answer", ModelType.DEFAULT))
            val first = session.submitSteer("alpha").accepted()
            val second = session.submitSteer("bravo").accepted()
            val third = session.submitSteer("charlie").accepted()

            val consumedFirst = session.consumePendingAtBoundary()
            val consumedSecond = session.consumePendingAtBoundary()
            val consumedThird = session.consumePendingAtBoundary()

            assertEquals(listOf(first.id, second.id, third.id), listOf(consumedFirst?.id, consumedSecond?.id, consumedThird?.id))
            val ordinals = listOf(consumedFirst?.transcriptOrdinal, consumedSecond?.transcriptOrdinal, consumedThird?.transcriptOrdinal)
            assertEquals(listOf(1, 2, 3), ordinals)
            assertEquals(
                listOf("alpha", "bravo", "charlie"),
                session.snapshot().transcriptSegments.filterIsInstance<MessageTranscriptSegment.UserSteer>().map { segment -> segment.verbatim },
            )
            assertNull(session.consumePendingAtBoundary())
            assertNull(session.pendingSteer())
        }

    // ENC-1355: retracting the middle steer by id leaves the rest of the
    // queue in order and deliverable.
    @Test
    fun `retracting the middle queued steer by id keeps the order of the rest`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val first = session.submitSteer("alpha").accepted()
            val second = session.submitSteer("bravo").accepted()
            val third = session.submitSteer("charlie").accepted()

            assertEquals(SteerPhase.RETRACTED, session.retractSteer(second.id))

            assertEquals(SteerPhase.RETRACTED, port.load(second.id)?.phase)
            assertEquals(listOf(first.id, third.id), session.pendingSteers().map { it.id })
            assertEquals(
                listOf(SteeringEnvelope.modelFacing("alpha"), SteeringEnvelope.modelFacing("charlie")),
                listOf(session.consumePendingAtBoundary()?.modelFacingText, session.consumePendingAtBoundary()?.modelFacingText),
            )
        }

    @Test
    fun `submit then stop degrades the pending steer exactly once and settles the turn exactly once`() =
        runTest {
            val port = GatedSteerPort().apply { gateInsert = true }
            val chatPort = FakeChatPort()
            val messagePort = FakeMessagePort()
            val session = started(port, chatPort, messagePort)
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            val submitting = async { session.submitSteer("steer this") }
            port.insertEntered.await()
            val cancelling = async { session.cancel() }
            yield()
            port.releaseInsert.complete(Unit)
            val submitted = submitting.await().accepted()
            cancelling.await()
            assertDegradedOnce(session, port, messagePort, submitted, "steer this")
            assertEquals(1, chatPort.persistTurnMessagesCalls.size)
            assertEquals("partial answer", session.snapshot().content)
        }

    @Test
    fun `stop then submit is rejected and does not create a steer`() =
        runTest {
            val port = FakeTurnSteerPort()
            val chatPort = FakeChatPort()
            val messagePort = FakeMessagePort()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            chatPort.persistTurnMessagesHook = {
                entered.complete(Unit)
                release.await()
            }
            val session = started(port, chatPort, messagePort)
            session.start()
            val cancelling = async { session.cancel() }
            entered.await()
            val submitting = async { session.submitSteer("too late") }
            yield()
            release.complete(Unit)
            cancelling.await()
            assertTrue(submitting.await() is SteerSubmitResult.RejectedNotActive)
            assertTrue(session.degradedHandoffs().isEmpty())
            assertTrue(session.sessionSteerMessages().isEmpty())
            assertTrue(port.pending().isEmpty())
            assertTrue(messagePort.messages().isEmpty())
            assertEquals(1, chatPort.persistTurnMessagesCalls.size)
            assertEquals(TurnPhase.Terminal(TurnOutcome.Cancelled), session.phaseFor(assistantMessageId))
        }

    @Test
    fun `pending steer plus stop settles the turn exactly once and the steer degrades exactly once`() =
        runTest {
            val port = FakeTurnSteerPort()
            val chatPort = FakeChatPort()
            val messagePort = FakeMessagePort()
            val session = started(port, chatPort, messagePort)
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            val submitted = session.submitSteer("steer this").accepted()
            session.cancel()
            assertDegradedOnce(session, port, messagePort, submitted, "steer this")
            assertEquals(1, chatPort.persistTurnMessagesCalls.size)
            assertEquals("partial answer", session.snapshot().content)
            session.cancel()
            assertEquals(1, messagePort.messages().size)
            assertEquals(1, chatPort.persistTurnMessagesCalls.size)
        }

    @Test
    fun `submit and stop racing at settle degrades at most once and never consumes`() =
        runTest {
            val port = FakeTurnSteerPort()
            val chatPort = FakeChatPort()
            val messagePort = FakeMessagePort()
            val session = started(port, chatPort, messagePort)
            session.start()
            val submitted = async { session.submitSteer("race") }
            val cancelled = async { session.cancel() }
            val result = submitted.await()
            cancelled.await()
            assertEquals(TurnPhase.Terminal(TurnOutcome.Cancelled), session.phaseFor(assistantMessageId))
            assertEquals(1, chatPort.persistTurnMessagesCalls.size)
            assertTrue(session.sessionSteerMessages().isEmpty())
            assertTrue(session.consumedSteers().isEmpty())
            when (result) {
                is SteerSubmitResult.Accepted -> {
                    assertEquals(1, session.degradedHandoffs().size)
                    assertEquals("race", session.degradedHandoffs().single().plainUserText)
                    assertTrue(session.degradedHandoffs().single().sendImmediately)
                    assertEquals("race", messagePort.messages().single().content.text)
                    assertFalse(messagePort.messages().single().content.text.contains(SteeringEnvelope.MARKER))
                }
                SteerSubmitResult.RejectedNotActive -> {
                    assertTrue(session.degradedHandoffs().isEmpty())
                    assertTrue(messagePort.messages().isEmpty())
                }
                else -> error("unexpected $result")
            }
        }

    @Test
    fun `consume during THINKING appends one envelope and does not change the thinking prefix`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            session.applyGenerationState(MessageGenerationState.ThinkingLive("pondering the prefix", ModelType.DEFAULT))
            val before = session.snapshot()
            assertTrue(before.thinkingRaw.contains("pondering the prefix"))
            val consumed = session.consumeSubmitted("steer while thinking")
            val after = session.snapshot()
            assertPrefixUnchanged(before, after)
            assertEquals((before.transcriptSegments.maxOfOrNull { it.ordinal } ?: -1) + 1, consumed.transcriptOrdinal)
        }

    @Test
    fun `consume during a tool batch appends one envelope and does not change the tool batch`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            session.applyGenerationState(
                MessageGenerationState.ToolCallsStarted(
                    listOf(AgentToolCall(callId = "c1", name = "web_search", argumentsJson = """{"q":"cats"}""")),
                    ModelType.DEFAULT,
                ),
            )
            val before = session.snapshot()
            val beforeCall =
                before.transcriptSegments.filterIsInstance<MessageTranscriptSegment.ToolCalls>().single().calls.single()
            assertEquals(ToolCallStatus.RUNNING, beforeCall.status)
            session.consumeSubmitted("try the other query")
            val after = session.snapshot()
            assertPrefixUnchanged(before, after)
            val afterCall =
                after.transcriptSegments.filterIsInstance<MessageTranscriptSegment.ToolCalls>().single().calls.single()
            assertEquals(ToolCallStatus.RUNNING, afterCall.status)
            assertEquals("c1", afterCall.callId)
            assertEquals(beforeCall.argumentsJson, afterCall.argumentsJson)
        }

    @Test
    fun `consume during text generation appends one envelope and does not change the answer prefix`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("visible answer", ModelType.DEFAULT))
            val before = session.snapshot()
            assertEquals("visible answer", before.content)
            val consumed = session.consumeSubmitted("add a caveat")
            val after = session.snapshot()
            assertPrefixUnchanged(before, after)
            assertEquals("visible answer", after.content)
            assertEquals(1, session.sessionSteerMessages().size)
            assertEquals(SteeringEnvelope.modelFacing("add a caveat"), consumed.modelFacingText)
            assertFalse(consumed.modelFacingText.contains("mode"))
        }

    @Test
    fun `consume appends a UserSteer segment at the next ordinal and the next consume increments`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("visible answer", ModelType.DEFAULT))
            val first = session.consumeSubmitted("add a caveat")
            val afterFirst = session.snapshot().transcriptSegments
            assertEquals(
                MessageTranscriptSegment.UserSteer(ordinal = first.transcriptOrdinal, verbatim = "add a caveat"),
                afterFirst.last(),
            )
            assertEquals(1, first.transcriptOrdinal)
            val second = session.consumeSubmitted("and cite sources")
            val afterSecond = session.snapshot().transcriptSegments
            assertEquals(2, second.transcriptOrdinal)
            assertEquals(
                MessageTranscriptSegment.UserSteer(ordinal = 2, verbatim = "and cite sources"),
                afterSecond.last(),
            )
            assertEquals(afterFirst, afterSecond.dropLast(1))
        }

    @Test
    fun `answer text after a consumed steer opens a new segment instead of merging into the steer`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("first part", ModelType.DEFAULT))
            val consumed = session.consumeSubmitted("change direction")
            session.applyGenerationState(MessageGenerationState.GeneratingText("second part", ModelType.DEFAULT))
            val segments = session.snapshot().transcriptSegments
            assertEquals(
                MessageTranscriptSegment.UserSteer(
                    ordinal = consumed.transcriptOrdinal,
                    verbatim = "change direction",
                ),
                segments[1],
            )
            assertEquals(MessageTranscriptSegment.AssistantText(ordinal = 2, text = "second part"), segments[2])
            assertEquals("first partsecond part", session.snapshot().content)
        }

    @Test
    fun `retract while pending removes the steer`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val submitted = session.submitSteer("undo").accepted()
            assertEquals(SteerPhase.RETRACTED, session.retractSteer(submitted.id))
            assertEquals(SteerPhase.RETRACTED, port.load(submitted.id)?.phase)
            assertTrue(port.pending().isEmpty())
            val replacement = session.submitSteer("next").accepted()
            assertEquals("next", port.load(replacement.id)?.verbatim)
        }

    @Test
    fun `retract after consumption is a no-op and the steer stays consumed`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val submitted = session.submitSteer("kept").accepted()
            val consumed = session.consumePendingAtBoundary()
            assertEquals(SteerPhase.CONSUMED, session.retractSteer(submitted.id))
            assertEquals(consumed, session.consumedSteers().single())
            assertEquals(SteerPhase.CONSUMED, port.load(submitted.id)?.phase)
            assertEquals(SteeringEnvelope.modelFacing("kept"), session.sessionSteerMessages().single().content)
        }

    @Test
    fun `consume twice returns the envelope only on the first call`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            session.submitSteer("once").accepted()
            val first = session.consumePendingAtBoundary()
            val second = session.consumePendingAtBoundary()
            assertEquals(SteeringEnvelope.modelFacing("once"), first?.modelFacingText)
            assertNull(second)
            assertEquals(1, session.sessionSteerMessages().size)
        }

    @Test
    fun `consume that fails to persist leaves the steer pending`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val submitted = session.submitSteer("keep").accepted()
            port.failNextWrite = IllegalStateException("disk")
            assertThrows<IllegalStateException> { session.consumePendingAtBoundary() }

            assertEquals(SteerPhase.PENDING, port.load(submitted.id)?.phase)
            assertTrue(session.sessionSteerMessages().isEmpty())
            assertEquals(SteeringEnvelope.modelFacing("keep"), session.consumePendingAtBoundary()?.modelFacingText)
            assertEquals(SteerPhase.CONSUMED, port.load(submitted.id)?.phase)
        }

    @Test
    fun `submit after the pending steer is consumed is accepted as a new steer`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            val first = session.submitSteer("first").accepted()
            session.consumePendingAtBoundary()
            val second = session.submitSteer("second").accepted()
            val consumed = session.consumePendingAtBoundary()
            assertTrue(first.id != second.id)
            assertEquals(second.id, consumed?.id)
            assertEquals(
                listOf(SteeringEnvelope.modelFacing("first"), SteeringEnvelope.modelFacing("second")),
                session.sessionSteerMessages().map { it.content },
            )
            assertEquals(listOf(Role.USER, Role.USER), session.sessionSteerMessages().map { it.role })
        }

    @Test
    fun `settle with a pending steer degrades it and does not consume it`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messagePort = FakeMessagePort()
            val session = started(port, messagePort = messagePort)
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            val submitted = session.submitSteer("send next").accepted()
            session.execute {
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertDegradedOnce(session, port, messagePort, submitted, "send next", TurnOutcome.Finished)
            assertEquals("partial answer", session.snapshot().content)
        }

    // ENC-1267 (cloud over-ceiling leg): the Rust engine keeps a steer that
    // never folds queued and unsent (steer.rs). The Kotlin driver then fails,
    // so the Failed settle must degrade the queued steer plain, once, and
    // consume nothing.
    @Test
    fun `failed settle degrades a never-folded steer plain and consumes nothing`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messagePort = FakeMessagePort()
            val session = started(port, messagePort = messagePort)
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            val submitted = session.submitSteer("queued over the ceiling").accepted()
            val failure = IllegalStateException("engine failed over ceiling")

            val thrown =
                assertThrows<IllegalStateException> {
                    session.execute { throw failure }
                }

            assertSame(failure, thrown)
            val outcome = (session.phaseFor(assistantMessageId) as TurnPhase.Terminal).outcome as TurnOutcome.Failed
            assertEquals(TurnFailureKind.Classified(ChatInferenceFailureKind.UNKNOWN), outcome.failureKind)
            assertNotNull(outcome.correlationId)
            assertDegradedOnce(session, port, messagePort, submitted, "queued over the ceiling", outcome)
            assertNull(session.pendingSteer())
            assertEquals("partial answer", session.snapshot().content)
        }

    @Test
    fun `a council seat finish leaves a pending steer pending until the driver returns`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messagePort = FakeMessagePort()
            val session =
                started(
                    steerPort = port,
                    messagePort = messagePort,
                    mode = Mode.COUNCIL,
                    primaryModelType = ModelType.DRAFT_ONE,
                )
            session.start()
            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("one", ModelType.DRAFT_ONE))
                applyGenerationState(MessageGenerationState.GeneratingText("two", ModelType.DRAFT_TWO))
                val submitted = submitSteer("wait for the chair").accepted()
                applyGenerationState(MessageGenerationState.Finished(ModelType.DRAFT_ONE))
                assertTrue(messagePort.messages().isEmpty())
                assertEquals(SteerPhase.PENDING, port.load(submitted.id)?.phase)
                applyGenerationState(MessageGenerationState.Finished(ModelType.DRAFT_TWO))
            }

            assertEquals(1, session.degradedHandoffs().size)
            assertEquals("wait for the chair", messagePort.messages().single().content.text)
            val phase = port.load(session.degradedHandoffs().single().id)?.phase
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, phase)
        }

    @Test
    fun `a replacement session adopts a pending steer the fenced session did not hand off`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messagePort = FakeMessagePort()
            val first = started(port, messagePort = messagePort)
            first.start()
            first.applyGenerationState(MessageGenerationState.GeneratingText("partial", ModelType.DEFAULT))
            val submitted = first.submitSteer("keep me").accepted()
            first.fence()
            val second = started(port, messagePort = messagePort)
            second.start()
            val consumed = second.consumePendingAtBoundary()
            assertEquals(submitted.id, consumed?.id)
            assertEquals(SteeringEnvelope.modelFacing("keep me"), consumed?.modelFacingText)
            assertTrue(messagePort.messages().isEmpty())
            assertEquals(SteerPhase.CONSUMED, port.load(submitted.id)?.phase)
        }

    @Test
    fun `blank steer text is rejected and the slot stays empty`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            assertTrue(session.submitSteer("   ") is SteerSubmitResult.RejectedBlank)
            assertTrue(port.pending().isEmpty())
        }

    @Test
    fun `submit before the turn is active is rejected`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            assertTrue(session.submitSteer("early") is SteerSubmitResult.RejectedNotActive)
            assertTrue(port.pending().isEmpty())
        }

    @Test
    fun `a steer consumed before settle produces no handoff`() =
        runTest {
            val messagePort = FakeMessagePort()
            val session = started(FakeTurnSteerPort(), messagePort = messagePort)
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            session.consumeSubmitted("in flight")
            session.execute {
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }
            assertEquals(1, session.consumedSteers().size)
            assertTrue(session.degradedHandoffs().isEmpty())
            assertTrue(messagePort.messages().isEmpty())
        }

    // ENC-1232: a fold-consumed steer whose provider call never completed rolls
    // back to pending: stored phase, slot text, consumed list, and transcript
    // segment all return to the pre-consume state.
    @Test
    fun `rollback after consume returns the steer to pending and drops its segment`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val submitted = session.submitSteer("keep").accepted()
            session.consumePendingAtBoundary()
            assertEquals(1, session.snapshot().transcriptSegments.filterIsInstance<MessageTranscriptSegment.UserSteer>().size)

            assertTrue(session.rollbackFoldedSteer(submitted.id))

            assertEquals(SteerPhase.PENDING, port.load(submitted.id)?.phase)
            assertEquals(SteerRowText.UNPLACED_ORDINAL, port.load(submitted.id)?.ordinal)
            assertEquals("keep", session.pendingSteer()?.verbatim)
            assertEquals("keep", session.firstDeliverableVerbatim())
            assertTrue(session.sessionSteerMessages().isEmpty())
            assertTrue(session.consumedSteers().isEmpty())
            assertTrue(session.snapshot().transcriptSegments.none { it is MessageTranscriptSegment.UserSteer })
        }

    @Test
    fun `rollback only rolls back a consumed steer, once, for its own id`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            val submitted = session.submitSteer("once").accepted()
            assertFalse(session.rollbackFoldedSteer(submitted.id))

            session.consumePendingAtBoundary()
            assertFalse(session.rollbackFoldedSteer(SteerId("someone-else")))
            assertTrue(session.rollbackFoldedSteer(submitted.id))
            assertFalse(session.rollbackFoldedSteer(submitted.id))
            assertEquals(SteerPhase.PENDING, session.pendingSteer()?.phase)
        }

    @Test
    fun `a rolled back steer degrades plain once at settle and consumes nothing`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messagePort = FakeMessagePort()
            val session = started(port, messagePort = messagePort)
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            val submitted = session.submitSteer("send next").accepted()
            session.consumePendingAtBoundary()
            assertTrue(session.rollbackFoldedSteer(submitted.id))

            session.execute {
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertDegradedOnce(session, port, messagePort, submitted, "send next", TurnOutcome.Finished)
        }

    @Test
    fun `a rolled back steer re-consumes once with one segment`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            val submitted = session.submitSteer("again").accepted()
            session.consumePendingAtBoundary()
            assertTrue(session.rollbackFoldedSteer(submitted.id))

            val consumed = session.consumePendingAtBoundary()

            assertEquals(SteeringEnvelope.modelFacing("again"), consumed?.modelFacingText)
            assertEquals(
                listOf(SteeringEnvelope.modelFacing("again")),
                session.sessionSteerMessages().map { it.content },
            )
            assertEquals(1, session.snapshot().transcriptSegments.filterIsInstance<MessageTranscriptSegment.UserSteer>().size)
            assertNull(session.pendingSteer())
        }

    // ENC-1232 F2 + ENC-1355: rollback works by id against the stored row
    // even when a newer submit queued during the folded call, and the
    // restored steer re-enters at the queue head ahead of that newer steer.
    @Test
    fun `rollback by id reinserts at the queue head ahead of a newer submit`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val first = session.submitSteer("first").accepted()
            session.consumePendingAtBoundary()
            val second = session.submitSteer("second").accepted()

            assertTrue(session.rollbackFoldedSteer(first.id))

            assertEquals(SteerPhase.PENDING, port.load(first.id)?.phase)
            assertEquals(first.id, session.pendingSteer()?.id)
            assertEquals("first", session.firstDeliverableVerbatim())
            assertEquals(listOf(first.id, second.id), session.pendingSteers().map { it.id })
            assertTrue(session.consumedSteers().isEmpty())
            assertTrue(session.snapshot().transcriptSegments.none { it is MessageTranscriptSegment.UserSteer })
            // ENC-1355: the rolled-back head delivers before the newer steer.
            assertEquals(first.id, session.consumePendingAtBoundary()?.id)
            assertEquals(second.id, session.consumePendingAtBoundary()?.id)
        }

    // ENC-1355: the rolled-back steer sits at the queue head, so the host
    // consume lands on it once, appends exactly one segment, and leaves the
    // newer queued steer pending behind it.
    @Test
    fun `consume of the rolled back head steer consumes it once and leaves the newer steer pending`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val (first, second) = session.rollbackHeadPair(port)

            val consumed = session.consumePendingAtBoundary(first.id)

            assertEquals(first.id, consumed?.id)
            assertEquals(SteeringEnvelope.modelFacing("first steer"), consumed?.modelFacingText)
            assertEquals(SteerPhase.CONSUMED, port.load(first.id)?.phase)
            assertEquals(consumed?.transcriptOrdinal, port.load(first.id)?.ordinal)
            val segments =
                session.snapshot().transcriptSegments.filterIsInstance<MessageTranscriptSegment.UserSteer>()
            assertEquals(1, segments.size)
            assertEquals("first steer", segments.single().verbatim)
            assertEquals(consumed?.transcriptOrdinal, segments.single().ordinal)
            assertEquals(second.id, session.pendingSteer()?.id)
            assertEquals("second steer", session.firstDeliverableVerbatim())
            assertEquals(listOf(first.id), session.consumedSteers().map { it.id })
        }

    // ENC-1355: a second consume for an already consumed steer appends
    // no second segment and disturbs no queue entry.
    @Test
    fun `second consume by id appends no second segment and returns null`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val (first, second) = session.rollbackHeadPair(port)
            assertNotNull(session.consumePendingAtBoundary(first.id))

            val secondConsume = session.consumePendingAtBoundary(first.id)

            assertNull(secondConsume)
            val segments =
                session.snapshot().transcriptSegments.filterIsInstance<MessageTranscriptSegment.UserSteer>()
            assertEquals(1, segments.size)
            assertEquals("first steer", segments.single().verbatim)
            assertEquals(listOf(first.id), session.consumedSteers().map { it.id })
            assertEquals(SteerPhase.CONSUMED, port.load(first.id)?.phase)
            assertEquals(second.id, session.pendingSteer()?.id)
        }

    // ENC-1355: after the rolled-back head steer is consumed the turn-end
    // settle claims nothing pending for it: no plain degraded message is
    // saved and nothing can replay as a follow-up turn.
    @Test
    fun `consume by id then settle saves no plain degraded message`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messagePort = FakeMessagePort()
            val session = started(port, messagePort = messagePort)
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            val (first, second) = session.rollbackHeadPair(port)
            assertNotNull(session.consumePendingAtBoundary(first.id))
            assertNotNull(session.consumePendingAtBoundary())

            session.execute {
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertTrue(messagePort.messages().isEmpty())
            assertTrue(session.degradedHandoffs().isEmpty())
            assertEquals(SteerPhase.CONSUMED, port.load(first.id)?.phase)
            assertEquals(SteerPhase.CONSUMED, port.load(second.id)?.phase)
            assertEquals(listOf(first.id, second.id), session.consumedSteers().map { it.id })
        }

    // ENC-1232 F2: a fenced session's late rollback resolves to its replacement;
    // the stored CONSUMED row must still become PENDING and rescuable.
    @Test
    fun `rollback by id rescues a fenced session steer through its replacement`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messagePort = FakeMessagePort()
            val first = started(port, messagePort = messagePort)
            first.start()
            first.applyGenerationState(MessageGenerationState.GeneratingText("partial", ModelType.DEFAULT))
            val submitted = first.submitSteer("keep me").accepted()
            first.consumePendingAtBoundary()
            first.fence()
            val second = started(port, messagePort = messagePort)
            second.start()

            assertTrue(second.rollbackFoldedSteer(submitted.id))

            assertEquals(SteerPhase.PENDING, port.load(submitted.id)?.phase)
            assertEquals("keep me", second.pendingSteer()?.verbatim)
            val consumed = second.consumePendingAtBoundary()
            assertEquals(SteeringEnvelope.modelFacing("keep me"), consumed?.modelFacingText)
            assertTrue(messagePort.messages().isEmpty())
        }

    // ENC-1232 F3: a rolled-back steer is already folded engine-side, so retract
    // stays blocked until the re-consume resolves it.
    @Test
    fun `retract is blocked after rollback until the re-consume clears it`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val submitted = session.submitSteer("keep").accepted()
            session.consumePendingAtBoundary()
            assertTrue(session.rollbackFoldedSteer(submitted.id))

            assertEquals(SteerPhase.PENDING, session.retractSteer(submitted.id))
            assertNull(session.retractQueuedSteer(submitted.id))
            assertEquals(SteerPhase.PENDING, port.load(submitted.id)?.phase)
            assertEquals("keep", session.pendingSteer()?.verbatim)

            assertNotNull(session.consumePendingAtBoundary())
            assertEquals(SteerPhase.CONSUMED, session.retractSteer(submitted.id))
            assertEquals(SteerPhase.CONSUMED, port.load(submitted.id)?.phase)
        }

    @Test
    fun `a steer retracted before settle produces no handoff`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messagePort = FakeMessagePort()
            val session = started(port, messagePort = messagePort)
            session.start()
            val submitted = session.submitSteer("never mind").accepted()
            assertEquals("never mind", session.retractQueuedSteer(session.pendingSteers().single().id))
            session.execute {
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }
            assertEquals(SteerPhase.RETRACTED, port.load(submitted.id)?.phase)
            assertTrue(session.degradedHandoffs().isEmpty())
            assertTrue(messagePort.messages().isEmpty())
        }

    // ENC-1355: a fresh session adopts every stored pending steer for its
    // assistant message in FIFO order.
    @Test
    fun `a replacement session adopts three pending steers in FIFO order`() =
        runTest {
            val port = FakeTurnSteerPort()
            val first = started(port)
            first.start()
            val alpha = first.submitSteer("alpha").accepted()
            val bravo = first.submitSteer("bravo").accepted()
            val charlie = first.submitSteer("charlie").accepted()
            first.fence()

            val second = started(port)
            second.start()

            assertEquals(listOf(alpha.id, bravo.id, charlie.id), second.pendingSteers().map { it.id })
            assertEquals(alpha.id, second.pendingSteer()?.id)
            assertEquals("alpha", second.firstDeliverableVerbatim())
        }

    // ENC-1355: settle degrades the whole queue FIFO: three handoffs in
    // order and three plain messages saved in order, none consumed.
    @Test
    fun `settle drains all queued steers FIFO into plain messages and handoffs`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messagePort = FakeMessagePort()
            val session = started(port, messagePort = messagePort)
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            val alpha = session.submitSteer("alpha").accepted()
            val bravo = session.submitSteer("bravo").accepted()
            val charlie = session.submitSteer("charlie").accepted()

            session.execute {
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertEquals(listOf(alpha.id, bravo.id, charlie.id), session.degradedHandoffs().map { it.id })
            assertEquals(listOf("alpha", "bravo", "charlie"), session.degradedHandoffs().map { it.plainUserText })
            assertEquals(listOf("alpha", "bravo", "charlie"), messagePort.messages().map { it.content.text })
            assertTrue(session.degradedHandoffs().all { it.sendImmediately })
            assertTrue(session.consumedSteers().isEmpty())
            assertTrue(session.sessionSteerMessages().isEmpty())
            assertTrue(port.pending().isEmpty())
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(alpha.id)?.phase)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(bravo.id)?.phase)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(charlie.id)?.phase)
            assertNull(session.pendingSteer())
        }

    // ENC-1355: a steer consumed before settle leaves the drain nothing to
    // save for it; the steers still pending degrade plain, in order.
    @Test
    fun `settle degrades only the steers still pending after a consume`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messagePort = FakeMessagePort()
            val session = started(port, messagePort = messagePort)
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            val alpha = session.submitSteer("alpha").accepted()
            val bravo = session.submitSteer("bravo").accepted()
            assertEquals(alpha.id, session.consumePendingAtBoundary()?.id)

            session.execute {
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertEquals(listOf(bravo.id), session.degradedHandoffs().map { it.id })
            assertEquals(listOf("bravo"), messagePort.messages().map { it.content.text })
            assertEquals(SteerPhase.CONSUMED, port.load(alpha.id)?.phase)
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(bravo.id)?.phase)
        }

    // ENC-1355: holding the head steer suspends its delivery. Peek and
    // boundary consume take the next steer; the held steer stays pending
    // until released, then delivers next.
    @Test
    fun `holding the head steer skips it at the boundary until released`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val first = session.submitSteer("held head").accepted()
            val second = session.submitSteer("next up").accepted()

            assertFalse(session.holdSteer(SteerId("ghost")))
            assertTrue(session.holdSteer(first.id))
            assertEquals(second.id, session.pendingSteer()?.id)
            assertEquals("next up", session.firstDeliverableVerbatim())
            assertEquals(
                listOf(first.id to true, second.id to false),
                session.observeQueue().value.map { queued -> queued.row.id to queued.held },
            )

            val consumed = session.consumePendingAtBoundary()
            assertEquals(second.id, consumed?.id)
            assertEquals(SteerPhase.PENDING, port.load(first.id)?.phase)
            assertEquals(listOf(first.id), session.pendingSteers().map { it.id })
            assertNull(session.firstDeliverableVerbatim())

            assertTrue(session.releaseSteer(first.id))
            assertFalse(session.releaseSteer(first.id))
            assertEquals(first.id, session.consumePendingAtBoundary()?.id)
            assertEquals(SteerPhase.CONSUMED, port.load(first.id)?.phase)
        }

    // ENC-1355: boundary delivery still skips a held steer, but a by-id
    // consume claims it: the fold raced the hold, so delivery already
    // happened engine-side. The claim consumes once, leaves the queue, and
    // the hold goes with the entry.
    @Test
    fun `consume by id claims a held steer whose fold raced the hold`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val held = session.submitSteer("editing this").accepted()
            val next = session.submitSteer("deliver me").accepted()
            assertTrue(session.holdSteer(held.id))

            // Boundary consume still skips the held head.
            assertEquals(next.id, session.consumePendingAtBoundary()?.id)
            assertEquals(SteerPhase.PENDING, port.load(held.id)?.phase)

            // The by-id consume for the held id claims it exactly once.
            val consumed = session.consumePendingAtBoundary(held.id)
            assertEquals(held.id, consumed?.id)
            assertEquals(SteeringEnvelope.modelFacing("editing this"), consumed?.modelFacingText)
            assertEquals(SteerPhase.CONSUMED, port.load(held.id)?.phase)
            assertTrue(session.pendingSteers().isEmpty())
            assertTrue(session.observeQueue().value.isEmpty())
            assertEquals(listOf(next.id, held.id), session.consumedSteers().map { it.id })

            assertNull(session.consumePendingAtBoundary(held.id))
            assertEquals(2, session.consumedSteers().size)
        }

    // ENC-1355: settle drain stops at a held head entry. Rows ahead degrade
    // plain; the held steer and everything behind it stay PENDING.
    @Test
    fun `settle drain stops at a held steer and leaves it and later steers pending`() =
        runTest {
            val port = FakeTurnSteerPort()
            val messagePort = FakeMessagePort()
            val session = started(port, messagePort = messagePort)
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            val alpha = session.submitSteer("alpha").accepted()
            val held = session.submitSteer("held bravo").accepted()
            val charlie = session.submitSteer("charlie").accepted()
            assertTrue(session.holdSteer(held.id))

            session.execute {
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertEquals(listOf(alpha.id), session.degradedHandoffs().map { it.id })
            assertEquals(listOf("alpha"), messagePort.messages().map { it.content.text })
            assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(alpha.id)?.phase)
            assertEquals(SteerPhase.PENDING, port.load(held.id)?.phase)
            assertEquals(SteerPhase.PENDING, port.load(charlie.id)?.phase)
            assertEquals(listOf(held.id, charlie.id), session.pendingSteers().map { it.id })
            assertEquals(listOf(held.id, charlie.id), port.pending().map { it.id })
            assertTrue(session.consumedSteers().isEmpty())
        }

    // ENC-1355: edit-save updates the verbatim and releases the hold in one
    // call, so the edited steer is deliverable right away.
    @Test
    fun `save steer verbatim updates the text and releases the hold together`() =
        runTest {
            val session = started(FakeTurnSteerPort())
            session.start()
            val held = session.submitSteer("draft words").accepted()
            val witness = session.submitSteer("witness").accepted()
            assertTrue(session.holdSteer(held.id))

            assertTrue(session.saveSteerVerbatim(held.id, "edited words"))

            assertEquals(
                listOf("edited words" to false, "witness" to false),
                session.observeQueue().value.map { queued -> queued.row.verbatim to queued.held },
            )
            assertEquals(held.id, session.pendingSteer()?.id)
            assertEquals("edited words", session.firstDeliverableVerbatim())
            assertFalse(session.saveSteerVerbatim(SteerId("ghost"), "nobody"))
            assertEquals(witness.id, session.pendingSteers().last().id)
        }

    // ENC-1355: editing a held pending steer rewrites its verbatim in the
    // store and the queue; blank edits reject.
    @Test
    fun `update verbatim rewrites a held pending steer and rejects blank text`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val held = session.submitSteer("draft words").accepted()
            val witness = session.submitSteer("witness").accepted()
            assertTrue(session.holdSteer(held.id))

            assertTrue(session.updateSteerVerbatim(held.id, "edited words"))

            assertEquals("edited words", port.load(held.id)?.verbatim)
            assertEquals("edited words", session.pendingSteers().first { it.id == held.id }.verbatim)
            assertEquals("witness", session.firstDeliverableVerbatim())
            assertFalse(session.updateSteerVerbatim(held.id, "   "))
            assertEquals("edited words", port.load(held.id)?.verbatim)
            assertTrue(session.releaseSteer(held.id))
            assertEquals(SteeringEnvelope.modelFacing("edited words"), session.consumePendingAtBoundary()?.modelFacingText)
            assertEquals(witness.id, session.pendingSteer()?.id)
        }

    // ENC-1355: a consumed steer's verbatim is frozen at the folded text;
    // a late edit refuses and the transcript segment keeps the original.
    @Test
    fun `update verbatim refuses a consumed steer and keeps the folded segment`() =
        runTest {
            val port = FakeTurnSteerPort()
            val session = started(port)
            session.start()
            val submitted = session.submitSteer("folded words").accepted()
            session.consumePendingAtBoundary()

            assertFalse(session.updateSteerVerbatim(submitted.id, "late words"))

            assertEquals("folded words", port.load(submitted.id)?.verbatim)
            assertEquals(
                listOf("folded words"),
                session.snapshot().transcriptSegments.filterIsInstance<MessageTranscriptSegment.UserSteer>().map { segment -> segment.verbatim },
            )
            assertFalse(session.updateSteerVerbatim(SteerId("ghost"), "late words"))
        }

    // ENC-1355: mirror the rollback-by-id setup (consume first, submit second,
    // roll first back) so the first steer is PENDING again at the queue head,
    // ahead of the newer second steer.
    private suspend fun TurnSession.rollbackHeadPair(port: FakeTurnSteerPort): Pair<SteerRow, SteerRow> {
        val first = submitSteer("first steer").accepted()
        consumePendingAtBoundary()
        val second = submitSteer("second steer").accepted()
        assertTrue(rollbackFoldedSteer(first.id))
        assertEquals(SteerPhase.PENDING, port.load(first.id)?.phase)
        assertEquals(first.id, pendingSteer()?.id)
        assertEquals("first steer", firstDeliverableVerbatim())
        return first to second
    }

    private fun TurnSession.snapshot(): MessageSnapshot = currentSnapshot().messages.getValue(assistantMessageId)

    private suspend fun TurnSession.consumeSubmitted(verbatim: String): ConsumedSteer {
        submitSteer(verbatim).accepted()
        val consumed = consumePendingAtBoundary()
        assertEquals(SteeringEnvelope.modelFacing(verbatim), consumed?.modelFacingText)
        assertEquals(verbatim, consumed?.verbatim)
        assertTrue(sessionSteerMessages().map { it.content }.contains(consumed?.modelFacingText))
        assertTrue(sessionSteerMessages().all { it.role == Role.USER })
        assertEquals(1, consumed?.modelFacingText?.split(SteeringEnvelope.MARKER)?.size?.minus(1))
        return checkNotNull(consumed)
    }

    // ENC-1210: consume appends exactly one UserSteer segment after the
    // untouched prefix; content and thinking buffers never change. Segment
    // shape comparison ignores thinking end/duration fields, which the steer
    // boundary legitimately seals on an open thinking segment.
    private fun assertPrefixUnchanged(
        before: MessageSnapshot,
        after: MessageSnapshot,
    ) {
        assertEquals(before.transcriptSegments.prefixShape(), after.transcriptSegments.dropLast(1).prefixShape())
        assertTrue(after.transcriptSegments.last() is MessageTranscriptSegment.UserSteer)
        assertEquals(before.content, after.content)
        assertEquals(before.thinkingRaw, after.thinkingRaw)
    }

    private fun List<MessageTranscriptSegment>.prefixShape(): List<Any> =
        map { segment ->
            when (segment) {
                is MessageTranscriptSegment.Thinking -> "thinking:${segment.text}"
                is MessageTranscriptSegment.AssistantText -> "answer:${segment.text}"
                is MessageTranscriptSegment.ToolCalls -> segment.calls
                is MessageTranscriptSegment.UserSteer -> "steer:${segment.verbatim}"
            }
        }

    private suspend fun assertDegradedOnce(
        session: TurnSession,
        port: TurnSteerPort,
        messagePort: FakeMessagePort,
        submitted: SteerRow,
        verbatim: String,
        outcome: TurnOutcome = TurnOutcome.Cancelled,
    ) {
        assertEquals(TurnPhase.Terminal(outcome), session.phaseFor(assistantMessageId))
        assertTrue(session.sessionSteerMessages().isEmpty())
        assertTrue(session.consumedSteers().isEmpty())
        val handoff = session.degradedHandoffs().single()
        assertEquals(submitted.id, handoff.id)
        assertEquals(verbatim, handoff.plainUserText)
        assertEquals(MessageId(submitted.id.value), handoff.userMessageId)
        assertTrue(handoff.sendImmediately)
        assertFalse(handoff.plainUserText.contains(SteeringEnvelope.MARKER))
        val saved = messagePort.messages().single()
        assertEquals(handoff.userMessageId, saved.id)
        assertEquals(verbatim, saved.content.text)
        assertEquals(Role.USER, saved.role)
        assertEquals(MessageState.COMPLETE, saved.messageState)
        assertNotNull(saved.createdAt)
        assertEquals(saved.createdAt, saved.updatedAt)
        assertEquals(SteerPhase.DEGRADED_TO_NEXT_TURN, port.load(submitted.id)?.phase)
    }
}

// ENC-1355: first deliverable (non-held) queued verbatim, for legs that
// pinned the deleted single-steer text observation.
private fun TurnSession.firstDeliverableVerbatim(): String? =
    observeQueue().value.firstOrNull { queued -> !queued.held }?.row?.verbatim

private fun SteerSubmitResult.accepted(): SteerRow {
    assertTrue(this is SteerSubmitResult.Accepted)
    return (this as SteerSubmitResult.Accepted).row
}

private class GatedSteerPort(
    private val inner: FakeTurnSteerPort = FakeTurnSteerPort(),
) : TurnSteerPort {
    var gateInsert: Boolean = false
    val insertEntered = CompletableDeferred<Unit>()
    val releaseInsert = CompletableDeferred<Unit>()

    override suspend fun insertPending(row: SteerRow): Boolean {
        if (gateInsert) {
            insertEntered.complete(Unit)
            releaseInsert.await()
        }
        return inner.insertPending(row)
    }

    override suspend fun updatePendingVerbatim(
        id: SteerId,
        verbatim: String,
    ): Boolean = inner.updatePendingVerbatim(id, verbatim)

    override suspend fun transition(
        row: SteerRow,
        from: SteerPhase,
    ): Boolean = inner.transition(row, from)

    override suspend fun load(id: SteerId): SteerRow? = inner.load(id)

    override suspend fun pending(): List<SteerRow> = inner.pending()

    override suspend fun degraded(): List<SteerRow> = inner.degraded()
}
