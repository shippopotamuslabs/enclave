package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.ConversationResponse
import com.browntowndev.enclave.application.port.inference.ConversationTelemetryContext
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.chat.TurnSession
import com.browntowndev.enclave.application.usecase.chat.TurnSessionFactory
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.chat.pendingSteer
import com.browntowndev.enclave.application.usecase.chat.pendingSteers
import com.browntowndev.enclave.application.usecase.chat.retractQueuedSteer
import com.browntowndev.enclave.application.usecase.chat.sessionSteerMessages
import com.browntowndev.enclave.application.usecase.chat.submitSteer
import com.browntowndev.enclave.core.infrastructure.inference.conversation.CompletedNativeToolTurn
import com.browntowndev.enclave.core.infrastructure.inference.conversation.CompletedNativeToolTurnsProvider
import com.browntowndev.enclave.core.infrastructure.inference.conversation.ConversationHistoryHandler
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageGenerationState
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.SNAPSHOT_COALESCE_WINDOW_MS
import com.browntowndev.enclave.domain.model.chat.SteeringEnvelope
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.google.ai.edge.litertlm.Content as LiteRtContent
import com.google.ai.edge.litertlm.Role as LiteRtRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LiteRtSteerTest {
    @Test
    fun `steer during generation continues the same turn and closes the partial`() = runTest {
        val harness = harness()
        harness.conversation.responseFlows += harness.chunkUntilCancel("Hi<", 0)
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        harness.session.submitSteer(STEER_A)
        // The producer thread flushes the held "<" chunk, then resumes and
        // consumes the steer, which appends the USER_STEER segment straight
        // to the session. The collector applies queued chunks on its own
        // thread, so without this hold the steer segment can land between
        // "Hi" and "<" and split the partial. Hold setHistory (the last
        // producer step before consume) until the collector has applied "<".
        val flushedApplied = CompletableDeferred<Unit>()
        harness.onPartialResponseApplied = { chunk -> if (chunk == "<") flushedApplied.complete(Unit) }
        harness.manager.onSetHistory = { withTimeoutOrNull(10_000) { flushedApplied.await() } }
        val events = harness.collect("Hello")
        val snapshot = harness.snapshot()
        val envelope = SteeringEnvelope.modelFacing(STEER_A)
        assertEquals(listOf("Hi<", "Go"), snapshot.assistantTexts())
        assertEquals("Hi<\n\nGo", snapshot.content)
        assertEquals(TurnOutcome.Finished, (snapshot.turnPhase as TurnPhase.Terminal).outcome)
        assertEquals(listOf("Hello", envelope), harness.conversation.sentMessages)
        assertEquals(listOf("earlier", "Hello", "Hi<"), harness.manager.historyCalls.last().map { it.content })
        assertEquals(1, harness.conversation.cancelProcessCount)
        assertEquals(0, harness.manager.cancelProcessCount)
        assertEquals(1, harness.manager.endedRequestIds.size)
        assertTrue(events.any { it is InferenceEvent.AnswerStreamBoundary })
        assertTrue(events.none { it is InferenceEvent.Error })
        assertNull(harness.session.pendingSteer())
        assertEquals(listOf(envelope), harness.session.sessionSteerMessages().map { it.content })
        assertEquals(1, envelope.split(SteeringEnvelope.MARKER).size - 1)
        val outcome = harness.outcomes.single()
        assertEquals(LITERT_STEER_PREFILL_OPERATION, outcome.operationName.value)
        assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
        assertNull(outcome.effectiveFailureClass)
    }

    @Test
    fun `two steers in one turn each consume exactly once`() = runTest {
        val harness = harness()
        harness.conversation.responseFlows += harness.chunkUntilCancel("Hi", 0)
        harness.conversation.responseFlows += flow {
            harness.session.submitSteer(STEER_B)
            emit(ConversationResponse(text = "Mid"))
            while (harness.conversation.cancelProcessCount == 1) yield()
        }
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "End"))
        harness.session.submitSteer(STEER_A)
        harness.collect("Hello")
        val envelopeA = SteeringEnvelope.modelFacing(STEER_A)
        val envelopeB = SteeringEnvelope.modelFacing(STEER_B)
        val amended = harness.manager.historyCalls.last()
        assertEquals(listOf("Hello", envelopeA, envelopeB), harness.conversation.sentMessages)
        assertEquals(1, amended.count { it.content == envelopeA })
        assertEquals(0, amended.count { it.content == envelopeB })
        assertEquals("earlier", amended.first().content)
        assertEquals(listOf(envelopeA, envelopeB), harness.session.sessionSteerMessages().map { it.content })
        assertEquals(2, listOf(envelopeA, envelopeB).sumOf { it.split(SteeringEnvelope.MARKER).size - 1 })
        assertNull(harness.session.pendingSteer())
        assertEquals(listOf("Hi", "Mid", "End"), harness.snapshot().assistantTexts())
        assertEquals(listOf(LITERT_STEER_PREFILL_OPERATION, LITERT_STEER_PREFILL_OPERATION), harness.outcomes.map { it.operationName.value })
        assertTrue(harness.outcomes.all { it.outcome == OperationOutcomeKind.SUCCESS && it.effectiveFailureClass == null })
    }

    @Test
    fun `recreate failure is the turn Failed outcome and leaves the steer pending`() = runTest {
        val harness = harness(failRecreate = true)
        harness.conversation.responseFlows += harness.chunkUntilCancel("Hi", 0)
        harness.session.submitSteer(STEER_A)
        val events = harness.collect("Hello")
        val snapshot = harness.snapshot()
        assertEquals("recreate failed", events.filterIsInstance<InferenceEvent.Error>().single().cause.message)
        assertTrue(events.none { it is InferenceEvent.Finished })
        assertEquals(MessageState.FAILED, snapshot.messageState)
        assertTrue((snapshot.turnPhase as TurnPhase.Terminal).outcome is TurnOutcome.Failed)
        assertEquals(listOf("Hi"), snapshot.assistantTexts())
        assertEquals(listOf("Hello"), harness.conversation.sentMessages)
        assertEquals(STEER_A, harness.session.pendingSteer()?.verbatim)
        assertTrue(harness.session.sessionSteerMessages().isEmpty())
        assertTrue(harness.outcomes.isEmpty())
        assertEquals(0, harness.manager.cancelProcessCount)
    }

    @Test
    fun `user stop latched during steer handoff rethrows cancellation and leaves steer pending`() = runTest {
        val harness = harness()
        harness.conversation.responseFlows += harness.chunkConvertingSteerInterrupt("Hi<", userStop = true)
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        harness.session.submitSteer(STEER_A)
        val events = mutableListOf<InferenceEvent>()
        var cancelled = false
        try {
            harness.collectInto("Hello", events)
        } catch (error: CancellationException) {
            cancelled = true
            // Review F4: the original CancellationException is rethrown, not a synthetic one.
            assertEquals("native process cancelled", error.message)
        }
        assertTrue(cancelled)
        assertTrue(events.any { it is InferenceEvent.Finished })
        assertTrue(events.none { it is InferenceEvent.Error })
        assertTrue(events.none { it is InferenceEvent.AnswerStreamBoundary })
        // No resume continuation and no recreate past the stop.
        assertEquals(listOf("Hello"), harness.conversation.sentMessages)
        assertTrue(harness.manager.historyCalls.isEmpty())
        assertEquals(0, harness.manager.closeConversationCount)
        assertEquals(1, harness.manager.getConversationCalls.size)
        // The latch was not cleared past the stop by preparing a conversation.
        assertTrue(harness.manager.isCurrentGenerationCancelled())
        assertEquals(1, harness.conversation.cancelProcessCount)
        // The steer stays pending: resume never consumed it.
        assertEquals(STEER_A, harness.session.pendingSteer()?.verbatim)
        assertTrue(harness.session.sessionSteerMessages().isEmpty())
        assertTrue(harness.outcomes.isEmpty())
    }

    @Test
    fun `steer own cancel surfacing as CancellationException still resumes the turn`() = runTest {
        val harness = harness()
        harness.conversation.responseFlows += harness.chunkConvertingSteerInterrupt("Hi<", userStop = false)
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        harness.session.submitSteer(STEER_A)
        val events = harness.collect("Hello")
        val envelope = SteeringEnvelope.modelFacing(STEER_A)
        assertEquals(listOf("Hello", envelope), harness.conversation.sentMessages)
        assertEquals(listOf("earlier", "Hello", "Hi<"), harness.manager.historyCalls.last().map { it.content })
        assertTrue(events.any { it is InferenceEvent.AnswerStreamBoundary })
        assertTrue(events.none { it is InferenceEvent.Error })
        assertNull(harness.session.pendingSteer())
        // Review F2: production semantics — the owning endGenerationRequest in
        // the send finally latches cancellation; the next begin clears it.
        assertTrue(harness.manager.isCurrentGenerationCancelled())
        assertEquals(LITERT_STEER_PREFILL_OPERATION, harness.outcomes.single().operationName.value)
    }

    @Test
    fun `user stop during resume recreate aborts before consume and leaves steer pending`() = runTest {
        val harness = harness(userStopOnSetHistory = true)
        harness.conversation.responseFlows += harness.chunkUntilCancel("Hi<", 0)
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        harness.session.submitSteer(STEER_A)
        val events = mutableListOf<InferenceEvent>()
        var cancelled = false
        try {
            harness.collectInto("Hello", events)
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
        assertTrue(events.any { it is InferenceEvent.Finished })
        assertTrue(events.none { it is InferenceEvent.Error })
        // Recreate began: setHistory ran and getConversation prepared (clearing
        // the latch), so only the epoch still shows the stop (review F1).
        assertEquals(1, harness.manager.historyCalls.size)
        assertEquals(2, harness.manager.getConversationCalls.size)
        assertEquals(1, harness.manager.currentCancellationEpoch)
        // Nothing was consumed or sent past the stop.
        assertEquals(listOf("Hello"), harness.conversation.sentMessages)
        assertEquals(STEER_A, harness.session.pendingSteer()?.verbatim)
        assertTrue(harness.session.sessionSteerMessages().isEmpty())
        assertTrue(harness.outcomes.isEmpty())
    }

    @Test
    fun `consume miss after recreate cancels the turn and sends nothing`() = runTest {
        val harness = harness(retractSteerDuringRecreate = true)
        val recreated = harness.recreatedConversation!!
        harness.conversation.responseFlows += harness.chunkUntilCancel("Hi<", 0)
        harness.session.submitSteer(STEER_A)
        val events = mutableListOf<InferenceEvent>()
        var cancelled = false
        try {
            harness.collectInto("Hello", events)
        } catch (error: CancellationException) {
            cancelled = true
            assertTrue(error is SteerRetractedCancellationException)
        }
        assertTrue(cancelled)
        // Recreate ran before consume: the preface reached history and the old conversation closed once.
        assertEquals(listOf("earlier", "Hello", "Hi<"), harness.manager.historyCalls.last().map { it.content })
        assertEquals(1, harness.manager.closeConversationCount)
        // Nothing sent after the interrupt: no envelope on the closed conversation or the recreated one.
        assertEquals(listOf("Hello"), harness.conversation.sentMessages)
        assertTrue(recreated.sentMessages.isEmpty())
        // ENC-1258: cancelled delivery before turn telemetry, like a user stop.
        assertEquals(0, harness.conversation.benchmarkInfoCount)
        assertEquals(0, recreated.benchmarkInfoCount)
        // The steer was retracted during recreate: it stays retracted, never consumed.
        assertNull(harness.session.pendingSteer())
        assertTrue(harness.session.sessionSteerMessages().isEmpty())
        assertTrue(harness.outcomes.isEmpty())
        assertTrue(events.none { it is InferenceEvent.Error })
        assertTrue(events.none { it is InferenceEvent.Finished })
        assertEquals(listOf("Hi<"), harness.snapshot().assistantTexts())
        // No Finished state was applied: the turn never settled Finished.
        assertTrue(harness.snapshot().turnPhase is TurnPhase.Active)
    }

    @Test
    fun `retract before resume peek cancels delivery without boundary or recreate`() = runTest {
        val harness = harness()
        // The retract lands in the flow catch: after the collector's steer
        // interrupt (post cancelProcess) and before the handoff reaches
        // LiteRtSteerSession.resume's peek, so resume returns null (ENC-1258).
        harness.conversation.responseFlows +=
            harness.chunkConvertingSteerInterrupt("Hi<", userStop = false, retractSteer = true)
        harness.session.submitSteer(STEER_A)
        val events = mutableListOf<InferenceEvent>()
        var cancelled = false
        try {
            harness.collectInto("Hello", events)
        } catch (error: CancellationException) {
            cancelled = true
            assertTrue(error is SteerRetractedCancellationException)
        }
        assertTrue(cancelled)
        assertTrue(events.none { it is InferenceEvent.Finished })
        assertTrue(events.none { it is InferenceEvent.Error })
        assertTrue(events.none { it is InferenceEvent.AnswerStreamBoundary })
        // Resume returned at its peek: no recreate ran (no setHistory, no
        // conversation close, no adopted conversation).
        assertTrue(harness.manager.historyCalls.isEmpty())
        assertEquals(0, harness.manager.closeConversationCount)
        assertEquals(1, harness.manager.getConversationCalls.size)
        assertEquals(listOf("Hello"), harness.conversation.sentMessages)
        assertEquals(1, harness.conversation.cancelProcessCount)
        assertEquals(0, harness.manager.cancelProcessCount)
        // The steer row stays retracted: never consumed, no prefill outcome.
        assertNull(harness.session.pendingSteer())
        assertTrue(harness.session.sessionSteerMessages().isEmpty())
        assertTrue(harness.outcomes.isEmpty())
        assertEquals(listOf("Hi<"), harness.snapshot().assistantTexts())
        assertTrue(harness.snapshot().turnPhase is TurnPhase.Active)
    }

    @Test
    fun `steered turn telemetry counts the original prompt once`() = runTest {
        val harness = harness(withTelemetry = true)
        harness.conversation.responseFlows += harness.chunkUntilCancel("Hi<", 0)
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        harness.session.submitSteer(STEER_A)
        val events = harness.collect("Hello")
        // The steer preface (earlier, Hello, Hi<) reached the cache via setHistory, so the
        // end-of-turn estimate counts Hello from history only: 44, not 54 with it appended again.
        val telemetry = events.filterIsInstance<InferenceEvent.TelemetryCaptured>().single().telemetry
        assertEquals(44, telemetry.inputTokens)
        val outcome = harness.outcomes.single()
        assertEquals(LITERT_STEER_PREFILL_OPERATION, outcome.operationName.value)
        assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
    }

    @Test
    fun `consume miss cancels before turn telemetry`() = runTest {
        val harness = harness(retractSteerDuringRecreate = true, withTelemetry = true)
        harness.conversation.responseFlows += harness.chunkUntilCancel("Hi<", 0)
        harness.session.submitSteer(STEER_A)
        val events = mutableListOf<InferenceEvent>()
        var cancelled = false
        try {
            harness.collectInto("Hello", events)
        } catch (error: CancellationException) {
            cancelled = true
            assertTrue(error is SteerRetractedCancellationException)
        }
        assertTrue(cancelled)
        // ENC-1258: no turn telemetry on the cancelled path, like a user stop.
        assertTrue(events.none { it is InferenceEvent.TelemetryCaptured })
        assertTrue(events.none { it is InferenceEvent.Finished })
        assertTrue(events.none { it is InferenceEvent.Error })
        assertTrue(harness.outcomes.isEmpty())
    }

    @Test
    fun `failure after a consumed steer fails the turn and never resends the original prompt`() = runTest {
        val harness = harness(withTelemetry = true)
        val envelope = SteeringEnvelope.modelFacing(STEER_A)
        harness.conversation.responseFlows += harness.chunkUntilCancel("Hi<", 0)
        // The envelope send fails after the steer was consumed and its preface
        // committed, so no one-shot retry may resend the original prompt on
        // the amended history (ENC-1244).
        harness.conversation.responseFlows += flow {
            emit(ConversationResponse(text = "Go"))
            throw IllegalStateException("envelope send failed")
        }
        harness.session.submitSteer(STEER_A)
        // Same collector-thread race as the first test (ENC-1374): the
        // producer flushes the held "<" chunk, then consumes the steer,
        // which appends the USER_STEER segment from the producer thread.
        // Hold setHistory (the last producer step before consume) until
        // the collector has applied "<", or the steer segment can land
        // between "Hi" and "<" and split the partial into [Hi, <, Go].
        val flushedApplied = CompletableDeferred<Unit>()
        harness.onPartialResponseApplied = { chunk -> if (chunk == "<") flushedApplied.complete(Unit) }
        harness.manager.onSetHistory = { withTimeoutOrNull(10_000) { flushedApplied.await() } }
        val events = harness.collect("Hello")
        assertEquals("envelope send failed", events.filterIsInstance<InferenceEvent.Error>().single().cause.message)
        assertTrue(events.none { it is InferenceEvent.Finished })
        assertTrue(events.none { it is InferenceEvent.TelemetryCaptured })
        assertEquals(0, harness.manager.closeEngineCount)
        assertEquals(listOf("Hello", envelope), harness.conversation.sentMessages)
        // The consumed steer stays committed in the transcript; it is not
        // pending again and was not re-consumed by a retry.
        assertNull(harness.session.pendingSteer())
        assertEquals(listOf(envelope), harness.session.sessionSteerMessages().map { it.content })
        val snapshot = harness.snapshot()
        assertEquals(MessageState.FAILED, snapshot.messageState)
        assertTrue((snapshot.turnPhase as TurnPhase.Terminal).outcome is TurnOutcome.Failed)
        assertEquals(listOf("Hi<", "Go"), snapshot.assistantTexts())
        val outcome = harness.outcomes.single()
        assertEquals(LITERT_STEER_PREFILL_OPERATION, outcome.operationName.value)
        assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
    }

    @Test
    fun `failure before any steer is consumed keeps the one shot retry`() = runTest {
        val harness = harness(withTelemetry = true)
        val envelope = SteeringEnvelope.modelFacing(STEER_A)
        // First attempt fails before any steer arrives; the retry resends the
        // original prompt once, then a steer submitted during the retry is
        // consumed and answered normally (ENC-1244 pre-steer behavior).
        harness.conversation.responseFlows += flow {
            emit(ConversationResponse(text = "Hi"))
            throw IllegalStateException("first attempt failed")
        }
        harness.conversation.responseFlows += flow {
            harness.session.submitSteer(STEER_A)
            emit(ConversationResponse(text = "Mid"))
            while (harness.conversation.cancelProcessCount == 0) yield()
        }
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        val events = harness.collect("Hello")
        assertEquals(1, harness.manager.closeEngineCount)
        assertEquals(listOf("Hello", "Hello", envelope), harness.conversation.sentMessages)
        assertEquals(listOf("earlier", "Hello", "Mid"), harness.manager.historyCalls.last().map { it.content })
        assertTrue(events.none { it is InferenceEvent.Error })
        assertTrue(events.any { it is InferenceEvent.Finished })
        assertTrue(events.any { it is InferenceEvent.AnswerStreamBoundary })
        assertNull(harness.session.pendingSteer())
        assertEquals(listOf(envelope), harness.session.sessionSteerMessages().map { it.content })
        // ENC-1250 on the retry path: the steer during the retry committed the
        // preface via setHistory, so Hello counts once from history (44), not
        // again as the resent current prompt (54).
        val telemetry = events.filterIsInstance<InferenceEvent.TelemetryCaptured>().single().telemetry
        assertEquals(44, telemetry.inputTokens)
    }

    @Test
    fun `failure after setHistory but before consume fails the turn without retrying`() = runTest {
        val harness = harness(failToolTurnsAfterRecreate = true)
        harness.conversation.responseFlows += harness.chunkUntilCancel("Hi<", 0)
        harness.session.submitSteer(STEER_A)
        val events = harness.collect("Hello")
        // The post-recreate tool-turn read throws after setHistory committed
        // the preface but before consume ran (F1). The retry guard keys on
        // the commit point, so no engine reset or original-prompt resend.
        assertEquals("tool turn record failed", events.filterIsInstance<InferenceEvent.Error>().single().cause.message)
        assertTrue(events.none { it is InferenceEvent.Finished })
        assertEquals(0, harness.manager.closeEngineCount)
        assertEquals(listOf("Hello"), harness.conversation.sentMessages)
        assertEquals(listOf("earlier", "Hello", "Hi<"), harness.manager.historyCalls.last().map { it.content })
        // Consume never ran: the steer stays pending and uncommitted.
        assertEquals(STEER_A, harness.session.pendingSteer()?.verbatim)
        assertTrue(harness.session.sessionSteerMessages().isEmpty())
    }

    @Test
    fun `consume miss cancels before turn telemetry and never resends Hello`() = runTest {
        val harness = harness(retractSteerDuringRecreate = true, failBenchmark = true)
        val recreated = harness.recreatedConversation!!
        harness.conversation.responseFlows += harness.chunkUntilCancel("Hi<", 0)
        harness.session.submitSteer(STEER_A)
        val events = mutableListOf<InferenceEvent>()
        var cancelled = false
        try {
            harness.collectInto("Hello", events)
        } catch (error: CancellationException) {
            cancelled = true
            assertTrue(error is SteerRetractedCancellationException)
        }
        assertTrue(cancelled)
        // ENC-1258: the miss cancels before telemetry, so the failing
        // benchmark read never runs and no retry resends Hello.
        assertTrue(events.none { it is InferenceEvent.Error })
        assertTrue(events.none { it is InferenceEvent.Finished })
        assertEquals(0, recreated.benchmarkInfoCount)
        assertEquals(0, harness.manager.closeEngineCount)
        assertEquals(listOf("Hello"), harness.conversation.sentMessages)
        assertTrue(recreated.sentMessages.isEmpty())
        assertEquals(listOf("earlier", "Hello", "Hi<"), harness.manager.historyCalls.last().map { it.content })
    }

    @Test
    fun `cancellation after a consumed steer emits Finished and rethrows without Error`() = runTest {
        val harness = harness()
        val envelope = SteeringEnvelope.modelFacing(STEER_A)
        harness.conversation.responseFlows += harness.chunkUntilCancel("Hi<", 0)
        harness.conversation.responseFlows += flow {
            emit(ConversationResponse(text = "Go"))
            throw CancellationException("envelope cancelled")
        }
        harness.session.submitSteer(STEER_A)
        val events = mutableListOf<InferenceEvent>()
        var cancelled = false
        try {
            harness.collectInto("Hello", events)
        } catch (error: CancellationException) {
            cancelled = true
            assertEquals("envelope cancelled", error.message)
        }
        assertTrue(cancelled)
        assertTrue(events.any { it is InferenceEvent.Finished })
        assertTrue(events.none { it is InferenceEvent.Error })
        assertEquals(0, harness.manager.closeEngineCount)
        assertEquals(listOf("Hello", envelope), harness.conversation.sentMessages)
        assertNull(harness.session.pendingSteer())
        assertEquals(listOf(envelope), harness.session.sessionSteerMessages().map { it.content })
    }

    @Test
    fun `steer before any visible text still inserts an assistant row before the envelope`() = runTest {
        val harness = harness()
        harness.conversation.responseFlows += harness.chunkUntilCancel("", 0)
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        harness.session.submitSteer(STEER_A)
        val events = harness.collect("Hello")
        val envelope = SteeringEnvelope.modelFacing(STEER_A)
        val preface = harness.manager.historyCalls.last()
        assertEquals(listOf("Hello", envelope), harness.conversation.sentMessages)
        assertEquals(listOf("earlier", "Hello", ""), preface.map { it.content })
        assertEquals(Role.ASSISTANT, preface.last().role)
        val committed = preface + ChatMessage(role = Role.USER, content = envelope)
        val fromPrompt = committed.subList(committed.indexOfFirst { it.content == "Hello" }, committed.size)
        assertTrue(fromPrompt.zipWithNext().all { (first, second) -> first.role != second.role })
        assertTrue(events.none { it is InferenceEvent.Error })
        assertNull(harness.session.pendingSteer())
    }

    @Test
    fun `thought only partial keeps the accumulated thought in the assistant row`() = runTest {
        val harness = harness()
        harness.conversation.responseFlows += flow {
            emit(ConversationResponse(thought = THOUGHT_ONLY))
            while (harness.conversation.cancelProcessCount == 0) yield()
        }
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        harness.session.submitSteer(STEER_A)
        val events = harness.collect("Hello")
        val envelope = SteeringEnvelope.modelFacing(STEER_A)
        val preface = harness.manager.historyCalls.last()
        assertEquals(listOf("earlier", "Hello", THOUGHT_ONLY), preface.map { it.content })
        assertEquals(Role.ASSISTANT, preface.last().role)
        assertEquals(listOf("Hello", envelope), harness.conversation.sentMessages)
        assertTrue(events.any { it is InferenceEvent.Thinking })
        assertTrue(events.none { it is InferenceEvent.Error })
        assertEquals(listOf("Go"), harness.snapshot().assistantTexts())
        assertNull(harness.session.pendingSteer())
    }

    // ENC-1267 (settle-after-final-chunk leg): the source flow completes
    // right after its only chunk, so settle would follow immediately. The
    // per-chunk peek still runs after that final chunk and folds the steer
    // in-turn instead of letting the turn settle and degrade it.
    @Test
    fun `steer peeked after the final chunk resumes in-turn instead of settling`() = runTest {
        val harness = harness()
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Hi"))
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        harness.session.submitSteer(STEER_A)
        val events = harness.collect("Hello")
        val envelope = SteeringEnvelope.modelFacing(STEER_A)
        assertEquals(listOf("Hello", envelope), harness.conversation.sentMessages)
        assertEquals(listOf("earlier", "Hello", "Hi"), harness.manager.historyCalls.last().map { it.content })
        assertEquals(1, harness.conversation.cancelProcessCount)
        assertTrue(events.any { it is InferenceEvent.AnswerStreamBoundary })
        assertTrue(events.any { it is InferenceEvent.Finished })
        assertTrue(events.none { it is InferenceEvent.Error })
        assertEquals(listOf("Hi", "Go"), harness.snapshot().assistantTexts())
        assertEquals(TurnOutcome.Finished, (harness.snapshot().turnPhase as TurnPhase.Terminal).outcome)
        assertNull(harness.session.pendingSteer())
        assertEquals(listOf(envelope), harness.session.sessionSteerMessages().map { it.content })
        val outcome = harness.outcomes.single()
        assertEquals(LITERT_STEER_PREFILL_OPERATION, outcome.operationName.value)
        assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
    }

    // ENC-1267 (thinking-chunk leg): the steer lands between thought chunks
    // and the peek after the second thought chunk stops the slice. The
    // closing assistant row carries the accumulated thought, since no
    // visible text landed in the slice.
    @Test
    fun `steer peeked after a thinking chunk closes the slice with its thought`() = runTest {
        val harness = harness()
        harness.conversation.responseFlows += flow {
            emit(ConversationResponse(thought = THOUGHT_ONLY))
            harness.session.submitSteer(STEER_A)
            try {
                emit(ConversationResponse(thought = SECOND_THOUGHT))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                throw CancellationException("native process cancelled")
            }
            while (harness.conversation.cancelProcessCount == 1) yield()
        }
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        val events = harness.collect("Hello")
        val envelope = SteeringEnvelope.modelFacing(STEER_A)
        val preface = harness.manager.historyCalls.last()
        assertEquals(listOf("earlier", "Hello", THOUGHT_ONLY + SECOND_THOUGHT), preface.map { it.content })
        assertEquals(Role.ASSISTANT, preface.last().role)
        assertEquals(listOf("Hello", envelope), harness.conversation.sentMessages)
        assertEquals(
            listOf(THOUGHT_ONLY, SECOND_THOUGHT),
            events.filterIsInstance<InferenceEvent.Thinking>().map { it.chunk },
        )
        assertTrue(events.any { it is InferenceEvent.AnswerStreamBoundary })
        assertTrue(events.none { it is InferenceEvent.Error })
        assertEquals(listOf("Go"), harness.snapshot().assistantTexts())
        assertNull(harness.session.pendingSteer())
        assertEquals(listOf(envelope), harness.session.sessionSteerMessages().map { it.content })
    }

    @Test
    fun `vision steer puts the original image on the amended original turn and keeps the envelope image-free`() = runTest {
        val harness = harness(imageUris = listOf(IMAGE_URI))
        harness.conversation.responseFlows += harness.chunkUntilCancel("Hi", 0)
        harness.conversation.responseFlows += flow {
            harness.session.submitSteer(STEER_B)
            emit(ConversationResponse(text = "Mid"))
            while (harness.conversation.cancelProcessCount == 1) yield()
        }
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "End"))
        harness.session.submitSteer(STEER_A)
        val events = harness.collect("Hello")
        val envelopeA = SteeringEnvelope.modelFacing(STEER_A)
        val envelopeB = SteeringEnvelope.modelFacing(STEER_B)
        // The first send carried the photo; both envelope sends stay image-free (ENC-1209).
        assertEquals(listOf("Hello", envelopeA, envelopeB), harness.conversation.sentMessages)
        assertEquals(listOf(IMAGE_URI), harness.conversation.sendMessageCalls[0].second?.imageUris)
        assertEquals(emptyList<String>(), harness.conversation.sendMessageCalls[1].second?.imageUris)
        assertEquals(emptyList<String>(), harness.conversation.sendMessageCalls[2].second?.imageUris)
        // The amended original user turn carries the photo in both prefices.
        val firstOriginal = harness.manager.historyCalls.first().single { it.content == "Hello" }
        assertEquals(listOf(IMAGE_URI), firstOriginal.carriedImageUris())
        val preface = harness.manager.historyCalls.last()
        val original = preface.single { it.content == "Hello" }
        assertEquals(listOf(IMAGE_URI), original.carriedImageUris())
        // The envelope row committed after the first resume carries no image.
        val envelopeRow = preface.single { it.content == envelopeA }
        assertEquals(emptyList<String>(), envelopeRow.carriedImageUris())
        assertEquals("null", envelopeRow.metadataJson)
        assertEquals(listOf("Hi", "Mid", "End"), harness.snapshot().assistantTexts())
        assertTrue(events.none { it is InferenceEvent.Error })
        assertNull(harness.session.pendingSteer())
    }

    @Test
    fun `text only steer preface keeps plain text rows byte identical`() = runTest {
        val harness = harness()
        harness.conversation.responseFlows += harness.chunkUntilCancel("Hi<", 0)
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        harness.session.submitSteer(STEER_A)
        harness.collect("Hello")
        assertEquals(
            listOf(
                ChatMessage(role = Role.USER, content = "earlier"),
                ChatMessage(role = Role.USER, content = "Hello"),
                ChatMessage(role = Role.ASSISTANT, content = "Hi<"),
            ),
            harness.manager.historyCalls.last(),
        )
        // No native tool turn ran, so the assistant row carries no tool-turn metadata.
        val assistantRow = harness.manager.historyCalls.last().last()
        assertEquals("null", assistantRow.metadataJson)
        assertTrue(ConversationHistoryHandler.nativeToolTurnsFromMetadataJson(assistantRow.metadataJson).isEmpty())
    }

    @Test
    fun `steer after a completed native tool turn carries the turn in the preface`() = runTest {
        val harness = harness()
        harness.conversation.responseFlows += flow {
            // The tool completes before the model's next text; the steer interrupt
            // is thrown into this flow at the emit, so record first.
            harness.manager.recordCompletedNativeToolTurn(toolName = TOOL_NAME, argumentsJson = TOOL_ARGS, resultJson = TOOL_RESULT)
            emit(ConversationResponse(text = "Working"))
            while (harness.conversation.cancelProcessCount == 0) yield()
        }
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        harness.session.submitSteer(STEER_A)
        val events = harness.collect("Hello")
        val envelope = SteeringEnvelope.modelFacing(STEER_A)
        val preface = harness.manager.historyCalls.last()
        assertEquals(listOf("Hello", envelope), harness.conversation.sentMessages)
        assertEquals(listOf("earlier", "Hello", "Working"), preface.map { it.content })
        val assistantRow = preface.last()
        assertEquals(Role.ASSISTANT, assistantRow.role)
        assertEquals(
            listOf(CompletedNativeToolTurn(toolName = TOOL_NAME, argumentsJson = TOOL_ARGS, resultJson = TOOL_RESULT)),
            ConversationHistoryHandler.nativeToolTurnsFromMetadataJson(assistantRow.metadataJson),
        )
        // The recreated history shows the completed play, so the follow-up cannot re-call the tool.
        val initial = ConversationHistoryHandler.toInitialMessages(preface) { error("no image expected") }
        val modelMessage = initial.single { it.toolCalls.isNotEmpty() }
        assertEquals(TOOL_NAME, modelMessage.toolCalls.single().name)
        assertEquals(mapOf("query" to "play"), modelMessage.toolCalls.single().arguments)
        assertEquals("", (modelMessage.contents.contents.single() as LiteRtContent.Text).text)
        // Post-tool slice prose trails after the tool result in the recreated history.
        val trailing = initial.last()
        assertEquals(LiteRtRole.MODEL, trailing.role)
        assertEquals("Working", (trailing.contents.contents.single() as LiteRtContent.Text).text)
        assertTrue(trailing.toolCalls.isEmpty())
        val toolMessage = initial.single {
            (it.contents.contents.singleOrNull() as? LiteRtContent.ToolResponse)?.name == TOOL_NAME
        }
        assertEquals(TOOL_RESULT, (toolMessage.contents.contents.single() as LiteRtContent.ToolResponse).response)
        assertTrue(events.none { it is InferenceEvent.Error })
        assertNull(harness.session.pendingSteer())
    }

    @Test
    fun `second steer does not duplicate earlier native tool turns`() = runTest {
        val harness = harness()
        harness.conversation.responseFlows += flow {
            harness.manager.recordCompletedNativeToolTurn(toolName = TOOL_NAME, argumentsJson = TOOL_ARGS, resultJson = TOOL_RESULT)
            emit(ConversationResponse(text = "First"))
            while (harness.conversation.cancelProcessCount == 0) yield()
        }
        harness.conversation.responseFlows += flow {
            harness.session.submitSteer(STEER_B)
            harness.manager.recordCompletedNativeToolTurn(toolName = TOOL_NAME_B, argumentsJson = TOOL_ARGS_B, resultJson = TOOL_RESULT_B)
            emit(ConversationResponse(text = "Mid"))
            while (harness.conversation.cancelProcessCount == 1) yield()
        }
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "End"))
        harness.session.submitSteer(STEER_A)
        val events = harness.collect("Hello")
        val envelopeA = SteeringEnvelope.modelFacing(STEER_A)
        val envelopeB = SteeringEnvelope.modelFacing(STEER_B)
        assertEquals(listOf("Hello", envelopeA, envelopeB), harness.conversation.sentMessages)
        val firstAssistantRow = harness.manager.historyCalls.first().last()
        assertEquals(
            listOf(CompletedNativeToolTurn(toolName = TOOL_NAME, argumentsJson = TOOL_ARGS, resultJson = TOOL_RESULT)),
            ConversationHistoryHandler.nativeToolTurnsFromMetadataJson(firstAssistantRow.metadataJson),
        )
        val preface = harness.manager.historyCalls.last()
        val assistantRows = preface.filter { it.role == Role.ASSISTANT }
        assertEquals(2, assistantRows.size)
        assertEquals(
            listOf(CompletedNativeToolTurn(toolName = TOOL_NAME, argumentsJson = TOOL_ARGS, resultJson = TOOL_RESULT)),
            ConversationHistoryHandler.nativeToolTurnsFromMetadataJson(assistantRows[0].metadataJson),
        )
        assertEquals(
            listOf(CompletedNativeToolTurn(toolName = TOOL_NAME_B, argumentsJson = TOOL_ARGS_B, resultJson = TOOL_RESULT_B)),
            ConversationHistoryHandler.nativeToolTurnsFromMetadataJson(assistantRows[1].metadataJson),
        )
        assertTrue(events.none { it is InferenceEvent.Error })
        assertNull(harness.session.pendingSteer())
    }

    @Test
    fun `steer after a retry does not replay turns already committed in the history`() = runTest {
        val harness = harness()
        val committedTurn = CompletedNativeToolTurn(toolName = TOOL_NAME, argumentsJson = TOOL_ARGS, resultJson = TOOL_RESULT)
        harness.manager.telemetryContextResult =
            ConversationTelemetryContext(
                history =
                    listOf(
                        ChatMessage(role = Role.USER, content = "earlier"),
                        ChatMessage(
                            role = Role.ASSISTANT, content = "earlier partial",
                            metadataJson =
                                ConversationHistoryHandler.nativeToolTurnsMetadataJson(listOf(committedTurn)),
                        ),
                    ),
                systemPrompt = "sys",
            )
        harness.conversation.responseFlows += flow {
            // The recorder still holds the pre-failure committed turn; the retry adds a new one.
            harness.manager.recordCompletedNativeToolTurn(toolName = TOOL_NAME, argumentsJson = TOOL_ARGS, resultJson = TOOL_RESULT)
            harness.manager.recordCompletedNativeToolTurn(toolName = TOOL_NAME_B, argumentsJson = TOOL_ARGS_B, resultJson = TOOL_RESULT_B)
            emit(ConversationResponse(text = "Again"))
            while (harness.conversation.cancelProcessCount == 0) yield()
        }
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        harness.session.submitSteer(STEER_A)
        val events = harness.collect("Hello")
        val preface = harness.manager.historyCalls.last()
        assertEquals(
            listOf(CompletedNativeToolTurn(toolName = TOOL_NAME_B, argumentsJson = TOOL_ARGS_B, resultJson = TOOL_RESULT_B)),
            ConversationHistoryHandler.nativeToolTurnsFromMetadataJson(preface.last().metadataJson),
        )
        // The expanded recreated history holds each completed turn exactly once.
        val initial = ConversationHistoryHandler.toInitialMessages(preface) { error("no image expected") }
        assertEquals(1, initial.count { message -> message.toolCalls.any { it.name == TOOL_NAME } })
        assertEquals(1, initial.count { message -> message.toolCalls.any { it.name == TOOL_NAME_B } })
        assertTrue(events.none { it is InferenceEvent.Error })
        assertNull(harness.session.pendingSteer())
    }

    @Test
    fun `steer folds in a tool turn that completes during recreate`() = runTest {
        val harness = harness(recordDuringRecreate = true)
        harness.conversation.responseFlows += flow {
            harness.manager.recordCompletedNativeToolTurn(toolName = TOOL_NAME, argumentsJson = TOOL_ARGS, resultJson = TOOL_RESULT)
            emit(ConversationResponse(text = "Working"))
            while (harness.conversation.cancelProcessCount == 0) yield()
        }
        harness.conversation.responseFlows += flowOf(ConversationResponse(text = "Go"))
        harness.session.submitSteer(STEER_A)
        val events = harness.collect("Hello")
        val envelope = SteeringEnvelope.modelFacing(STEER_A)
        assertEquals(listOf("Hello", envelope), harness.conversation.sentMessages)
        // The first recreate snapshot missed the late turn, so the preface rebuilt once.
        assertEquals(2, harness.manager.historyCalls.size)
        val preface = harness.manager.historyCalls.last()
        assertEquals(
            listOf(
                CompletedNativeToolTurn(toolName = TOOL_NAME, argumentsJson = TOOL_ARGS, resultJson = TOOL_RESULT),
                CompletedNativeToolTurn(toolName = TOOL_NAME_B, argumentsJson = TOOL_ARGS_B, resultJson = TOOL_RESULT_B),
            ),
            ConversationHistoryHandler.nativeToolTurnsFromMetadataJson(preface.last().metadataJson),
        )
        assertTrue(events.none { it is InferenceEvent.Error })
        assertNull(harness.session.pendingSteer())
    }

    private fun ChatMessage.carriedImageUris(): List<String> =
        ConversationHistoryHandler.imageUrisFromMetadataJson(metadataJson)

    private suspend fun harness(
        failRecreate: Boolean = false,
        imageUris: List<String> = emptyList(),
        recordDuringRecreate: Boolean = false,
        retractSteerDuringRecreate: Boolean = false,
        userStopOnSetHistory: Boolean = false,
        withTelemetry: Boolean = false,
        failToolTurnsAfterRecreate: Boolean = false,
        failBenchmark: Boolean = false,
    ): Harness {
        val chatId = ChatId("chat")
        val assistantId = MessageId("assistant")
        val chatPort = FakeChatPort()
        chatPort.seedMessages(listOf(Message(
            id = assistantId, chatId = chatId, content = Content("partial"),
            role = Role.ASSISTANT, messageState = MessageState.PROCESSING,
        )))
        val snapshots = FakeActiveChatTurnSnapshotPort()
        val key = ActiveChatTurnKey(chatId = chatId, assistantMessageId = assistantId)
        val registry = TurnSessionRegistry()
        val session = TurnSessionFactory(
            chatPort = chatPort, snapshotPort = snapshots, clock = AdvancingTestClock(),
            embeddingEngine = FakeEmbeddingEngine(), messagePort = FakeMessagePort(),
            extractedUrlTracker = FakeExtractedUrlTracker(),
        ).start(
            mode = Mode.DEFAULT, key = key, userMessageId = MessageId("user"), primaryModelType = ModelType.DEFAULT,
        )
        registry.register(session)
        session.start()
        val conversation = FakeLiteRtConversation()
        val manager = FakeConversationManager()
        manager.conversation = conversation
        manager.telemetryContextResult = ConversationTelemetryContext(
            history = listOf(ChatMessage(role = Role.USER, content = "earlier")), systemPrompt = "sys",
        )
        val telemetry = FakeTelemetry()
        val recreated = if (retractSteerDuringRecreate) FakeLiteRtConversation() else null
        if (failBenchmark) {
            (recreated ?: conversation).benchmarkFailure = IllegalStateException("benchmark failed")
        }
        val toolTurnsFailing = FailingToolTurnsManager(manager)
        val service = LiteRtInferenceServiceImpl(
            conversationManager =
                when {
                    failRecreate -> RecreateFailingManager(manager)
                    recordDuringRecreate -> RecordingOnRecreateManager(manager)
                    retractSteerDuringRecreate -> RetractOnRecreateManager(delegate = manager, session = session, recreated = recreated!!)
                    userStopOnSetHistory -> UserStopOnSetHistoryManager(manager)
                    failToolTurnsAfterRecreate -> toolTurnsFailing
                    else -> manager
                },
            nativeToolTurnsProvider = if (failToolTurnsAfterRecreate) toolTurnsFailing else manager,
            processThinkingTokens = ProcessThinkingTokensUseCase(),
            toolExecutionEventPort = FakeToolExecutionEventPort(),
            modelType = ModelType.DEFAULT,
            telemetrySupport = if (withTelemetry) testInferenceTelemetrySupport() else null,
        )
        service.bindSteer(
            feed = CloudTurnSteerFeed(registry), telemetry = telemetry,
        )
        return Harness(
            session = session, snapshots = snapshots, key = key, assistantId = assistantId,
            conversation = conversation, manager = manager, service = service,
            options = GenerationOptions(
                reasoningBudget = 0, modelType = ModelType.DEFAULT, chatId = chatId, assistantMessageId = assistantId,
                imageUris = imageUris,
            ),
            telemetry = telemetry,
            recreatedConversation = recreated,
        )
    }

    private fun Harness.chunkUntilCancel(text: String, seenCancels: Int): Flow<ConversationResponse> = flow {
        emit(ConversationResponse(text = text))
        while (conversation.cancelProcessCount == seenCancels) yield()
    }

    /**
     * Emits one chunk, then converts the collector's steer interrupt into the
     * CancellationException the native producer surfaces for a port cancel
     * (ENC-1243). With [userStop], the manager latch is set first, as a user
     * stop racing the handoff would (manager cancelProcess + cancel, per
     * OnDeviceInferenceCancellationImpl).
     */
    private fun Harness.chunkConvertingSteerInterrupt(
        text: String,
        userStop: Boolean,
        retractSteer: Boolean = false,
    ): Flow<ConversationResponse> = flow {
        try {
            emit(ConversationResponse(text = text))
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (userStop) {
                manager.cancelProcess()
                manager.cancelCurrentGeneration()
            }
            // ENC-1258 peek-miss hook: the collector already cancelled the
            // conversation for the peeked steer; retracting here lands after
            // cancelProcess but before resume's peek re-reads the row.
            if (retractSteer) session.retractHeadSteerForTest()
            throw CancellationException("native process cancelled")
        }
    }

    private suspend fun Harness.collect(prompt: String): List<InferenceEvent> {
        val events = mutableListOf<InferenceEvent>()
        collectInto(prompt, events)
        return events
    }

    private suspend fun Harness.collectInto(prompt: String, events: MutableList<InferenceEvent>) {
        service.sendPrompt(prompt = prompt, options = options, closeConversation = false).collect { event ->
            events += event
            val state = when (event) {
                is InferenceEvent.PartialResponse -> MessageGenerationState.GeneratingText(event.chunk, event.modelType)
                is InferenceEvent.AnswerStreamBoundary -> MessageGenerationState.AnswerStreamBoundary(event.modelType)
                is InferenceEvent.Finished -> MessageGenerationState.Finished(event.modelType)
                is InferenceEvent.Error -> MessageGenerationState.Failed(event.cause, event.modelType)
                else -> null
            }
            if (state != null) session.applyGenerationState(state)
            if (event is InferenceEvent.PartialResponse) onPartialResponseApplied?.invoke(event.chunk)
        }
    }

    private suspend fun Harness.snapshot(): MessageSnapshot =
        requireNotNull(snapshots.getSnapshot(key)) { "harness snapshot must exist" }.messages.getValue(assistantId)

    private fun MessageSnapshot.assistantTexts(): List<String> =
        transcriptSegments.filterIsInstance<MessageTranscriptSegment.AssistantText>().map { it.text }

    /** Latches a user stop on the first setHistory, inside the resume recreate (ENC-1243 review F1). */
    private class UserStopOnSetHistoryManager(private val delegate: FakeConversationManager) :
        ConversationManagerPort by delegate {
        private var histories = 0

        override suspend fun setHistory(messages: List<ChatMessage>) {
            histories += 1
            if (histories == 1) {
                delegate.cancelProcess()
                delegate.cancelCurrentGeneration()
            }
            delegate.setHistory(messages)
        }
    }

    /** Records an extra completed turn while the first recreate resolves its conversation. */
    private class RecordingOnRecreateManager(private val delegate: FakeConversationManager) :
        ConversationManagerPort by delegate {
        private var gets = 0

        override suspend fun getConversation(
            modelType: ModelType, options: GenerationOptions?, onLoadingStarted: suspend () -> Unit,
        ): OnDeviceConversationPort {
            gets += 1
            if (gets == 2) delegate.recordCompletedNativeToolTurn(
                toolName = TOOL_NAME_B, argumentsJson = TOOL_ARGS_B, resultJson = TOOL_RESULT_B,
            )
            return delegate.getConversation(modelType = modelType, options = options, onLoadingStarted = onLoadingStarted)
        }
    }

    /** Retracts the pending steer while the first recreate resolves, so consume misses after recreate. */
    private class RetractOnRecreateManager(
        private val delegate: FakeConversationManager,
        private val session: TurnSession,
        private val recreated: FakeLiteRtConversation,
    ) : ConversationManagerPort by delegate {
        private var gets = 0

        override suspend fun getConversation(
            modelType: ModelType, options: GenerationOptions?, onLoadingStarted: suspend () -> Unit,
        ): OnDeviceConversationPort {
            gets += 1
            if (gets == 2) session.retractHeadSteerForTest()
            if (gets >= 2) return recreated
            return delegate.getConversation(modelType = modelType, options = options, onLoadingStarted = onLoadingStarted)
        }
    }

    /**
     * Throws on the post-recreate tool-turn read: after setHistory committed
     * the preface but before consume (ENC-1244 review F1). The first read is
     * the pre-recreate snapshot; the second is the in-loop recheck.
     */
    private class FailingToolTurnsManager(private val delegate: FakeConversationManager) :
        ConversationManagerPort by delegate, CompletedNativeToolTurnsProvider {
        private var reads = 0

        override fun completedNativeToolTurns(): List<CompletedNativeToolTurn> {
            reads += 1
            if (reads == 2) throw IllegalStateException("tool turn record failed")
            return delegate.completedNativeToolTurns()
        }
    }

    private class RecreateFailingManager(private val delegate: FakeConversationManager) : ConversationManagerPort by delegate {
        private var gets = 0

        override suspend fun getConversation(
            modelType: ModelType, options: GenerationOptions?, onLoadingStarted: suspend () -> Unit,
        ): OnDeviceConversationPort {
            gets += 1
            if (gets > 1) throw IllegalStateException("recreate failed")
            return delegate.getConversation(modelType = modelType, options = options, onLoadingStarted = onLoadingStarted)
        }
    }

    private class Harness(
        val session: TurnSession,
        val snapshots: FakeActiveChatTurnSnapshotPort,
        val key: ActiveChatTurnKey,
        val assistantId: MessageId,
        val conversation: FakeLiteRtConversation,
        val manager: FakeConversationManager,
        val service: LiteRtInferenceServiceImpl,
        val options: GenerationOptions,
        private val telemetry: FakeTelemetry,
        val recreatedConversation: FakeLiteRtConversation? = null,
    ) {
        val outcomes: List<OperationOutcome>
            get() = telemetry.emittedEvents.filterIsInstance<OperationOutcome>()

        /** Runs on the collector thread after each PartialResponse is applied to the session. */
        var onPartialResponseApplied: ((String) -> Unit)? = null
    }

    private companion object {
        const val STEER_A: String = "steer while you work"
        const val STEER_B: String = "second steer"
        const val THOUGHT_ONLY: String = "thinking it over"
        const val SECOND_THOUGHT: String = "still thinking"
        const val IMAGE_URI: String = "content://media/original-photo"
        const val TOOL_NAME: String = "tavily_web_search"
        const val TOOL_ARGS: String = """{"query":"play"}"""
        const val TOOL_RESULT: String = """{"hits":["played"]}"""
        const val TOOL_NAME_B: String = "tavily_extract"
        const val TOOL_ARGS_B: String = """{"urls":"[]"}"""
        const val TOOL_RESULT_B: String = """{"pages":1}"""
    }
}

/**
 * Advances past the publish-coalesce window on every read so each publish
 * claims its slot: harness snapshot assertions observe every applied chunk.
 * (A static clock would coalesce mid-turn text away, leaving stale snapshots.)
 */
private class AdvancingTestClock : Clock {
    private var nowMs = 0L

    override fun currentTimeMillis(): Long {
        nowMs += SNAPSHOT_COALESCE_WINDOW_MS
        return nowMs
    }
}

// ENC-1355: retracts the queue head by id (legacy head retract deleted).
private suspend fun TurnSession.retractHeadSteerForTest() {
    pendingSteers().firstOrNull()?.let { retractQueuedSteer(it.id) }
}
