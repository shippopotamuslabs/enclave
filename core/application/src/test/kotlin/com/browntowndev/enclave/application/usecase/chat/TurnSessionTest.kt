package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.EmbeddingEnginePort
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FatalTestError
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.SNAPSHOT_COALESCE_WINDOW_MS
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.chat.TurnFailureKind
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.TurnPhaseDropReason
import com.browntowndev.enclave.domain.model.chat.TurnPhaseEvent
import com.browntowndev.enclave.domain.model.chat.TurnPhaseTransition
import com.browntowndev.enclave.domain.model.chat.TurnStage
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class TurnSessionTest {
    private val chatId = ChatId("chat")
    private val userMessageId = MessageId("user")
    private val assistantMessageId = MessageId("assistant")
    private val key = ActiveChatTurnKey(chatId, assistantMessageId)

    @Test
    fun `start creates PROCESSING row and publishes Active snapshot`() =
        runTest {
            val chatPort = FakeChatPort()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session = session(mode = Mode.COUNCIL, chatPort = chatPort, snapshotPort = snapshotPort)

            session.start()

            assertEquals(1, chatPort.createAssistantMessageCalls.size)
            val createdRow = chatPort.messages().single()
            assertEquals(MessageState.PROCESSING, createdRow.messageState)
            assertEquals(TurnPhase.Active(TurnStage.LOADING), session.phaseFor(createdRow.id))
            val published = snapshotPort.publishes.last().second
            val publishedSnapshot = published.messages.getValue(createdRow.id)
            assertFalse(publishedSnapshot.isComplete)
            assertEquals(MessageState.ENGINE_LOADING, publishedSnapshot.messageState)
        }

    @Test
    fun `persist Exception on finish settles NotSaved and still publishes terminal snapshot`() =
        runTest {
            val chatPort = FakeChatPort().apply { persistTurnMessagesFailure = IllegalStateException("db write failed") }
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session = session(chatPort = chatPort, snapshotPort = snapshotPort)

            session.start()
            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertEquals(TurnPhase.Terminal(TurnOutcome.NotSaved), session.phaseFor(assistantMessageId))
            val published = snapshotPort.publishes.last().second.messages.getValue(assistantMessageId)
            assertTrue(published.isComplete)
            assertTrue(published.completedButNotSaved)
            assertEquals("answer", published.content)
        }

    @Test
    fun `persist Error on finish settles NotSaved and still publishes terminal snapshot`() =
        runTest {
            val chatPort = FakeChatPort().apply { persistTurnMessagesFailure = FatalTestError(4) }
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session = session(chatPort = chatPort, snapshotPort = snapshotPort)

            session.start()
            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertEquals(TurnPhase.Terminal(TurnOutcome.NotSaved), session.phaseFor(assistantMessageId))
            val published = snapshotPort.publishes.last().second.messages.getValue(assistantMessageId)
            assertTrue(published.isComplete)
            assertTrue(published.completedButNotSaved)
        }

    @Test
    fun `stream ending without terminal event settles Failed StreamEndedWithoutTerminal`() =
        runTest {
            val session = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            session.start()

            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("partial", ModelType.DEFAULT))
            }

            assertEquals(
                TurnPhase.Terminal(TurnOutcome.Failed(TurnFailureKind.StreamEndedWithoutTerminal)),
                session.phaseFor(assistantMessageId),
            )
        }

    @Test
    fun `driver exception settles Failed with classified kind and rethrows`() =
        runTest {
            val session = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            session.start()
            val failure = IllegalStateException("driver blew up")

            val thrown =
                assertThrows<IllegalStateException> {
                    session.execute {
                        applyGenerationState(MessageGenerationState.GeneratingText("partial", ModelType.DEFAULT))
                        throw failure
                    }
                }

            assertSame(failure, thrown)
            val outcome = (session.phaseFor(assistantMessageId) as TurnPhase.Terminal).outcome as TurnOutcome.Failed
            assertEquals(TurnFailureKind.Classified(ChatInferenceFailureKind.UNKNOWN), outcome.failureKind)
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `driver cancellation settles Cancelled`() =
        runTest {
            val session = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            session.start()

            val deferred =
                async {
                    session.execute { awaitCancellation() }
                }
            runCurrent()
            deferred.cancel()
            deferred.join()

            assertTrue(deferred.isCancelled)
            assertEquals(TurnPhase.Terminal(TurnOutcome.Cancelled), session.phaseFor(assistantMessageId))
        }

    @Test
    fun `started tool call with no finish is cancelled in the persisted snapshot on cancel`() =
        runTest {
            val chatPort = FakeChatPort()
            val session = session(chatPort = chatPort, snapshotPort = FakeActiveChatTurnSnapshotPort())
            session.start()

            session.execute {
                applyGenerationState(
                    MessageGenerationState.ToolCallsStarted(
                        listOf(
                            AgentToolCall(callId = "c1", name = "web_search", argumentsJson = """{"query":"cats"}"""),
                        ),
                        ModelType.DEFAULT,
                    ),
                )
                cancel()
            }

            assertEquals(TurnPhase.Terminal(TurnOutcome.Cancelled), session.phaseFor(assistantMessageId))
            val persisted =
                chatPort.persistTurnMessagesCalls.flatten().single { it.messageId == assistantMessageId }
            val record =
                persisted.transcriptSegments
                    .filterIsInstance<MessageTranscriptSegment.ToolCalls>()
                    .single()
                    .calls
                    .single()
            assertEquals(ToolCallStatus.CANCELLED, record.status)
        }

    @Test
    fun `started tool call with no finish is interrupted in the persisted snapshot on finish`() =
        runTest {
            val chatPort = FakeChatPort()
            val session = session(chatPort = chatPort, snapshotPort = FakeActiveChatTurnSnapshotPort())
            session.start()

            session.execute {
                applyGenerationState(
                    MessageGenerationState.ToolCallsStarted(
                        listOf(
                            AgentToolCall(callId = "c1", name = "web_search", argumentsJson = """{"query":"cats"}"""),
                        ),
                        ModelType.DEFAULT,
                    ),
                )
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), session.phaseFor(assistantMessageId))
            val persisted =
                chatPort.persistTurnMessagesCalls.flatten().single { it.messageId == assistantMessageId }
            val record =
                persisted.transcriptSegments
                    .filterIsInstance<MessageTranscriptSegment.ToolCalls>()
                    .single()
                    .calls
                    .single()
            assertEquals(ToolCallStatus.INTERRUPTED, record.status)
        }

    // Persist-level Failed pin (ENC-1196 R2 note / ENC-1215): a driver
    // failure with a tool call still RUNNING persists that record as
    // INTERRUPTED at the persist boundary, matching the Cancelled and
    // Finished siblings above.
    @Test
    fun `started tool call with no finish is interrupted in the persisted snapshot on driver failure`() =
        runTest {
            val chatPort = FakeChatPort()
            val session = session(chatPort = chatPort, snapshotPort = FakeActiveChatTurnSnapshotPort())
            session.start()
            val failure = IllegalStateException("driver blew up")

            val thrown =
                assertThrows<IllegalStateException> {
                    session.execute {
                        applyGenerationState(
                            MessageGenerationState.ToolCallsStarted(
                                listOf(
                                    AgentToolCall(
                                        callId = "c1",
                                        name = "web_search",
                                        argumentsJson = """{"query":"cats"}""",
                                    ),
                                ),
                                ModelType.DEFAULT,
                            ),
                        )
                        throw failure
                    }
                }

            assertSame(failure, thrown)
            val outcome = (session.phaseFor(assistantMessageId) as TurnPhase.Terminal).outcome
            assertTrue(outcome is TurnOutcome.Failed, outcome.toString())
            val persisted =
                chatPort.persistTurnMessagesCalls.flatten().single { it.messageId == assistantMessageId }
            val record =
                persisted.transcriptSegments
                    .filterIsInstance<MessageTranscriptSegment.ToolCalls>()
                    .single()
                    .calls
                    .single()
            assertEquals(ToolCallStatus.INTERRUPTED, record.status)
        }

    @Test
    fun `late event after terminal is dropped and logged`() =
        runTest {
            val droppedSeen = mutableListOf<TurnPhaseTransition.Dropped>()
            val session =
                session(
                    chatPort = FakeChatPort(),
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    onDropped = { droppedSeen += it },
                )
            session.start()
            session.execute {
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            session.offer(assistantMessageId, TurnPhaseEvent.AdvanceTo(TurnStage.GENERATING))

            assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), session.phaseFor(assistantMessageId))
            assertEquals(1, droppedSeen.size)
            assertEquals(TurnPhaseDropReason.TERMINAL_PHASE, droppedSeen.single().reason)
            assertEquals(droppedSeen, session.droppedEventsSnapshot)
        }

    @Test
    fun `stage regression is dropped and logged without moving the phase`() =
        runTest {
            val droppedSeen = mutableListOf<TurnPhaseTransition.Dropped>()
            val session =
                session(
                    chatPort = FakeChatPort(),
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    onDropped = { droppedSeen += it },
                )
            session.start()
            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                // Tool-loop shape: THINKING after GENERATING must not regress the phase.
                applyGenerationState(MessageGenerationState.ThinkingLive("again", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), session.phaseFor(assistantMessageId))
            assertEquals(listOf(TurnPhaseDropReason.STAGE_REGRESSION), droppedSeen.map { it.reason })
        }

    @Test
    fun `runRegistered registers during the block and removes after success and failure`() =
        runTest {
            val registry = TurnSessionRegistry()
            val okSession = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            var registeredDuringBlock = false
            registry.runRegistered(okSession) {
                registeredDuringBlock = registry.sessionFor(key) === okSession
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }
            assertTrue(registeredDuringBlock)
            assertNull(registry.sessionFor(key))

            val failingSession =
                session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            var thrown: Throwable? = null
            try {
                registry.runRegistered(failingSession) {
                    throw IllegalStateException("driver boom")
                }
            } catch (e: IllegalStateException) {
                thrown = e
            }
            assertEquals("driver boom", thrown?.message)
            assertNull(registry.sessionFor(key))
            assertTrue(
                (failingSession.phaseFor(assistantMessageId) as? TurnPhase.Terminal)?.outcome is TurnOutcome.Failed,
            )
        }

    // Row 2 (ENC-1194/ENC-1215): a failure at submit time, before the driver
    // block ever runs, surfaces synchronously to the runRegistered caller
    // and leaves no turn registered afterwards.
    @Test
    fun `runRegistered surfaces a start failure to the caller and leaves no registered turn`() =
        runTest {
            val registry = TurnSessionRegistry()
            val chatPort = FakeChatPort()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session = session(chatPort = chatPort, snapshotPort = snapshotPort)
            val failure = IllegalStateException("publish failed")
            snapshotPort.publishFailure = failure
            var blockRan = false

            val thrown =
                assertThrows<IllegalStateException> {
                    registry.runRegistered(session) {
                        blockRan = true
                    }
                }

            assertSame(failure, thrown)
            assertFalse(blockRan)
            assertNull(registry.sessionFor(key))
            assertTrue(registry.keysSnapshot().isEmpty())
            assertTrue(snapshotPort.publishes.isEmpty())
            assertTrue(chatPort.persistTurnMessagesCalls.isEmpty())
        }

    @Test
    fun `registry cancel touches only its own key`() =
        runTest {
            val registry = TurnSessionRegistry()
            val sessionA = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            val snapshotPortB = FakeActiveChatTurnSnapshotPort()
            val keyB = ActiveChatTurnKey(chatId, MessageId("assistant-b"))
            val sessionB =
                session(
                    chatPort = FakeChatPort(),
                    snapshotPort = snapshotPortB,
                    keyOverride = keyB,
                )
            sessionA.start()
            sessionB.start()
            registry.register(sessionA)
            registry.register(sessionB)
            val publishesBBefore = snapshotPortB.publishes.size

            registry.cancel(key)

            assertEquals(TurnPhase.Terminal(TurnOutcome.Cancelled), sessionA.phaseFor(assistantMessageId))
            assertEquals(TurnPhase.Active(TurnStage.LOADING), sessionB.phaseFor(keyB.assistantMessageId))
            assertEquals(publishesBBefore, snapshotPortB.publishes.size)
        }

    @Test
    fun `cancel makes the owning session the only writer of the Cancelled row and snapshot`() =
        runTest {
            val chatPort = FakeChatPort()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session = session(chatPort = chatPort, snapshotPort = snapshotPort)
            val registry = TurnSessionRegistry()
            session.start()
            session.applyGenerationState(MessageGenerationState.GeneratingText("partial answer", ModelType.DEFAULT))
            registry.register(session)
            val persistCallsBefore = chatPort.persistTurnMessagesCalls.size

            registry.cancel(key)

            assertEquals(TurnPhase.Terminal(TurnOutcome.Cancelled), session.phaseFor(assistantMessageId))
            val persisted = chatPort.persistTurnMessagesCalls.drop(persistCallsBefore).flatten()
            val row = persisted.single { it.messageId == assistantMessageId }
            assertEquals(MessageState.CANCELLED, row.messageState)
            assertEquals("partial answer", row.content)
            val published = snapshotPort.publishes.last().second.messages.getValue(assistantMessageId)
            assertTrue(published.isComplete)
            assertEquals(MessageState.CANCELLED, published.messageState)
        }

    @Test
    fun `cancel for an unknown key writes nothing`() =
        runTest {
            val chatPort = FakeChatPort()
            val registry = TurnSessionRegistry()

            registry.cancel(ActiveChatTurnKey(chatId, MessageId("unknown")))

            assertTrue(chatPort.persistTurnMessagesCalls.isEmpty())
            assertTrue(chatPort.updateMessageStateCalls.isEmpty())
        }

    @Test
    fun `whole-turn terminal settle persists all messages in one call`() =
        runTest {
            val chatPort = FakeChatPort()
            val session =
                session(
                    mode = Mode.COUNCIL,
                    chatPort = chatPort,
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    primaryModelType = ModelType.DRAFT_ONE,
                )
            chatPort.seedMessages(
                listOf(Message(id = assistantMessageId, chatId = chatId, content = Content(""), role = Role.ASSISTANT)),
            )
            session.start()

            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("one", ModelType.DRAFT_ONE))
                applyGenerationState(MessageGenerationState.GeneratingText("two", ModelType.DRAFT_TWO))
            }

            assertEquals(1, chatPort.persistTurnMessagesCalls.size)
            assertEquals(2, chatPort.persistTurnMessagesCalls.single().size)
            val stored = chatPort.messages()
            assertEquals(setOf("one", "two"), stored.map { it.content.text }.toSet())
            // No explicit finish: the settle is StreamEndedWithoutTerminal,
            // which durably persists FAILED + TRANSPORT_FAILURE (slice G).
            assertTrue(stored.all { it.messageState == MessageState.FAILED })
            assertTrue(stored.all { it.failureKind == "TRANSPORT_FAILURE" })
        }

    @Test
    fun `non-council states typed with another model type still route and finish`() =
        runTest {
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session = session(chatPort = FakeChatPort(), snapshotPort = snapshotPort)
            session.start()

            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.MAIN))
                applyGenerationState(MessageGenerationState.Finished(ModelType.MAIN))
            }

            assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), session.phaseFor(assistantMessageId))
            val published = snapshotPort.publishes.last().second.messages.getValue(assistantMessageId)
            assertEquals("answer", published.content)
        }

    @Test
    fun `terminal event for unknown message inside failing execute does not mask driver error`() =
        runTest {
            val droppedSeen = mutableListOf<TurnPhaseTransition.Dropped>()
            val session =
                session(
                    chatPort = FakeChatPort(),
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    onDropped = { droppedSeen += it },
                )
            session.start()
            val failure = IllegalStateException("driver blew up")
            val unknownId = MessageId("unknown")

            val thrown =
                assertThrows<IllegalStateException> {
                    session.execute {
                        offer(unknownId, TurnPhaseEvent.Finish)
                        throw failure
                    }
                }

            assertSame(failure, thrown)
            val outcome = (session.phaseFor(assistantMessageId) as TurnPhase.Terminal).outcome as TurnOutcome.Failed
            assertEquals(TurnFailureKind.Classified(ChatInferenceFailureKind.UNKNOWN), outcome.failureKind)
            // No phantom phase survives for the unknown id, and the execute
            // settle does not record a second UNKNOWN_MESSAGE drop for it.
            assertEquals(null, session.phaseFor(unknownId))
            assertEquals(1, droppedSeen.count { it.reason == TurnPhaseDropReason.UNKNOWN_MESSAGE })
        }

    @Test
    fun `settle publish failure is suppressed onto driver error`() =
        runTest {
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session = session(chatPort = FakeChatPort(), snapshotPort = snapshotPort)
            session.start()
            val failure = IllegalStateException("driver blew up")
            val publishError = IllegalStateException("publish failed")

            val thrown =
                assertThrows<IllegalStateException> {
                    session.execute {
                        applyGenerationState(MessageGenerationState.GeneratingText("partial", ModelType.DEFAULT))
                        snapshotPort.publishFailure = publishError
                        throw failure
                    }
                }

            assertSame(failure, thrown)
            assertEquals(1, thrown.suppressed.size)
            assertEquals(publishError.message, thrown.suppressed.single().message)
            val outcome = (session.phaseFor(assistantMessageId) as TurnPhase.Terminal).outcome as TurnOutcome.Failed
            assertEquals(TurnFailureKind.Classified(ChatInferenceFailureKind.UNKNOWN), outcome.failureKind)
        }

    @Test
    fun `late generating text after terminal does not change accumulated content`() =
        runTest {
            val droppedSeen = mutableListOf<TurnPhaseTransition.Dropped>()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session =
                session(
                    chatPort = FakeChatPort(),
                    snapshotPort = snapshotPort,
                    onDropped = { droppedSeen += it },
                )
            session.start()
            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }
            val publishesBefore = snapshotPort.publishes.size

            session.applyGenerationState(MessageGenerationState.GeneratingText("late", ModelType.DEFAULT))

            assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), session.phaseFor(assistantMessageId))
            assertEquals(publishesBefore, snapshotPort.publishes.size)
            val published = snapshotPort.publishes.last().second.messages.getValue(assistantMessageId)
            assertEquals("answer", published.content)
            assertEquals(TurnPhaseDropReason.TERMINAL_PHASE, droppedSeen.last().reason)
        }

    @Test
    fun `phase and drop snapshots are copies isolated from later changes`() =
        runTest {
            val session = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            session.start()
            session.execute {
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }
            val phasesBefore = session.phasesSnapshot()
            val dropsBefore = session.droppedEventsSnapshot

            session.offer(assistantMessageId, TurnPhaseEvent.AdvanceTo(TurnStage.GENERATING))

            assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), phasesBefore.getValue(assistantMessageId))
            assertEquals(0, dropsBefore.size)
            assertEquals(1, session.droppedEventsSnapshot.size)
        }

    @Test
    fun `register fences evicted session for same key`() =
        runTest {
            val registry = TurnSessionRegistry()
            val sessionA = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            val sessionB = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            sessionA.start()
            sessionB.start()
            registry.register(sessionA)

            registry.register(sessionB)

            assertEquals(TurnPhase.Terminal(TurnOutcome.Cancelled), sessionA.phaseFor(assistantMessageId))
            assertEquals(TurnPhase.Active(TurnStage.LOADING), sessionB.phaseFor(assistantMessageId))
            assertSame(sessionB, registry.sessionFor(key))
        }

    @Test
    fun `remove with expected session only removes that session`() {
        val registry = TurnSessionRegistry()
        val sessionA = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
        val sessionB = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
        registry.register(sessionA)

        assertFalse(registry.remove(key, sessionB))
        assertSame(sessionA, registry.sessionFor(key))
        assertTrue(registry.remove(key, sessionA))
        assertEquals(null, registry.sessionFor(key))
    }

    @Test
    fun `complete but not saved commits without a persist attempt`() =
        runTest {
            val chatPort = FakeChatPort()
            val session = session(chatPort = chatPort, snapshotPort = FakeActiveChatTurnSnapshotPort())
            session.start()

            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                applyGenerationState(
                    MessageGenerationState.CompletedButNotSaved(ModelType.DEFAULT, IllegalStateException("db")),
                )
            }

            assertEquals(TurnPhase.Terminal(TurnOutcome.NotSaved), session.phaseFor(assistantMessageId))
            assertEquals(0, chatPort.persistTurnMessagesCalls.size)
        }

    @Test
    fun `mixed batch persists only finished candidates`() =
        runTest {
            val chatPort = FakeChatPort()
            val session =
                session(
                    mode = Mode.COUNCIL,
                    chatPort = chatPort,
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    primaryModelType = ModelType.DRAFT_ONE,
                )
            chatPort.seedMessages(
                listOf(Message(id = assistantMessageId, chatId = chatId, content = Content(""), role = Role.ASSISTANT)),
            )
            session.start()

            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("one", ModelType.DRAFT_ONE))
                applyGenerationState(MessageGenerationState.GeneratingText("two", ModelType.DRAFT_TWO))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DRAFT_ONE))
                applyGenerationState(
                    MessageGenerationState.CompletedButNotSaved(ModelType.DRAFT_TWO, IllegalStateException("db")),
                )
            }

            assertEquals(1, chatPort.persistTurnMessagesCalls.size)
            assertEquals(1, chatPort.persistTurnMessagesCalls.single().size)
        }

    @Test
    fun `fence during in-flight settle wins and the evicted session does not publish`() =
        runTest {
            val registry = TurnSessionRegistry()
            val chatPort = FakeChatPort()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val sessionA = session(chatPort = chatPort, snapshotPort = snapshotPort)
            val sessionB = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            sessionA.start()
            registry.register(sessionA)
            // Evict A while its terminal persist is in flight: registering B
            // for the same key fences A inside the persist call.
            chatPort.persistTurnMessagesHook = { registry.register(sessionB) }

            sessionA.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            // The fence outcome stands; the aborted settle overwrote nothing.
            assertEquals(TurnPhase.Terminal(TurnOutcome.Cancelled), sessionA.phaseFor(assistantMessageId))
            // The generating publish went through on the LOADING-to-
            // GENERATING phase change (structural bypass); no publish
            // followed the eviction (fenced sessions never publish).
            assertEquals(2, snapshotPort.publishes.size)
            assertFalse(snapshotPort.publishes.last().second.messages.getValue(assistantMessageId).isComplete)
            assertSame(sessionB, registry.sessionFor(key))
        }

    @Test
    fun `fenced session never persists or publishes on later settle attempts`() =
        runTest {
            val registry = TurnSessionRegistry()
            val chatPort = FakeChatPort()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val sessionA = session(chatPort = chatPort, snapshotPort = snapshotPort)
            val sessionB = session(chatPort = FakeChatPort(), snapshotPort = FakeActiveChatTurnSnapshotPort())
            sessionA.start()
            registry.register(sessionA)
            registry.register(sessionB)
            val publishesAtFence = snapshotPort.publishes.size

            sessionA.offer(assistantMessageId, TurnPhaseEvent.Finish)
            sessionA.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("late", ModelType.DEFAULT))
            }

            assertEquals(TurnPhase.Terminal(TurnOutcome.Cancelled), sessionA.phaseFor(assistantMessageId))
            assertEquals(publishesAtFence, snapshotPort.publishes.size)
            assertEquals(0, chatPort.persistTurnMessagesCalls.size)
        }

    @Test
    fun `settle CancellationException is suppressed onto the driver error`() =
        runTest {
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session = session(chatPort = FakeChatPort(), snapshotPort = snapshotPort)
            session.start()
            val failure = IllegalStateException("driver blew up")
            val settleCancellation = CancellationException("settle cancelled")

            val thrown =
                assertThrows<IllegalStateException> {
                    session.execute {
                        applyGenerationState(MessageGenerationState.GeneratingText("partial", ModelType.DEFAULT))
                        snapshotPort.publishFailure = settleCancellation
                        throw failure
                    }
                }

            assertSame(failure, thrown)
            assertEquals(1, thrown.suppressed.size)
            // Coroutine stacktrace recovery may copy the CancellationException,
            // so identity is not asserted; type and message are.
            assertTrue(thrown.suppressed.single() is CancellationException)
            assertEquals(settleCancellation.message, thrown.suppressed.single().message)
        }

    @Test
    fun `late content-only state after terminal records an observable drop`() =
        runTest {
            val droppedSeen = mutableListOf<TurnPhaseTransition.Dropped>()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session =
                session(
                    chatPort = FakeChatPort(),
                    snapshotPort = snapshotPort,
                    onDropped = { droppedSeen += it },
                )
            session.start()
            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }
            val publishesBefore = snapshotPort.publishes.size

            session.applyGenerationState(
                MessageGenerationState.MediaAttached(listOf("content://late"), modelType = ModelType.DEFAULT),
            )

            assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), session.phaseFor(assistantMessageId))
            assertEquals(publishesBefore, snapshotPort.publishes.size)
            val drop = droppedSeen.last()
            assertEquals(TurnPhaseDropReason.TERMINAL_PHASE, drop.reason)
            assertEquals(TurnPhaseEvent.ContentUpdate, drop.event)
        }

    @Test
    fun `finish embeds the persisted assistant content`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine()
            val messagePort = FakeMessagePort()
            val session =
                session(
                    chatPort = FakeChatPort(),
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    embeddingEngine = embeddingEngine,
                    messagePort = messagePort,
                )
            session.start()

            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertEquals(listOf("answer"), embeddingEngine.queries)
            assertEquals(listOf(assistantMessageId), messagePort.savedEmbeddings.map { it.first })
        }

    @Test
    fun `extracted flags apply to persisted snapshots and tracker clears`() =
        runTest {
            val chatPort = FakeChatPort()
            val tracker = FakeExtractedUrlTracker()
            val session =
                session(
                    chatPort = chatPort,
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    extractedUrlTracker = tracker,
                )
            session.start()
            val source =
                WebSearchSource(
                    messageId = assistantMessageId,
                    title = "Example",
                    url = "https://example.com/a",
                    content = "snippet",
                )

            session.execute {
                applyGenerationState(
                    MessageGenerationState.WebSearchSourcesAttached(listOf(source), ModelType.DEFAULT),
                )
                tracker.add(source.url)
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            val persisted = chatPort.persistTurnMessagesCalls.flatten().single()
            assertTrue(persisted.webSearchSources.single().extracted)
            assertEquals(listOf(listOf(source.url)), chatPort.markWebSearchSourcesExtractedCalls)
            assertEquals(1, tracker.clearCount)
            assertTrue(tracker.urls.isEmpty())
        }

    @Test
    fun `council step finish settles only its own message`() =
        runTest {
            val chatPort = FakeChatPort()
            val session =
                session(
                    mode = Mode.COUNCIL,
                    chatPort = chatPort,
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    primaryModelType = ModelType.DRAFT_ONE,
                )
            chatPort.seedMessages(
                listOf(Message(id = assistantMessageId, chatId = chatId, content = Content(""), role = Role.ASSISTANT)),
            )
            session.start()

            // Offer the first council message's terminal directly, as a
            // StepCompleted(final-for-that-message) driver would.
            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("one", ModelType.DRAFT_ONE))
                applyGenerationState(MessageGenerationState.GeneratingText("two", ModelType.DRAFT_TWO))
                offer(assistantMessageId, TurnPhaseEvent.Finish)
                assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), phaseFor(assistantMessageId))
                val siblingId =
                    phasesSnapshot().keys.single { it != assistantMessageId }
                assertTrue(phaseFor(siblingId) is TurnPhase.Active)
            }
        }

    @Test
    fun `embedding Error after commit degrades and never fails a finished turn`() =
        runTest {
            val embeddingEngine = FakeEmbeddingEngine().apply { failure = FatalTestError(6) }
            val session =
                session(
                    chatPort = FakeChatPort(),
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    embeddingEngine = embeddingEngine,
                )
            session.start()

            // Must complete normally: the Finished settle already committed
            // before parity runs, so the deferred Error degrades in place.
            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), session.phaseFor(assistantMessageId))
        }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `post-persist parity runs outside the session mutex`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val entered = CompletableDeferred<Unit>()
            val blockingEngine =
                object : EmbeddingEnginePort {
                    override suspend fun getEmbedding(text: String): FloatArray {
                        entered.complete(Unit)
                        gate.await()
                        return FloatArray(8)
                    }

                    override suspend fun close() = Unit
                }
            val session =
                TurnSessionFactory(
                    chatPort = FakeChatPort(),
                    snapshotPort = FakeActiveChatTurnSnapshotPort(),
                    clock = SystemClock(),
                    embeddingEngine = blockingEngine,
                    messagePort = FakeMessagePort(),
                    extractedUrlTracker = FakeExtractedUrlTracker(),
                ).start(
                    mode = Mode.DEFAULT,
                    key = key,
                    userMessageId = userMessageId,
                    primaryModelType = ModelType.DEFAULT,
                )
            session.start()
            val finishing =
                async {
                    session.execute {
                        applyGenerationState(MessageGenerationState.GeneratingText("answer", ModelType.DEFAULT))
                        applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
                    }
                }
            entered.await()
            runCurrent()

            // The terminal outcome committed before parity started, and a
            // late offer completes (dropped, terminal phase) while parity
            // still blocks: the mutex must be free.
            assertEquals(TurnPhase.Terminal(TurnOutcome.Finished), session.phaseFor(assistantMessageId))
            session.offer(assistantMessageId, TurnPhaseEvent.AdvanceTo(TurnStage.GENERATING))
            assertEquals(TurnPhaseDropReason.TERMINAL_PHASE, session.droppedEventsSnapshot.last().reason)

            gate.complete(Unit)
            finishing.await()
        }

    @Test
    fun `rapid non-terminal publishes coalesce and terminal bypasses the window`() =
        runTest {
            val clock = TestClock()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session =
                session(chatPort = FakeChatPort(), snapshotPort = snapshotPort, clock = clock)
            session.start()
            // First publish is the start snapshot at t=0.
            assertEquals(1, snapshotPort.publishes.size)

            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("a", ModelType.DEFAULT))
                // Stage advance LOADING -> GENERATING is structural: it
                // publishes despite the window (start + this publish).
                assertEquals(2, snapshotPort.publishes.size)
                applyGenerationState(MessageGenerationState.GeneratingText("b", ModelType.DEFAULT))
                // Inside the window: pure text growth still coalesces.
                assertEquals(2, snapshotPort.publishes.size)
                // Structural change inside the window publishes immediately:
                // a tool-call row must not wait for the next generation event.
                applyGenerationState(
                    MessageGenerationState.ToolCallsStarted(
                        calls =
                            listOf(
                                AgentToolCall(
                                    callId = "c1",
                                    name = "web_search",
                                    argumentsJson = """{"query":"cats"}""",
                                ),
                            ),
                        modelType = ModelType.DEFAULT,
                    ),
                )
                assertEquals(3, snapshotPort.publishes.size)
                assertTrue(
                    snapshotPort.publishes.last().second.messages.getValue(assistantMessageId)
                        .transcriptSegments.any { it is MessageTranscriptSegment.ToolCalls },
                )
                // An in-place tool-call status change is structural too: it
                // bypasses the window instead of stranding a stale RUNNING row.
                applyGenerationState(
                    MessageGenerationState.ToolCallFinished(
                        callId = "c1",
                        toolName = "web_search",
                        resultJson = """{"results":[]}""",
                        softFailure = false,
                        truncated = false,
                        modelType = ModelType.DEFAULT,
                    ),
                )
                assertEquals(4, snapshotPort.publishes.size)
                val finishedCalls =
                    snapshotPort.publishes.last().second.messages.getValue(assistantMessageId)
                        .transcriptSegments.filterIsInstance<MessageTranscriptSegment.ToolCalls>()
                assertEquals(ToolCallStatus.COMPLETED, finishedCalls.single().calls.single().status)
                // A media attach changes no segment or phase, but it is
                // structural too: it bypasses the window.
                applyGenerationState(
                    MessageGenerationState.MediaAttached(
                        mediaUris = listOf("content://media-1"),
                        modelType = ModelType.DEFAULT,
                    ),
                )
                assertEquals(5, snapshotPort.publishes.size)
                assertEquals(
                    listOf("content://media-1"),
                    snapshotPort.publishes.last().second.messages.getValue(assistantMessageId).generatedMediaUris,
                )
                // A sources attach is structural too: it bypasses the window.
                applyGenerationState(
                    MessageGenerationState.WebSearchSourcesAttached(
                        sources =
                            listOf(
                                WebSearchSource(
                                    messageId = assistantMessageId,
                                    title = "Example",
                                    url = "https://example.com/a",
                                    content = "snippet",
                                ),
                            ),
                        modelType = ModelType.DEFAULT,
                    ),
                )
                assertEquals(6, snapshotPort.publishes.size)
                clock.advanceTime(SNAPSHOT_COALESCE_WINDOW_MS)
                applyGenerationState(MessageGenerationState.GeneratingText("c", ModelType.DEFAULT))
                // Window elapsed: exactly one more live publish.
                assertEquals(7, snapshotPort.publishes.size)
                assertEquals(
                    "abc",
                    snapshotPort.publishes.last().second.messages.getValue(assistantMessageId).content,
                )
                applyGenerationState(MessageGenerationState.GeneratingText("d", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            // Terminal bypassed the fresh window and carries the final content.
            assertEquals(8, snapshotPort.publishes.size)
            val terminal = snapshotPort.publishes.last().second.messages.getValue(assistantMessageId)
            assertTrue(terminal.isComplete)
            assertEquals("abcd", terminal.content)
        }

    @Test
    fun `extracted-flag flip inside the window publishes immediately`() =
        runTest {
            val clock = TestClock()
            val tracker = FakeExtractedUrlTracker()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session =
                session(
                    chatPort = FakeChatPort(),
                    snapshotPort = snapshotPort,
                    clock = clock,
                    extractedUrlTracker = tracker,
                )
            session.start()
            // First publish is the start snapshot at t=0.
            assertEquals(1, snapshotPort.publishes.size)
            val source =
                WebSearchSource(
                    messageId = assistantMessageId,
                    title = "Example",
                    url = "https://example.com/a",
                    content = "snippet",
                )

            session.execute {
                // A sources attach is structural: it publishes immediately.
                applyGenerationState(
                    MessageGenerationState.WebSearchSourcesAttached(
                        sources = listOf(source),
                        modelType = ModelType.DEFAULT,
                    ),
                )
                assertEquals(2, snapshotPort.publishes.size)
                // Stage advance LOADING -> GENERATING is structural too.
                applyGenerationState(MessageGenerationState.GeneratingText("a", ModelType.DEFAULT))
                assertEquals(3, snapshotPort.publishes.size)
                // Pure text growth inside the window still coalesces.
                applyGenerationState(MessageGenerationState.GeneratingText("b", ModelType.DEFAULT))
                assertEquals(3, snapshotPort.publishes.size)
                // The extract completes out of band: the next delta syncs
                // the extracted flag before reduce. That flip alone is
                // structural, so it publishes inside the window.
                tracker.add(source.url)
                applyGenerationState(MessageGenerationState.GeneratingText("c", ModelType.DEFAULT))
                assertEquals(4, snapshotPort.publishes.size)
                val published = snapshotPort.publishes.last().second.messages.getValue(assistantMessageId)
                assertEquals("abc", published.content)
                assertEquals(listOf(true), published.webSearchSources.map { source -> source.extracted })
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }
            // Terminal bypassed the window as before.
            assertEquals(5, snapshotPort.publishes.size)
        }

    @Test
    fun `coalescer treats a backwards wall-clock step as elapsed`() {
        val clock = TestClock(initialTime = 1_000L)
        val coalescer = TurnPublishCoalescer(clock)
        val snapshot =
            AccumulatedMessages(
                messages =
                    mapOf(
                        assistantMessageId to
                            MessageSnapshot(
                                messageId = assistantMessageId,
                                modelType = ModelType.DEFAULT,
                                content = "live",
                                thinkingRaw = "",
                            ),
                    ),
            )

        assertTrue(coalescer.tryClaim(snapshot))
        // Same instant, same structure: inside the window, rejected.
        assertFalse(coalescer.tryClaim(snapshot))
        // Wall clock steps backwards by more than the window: the step
        // counts as elapsed and the publish proceeds.
        clock.setTime(1_000L - SNAPSHOT_COALESCE_WINDOW_MS - 1L)
        assertTrue(coalescer.tryClaim(snapshot))
        // The window restarts from the stepped-back time.
        assertFalse(coalescer.tryClaim(snapshot))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `deferred text snapshot flushes on trailing edge after stream pauses`() =
        runTest {
            val clock = TestClock()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val pauseGate = CompletableDeferred<Unit>()
            val session =
                session(chatPort = FakeChatPort(), snapshotPort = snapshotPort, clock = clock)
            session.start()
            // Start snapshot published at t=0.
            assertEquals(1, snapshotPort.publishes.size)

            val job =
                async {
                    session.execute {
                        applyGenerationState(MessageGenerationState.GeneratingText("Setting", ModelType.DEFAULT))
                        // Stage advance LOADING -> GENERATING is structural, publishes immediately.
                        assertEquals(2, snapshotPort.publishes.size)
                        applyGenerationState(MessageGenerationState.GeneratingText(" up", ModelType.DEFAULT))
                        applyGenerationState(
                            MessageGenerationState.GeneratingText(" the file now.", ModelType.DEFAULT),
                        )
                        pauseGate.await()
                        applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
                    }
                }
            runCurrent()

            // Before window expires, only the leading-edge snapshot has published.
            assertEquals(2, snapshotPort.publishes.size)
            assertEquals(
                "Setting",
                snapshotPort.publishes.last().second.messages.getValue(assistantMessageId).content,
            )

            // Advancing virtual time past the coalesce window flushes the deferred tail.
            advanceTimeBy(SNAPSHOT_COALESCE_WINDOW_MS)
            runCurrent()

            assertEquals(3, snapshotPort.publishes.size)
            assertEquals(
                "Setting up the file now.",
                snapshotPort.publishes.last().second.messages.getValue(assistantMessageId).content,
            )

            pauseGate.complete(Unit)
            job.await()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `structural bypass cancels pending trailing flush`() =
        runTest {
            val clock = TestClock()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val pauseGate = CompletableDeferred<Unit>()
            val session =
                session(chatPort = FakeChatPort(), snapshotPort = snapshotPort, clock = clock)
            session.start()

            val job =
                async {
                    session.execute {
                        applyGenerationState(MessageGenerationState.GeneratingText("Setting", ModelType.DEFAULT))
                        applyGenerationState(MessageGenerationState.GeneratingText(" up", ModelType.DEFAULT))
                        // Tool call is structural: publishes immediately and cancels the trailing flush.
                        applyGenerationState(
                            MessageGenerationState.ToolCallsStarted(
                                calls =
                                    listOf(
                                        AgentToolCall(
                                            callId = "c1",
                                            name = "web_search",
                                            argumentsJson = """{"query":"witcher"}""",
                                        ),
                                    ),
                                modelType = ModelType.DEFAULT,
                            ),
                        )
                        pauseGate.await()
                        applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
                    }
                }
            runCurrent()

            assertEquals(3, snapshotPort.publishes.size)
            assertEquals(
                "Setting up",
                snapshotPort.publishes.last().second.messages.getValue(assistantMessageId).content,
            )

            advanceTimeBy(SNAPSHOT_COALESCE_WINDOW_MS)
            runCurrent()

            // No duplicate trailing publish after the structural publish already carried the text.
            assertEquals(3, snapshotPort.publishes.size)

            pauseGate.complete(Unit)
            job.await()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `terminal publish cancels pending trailing flush`() =
        runTest {
            val clock = TestClock()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val session =
                session(chatPort = FakeChatPort(), snapshotPort = snapshotPort, clock = clock)
            session.start()

            session.execute {
                applyGenerationState(MessageGenerationState.GeneratingText("hel", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.GeneratingText("lo", ModelType.DEFAULT))
                applyGenerationState(MessageGenerationState.Finished(ModelType.DEFAULT))
            }

            assertEquals(3, snapshotPort.publishes.size)
            val terminal = snapshotPort.publishes.last().second.messages.getValue(assistantMessageId)
            assertTrue(terminal.isComplete)
            assertEquals("hello", terminal.content)

            advanceTimeBy(SNAPSHOT_COALESCE_WINDOW_MS)
            runCurrent()

            assertEquals(3, snapshotPort.publishes.size)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `fence cancels pending trailing flush`() =
        runTest {
            val clock = TestClock()
            val snapshotPort = FakeActiveChatTurnSnapshotPort()
            val pauseGate = CompletableDeferred<Unit>()
            val session =
                session(chatPort = FakeChatPort(), snapshotPort = snapshotPort, clock = clock)
            session.start()

            val job =
                async {
                    session.execute {
                        applyGenerationState(MessageGenerationState.GeneratingText("Setting", ModelType.DEFAULT))
                        applyGenerationState(MessageGenerationState.GeneratingText(" up", ModelType.DEFAULT))
                        pauseGate.await()
                    }
                }
            runCurrent()
            assertEquals(2, snapshotPort.publishes.size)

            session.fence()
            advanceTimeBy(SNAPSHOT_COALESCE_WINDOW_MS)
            runCurrent()

            assertEquals(2, snapshotPort.publishes.size)

            pauseGate.complete(Unit)
            job.await()
        }

    private fun session(
        chatPort: FakeChatPort,
        snapshotPort: FakeActiveChatTurnSnapshotPort,
        mode: Mode = Mode.DEFAULT,
        primaryModelType: ModelType = ModelType.DEFAULT,
        keyOverride: ActiveChatTurnKey = key,
        onDropped: (TurnPhaseTransition.Dropped) -> Unit = {},
        embeddingEngine: FakeEmbeddingEngine = FakeEmbeddingEngine(),
        messagePort: FakeMessagePort = FakeMessagePort(),
        extractedUrlTracker: FakeExtractedUrlTracker = FakeExtractedUrlTracker(),
        // Static test clock by default: non-terminal publishes coalesce
        // deterministically, and the terminal publish always carries the
        // final state. Coalescing-specific tests pass an advancing clock.
        clock: Clock = TestClock(),
    ): TurnSession {
        val factory =
            TurnSessionFactory(
                chatPort = chatPort,
                snapshotPort = snapshotPort,
                clock = clock,
                embeddingEngine = embeddingEngine,
                messagePort = messagePort,
                extractedUrlTracker = extractedUrlTracker,
            )
        return factory.start(
            mode = mode,
            key = keyOverride,
            userMessageId = userMessageId,
            primaryModelType = primaryModelType,
            onDropped = onDropped,
        )
    }
}
