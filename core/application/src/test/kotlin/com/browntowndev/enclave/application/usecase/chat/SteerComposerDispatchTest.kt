package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-1251: [SteerComposerUseCase.dispatchDuringLiveTurn] outcomes against a
 * real registry/session graph. Null means "no steer landed, send is a normal
 * turn"; KeptDraft means a live turn owns the press but the draft stays.
 */
class SteerComposerDispatchTest {
    @Test
    fun `no live session returns null`() =
        runTest {
            val composer = SteerComposerUseCase(TurnSessionRegistry())
            assertNull(composer.dispatchDuringLiveTurn(defaultChatId, "steer this", hasAttachments = false))
        }

    @Test
    fun `registered but not started session returns null`() =
        runTest {
            val harness = dispatchHarness(activate = false)
            assertNull(harness.composer.dispatchDuringLiveTurn(defaultChatId, "steer this", hasAttachments = false))
            assertTrue(harness.port.pending().isEmpty())
        }

    @Test
    fun `live turn accepts the steer`() =
        runTest {
            val harness = dispatchHarness(activate = true)
            val outcome = harness.composer.dispatchDuringLiveTurn(defaultChatId, "steer this", hasAttachments = false)
            assertEquals(SteerDuringTurn.Submitted, outcome)
            assertEquals("steer this", harness.port.pending().single().verbatim)
        }

    @Test
    fun `blank text during a live turn keeps the draft`() =
        runTest {
            val harness = dispatchHarness(activate = true)
            val outcome = harness.composer.dispatchDuringLiveTurn(defaultChatId, "  ", hasAttachments = false)
            assertEquals(SteerDuringTurn.KeptDraft, outcome)
            assertTrue(harness.port.pending().isEmpty())
        }

    @Test
    fun `attachments during a live turn keep the draft`() =
        runTest {
            val harness = dispatchHarness(activate = true)
            val outcome = harness.composer.dispatchDuringLiveTurn(defaultChatId, "with a photo", hasAttachments = true)
            assertEquals(SteerDuringTurn.KeptDraft, outcome)
            assertTrue(harness.port.pending().isEmpty())
        }

    // ENC-1355: the occupied-slot draft keep is gone. A second press during
    // the same live turn submits and queues behind the first steer.
    @Test
    fun `second steer during a live turn submits and queues`() =
        runTest {
            val harness = dispatchHarness(activate = true)
            assertEquals(
                SteerDuringTurn.Submitted,
                harness.composer.dispatchDuringLiveTurn(defaultChatId, "first", hasAttachments = false),
            )
            val outcome = harness.composer.dispatchDuringLiveTurn(defaultChatId, "second", hasAttachments = false)
            assertEquals(SteerDuringTurn.Submitted, outcome)
            assertEquals(listOf("first", "second"), harness.port.pending().map { it.verbatim })
        }

    // ENC-1355: three presses during one live turn all submit, in order.
    @Test
    fun `three steers during a live turn all submit in order`() =
        runTest {
            val harness = dispatchHarness(activate = true)
            listOf("one", "two", "three").forEach { text ->
                assertEquals(
                    SteerDuringTurn.Submitted,
                    harness.composer.dispatchDuringLiveTurn(defaultChatId, text, hasAttachments = false),
                )
            }
            assertEquals(listOf("one", "two", "three"), harness.port.pending().map { it.verbatim })
            // Blank and attachment presses still keep the draft behind the queue.
            assertEquals(
                SteerDuringTurn.KeptDraft,
                harness.composer.dispatchDuringLiveTurn(defaultChatId, "  ", hasAttachments = false),
            )
            assertEquals(
                SteerDuringTurn.KeptDraft,
                harness.composer.dispatchDuringLiveTurn(defaultChatId, "with a photo", hasAttachments = true),
            )
            assertEquals(listOf("one", "two", "three"), harness.port.pending().map { it.verbatim })
        }

    @Test
    fun `rejected not active returns null`() =
        runTest {
            val harness = dispatchHarness(activate = true, port = RejectingInsertSteerPort())
            assertNull(harness.composer.dispatchDuringLiveTurn(defaultChatId, "steer this", hasAttachments = false))
        }
}

/** ENC-1251 bullet 4: the inactive composer is a no-op with no registry behind it. */
class InactiveSteerComposerTest {
    @Test
    fun `inactive composer dispatches nothing and reports no pending steer`() =
        runTest {
            val composer = SteerComposerUseCase.inactive()
            assertNull(composer.dispatchDuringLiveTurn(defaultChatId, "steer this", hasAttachments = false))
            assertTrue(composer.observeQueue(defaultChatId).first().isEmpty())
            assertNull(composer.retractSteer(defaultChatId, SteerId("x")))
            assertFalse(composer.updateSteerText(defaultChatId, SteerId("x"), "edited"))
            assertFalse(composer.setSteerHeld(defaultChatId, SteerId("x"), held = true))
            assertFalse(composer.setSteerHeld(defaultChatId, SteerId("x"), held = false))
            assertNull(composer.observePending(defaultChatId).first())
            assertTrue(composer.pendingDegradedHandoffs(defaultChatId).isEmpty())
            assertFalse(composer.acknowledgeDegradedHandoff(defaultChatId, SteerId("x")))
            assertNull(composer.retractPending(defaultChatId))
            assertTrue(composer.prepareDegradedFollowUp(defaultChatId) is DegradedFollowUpPrep.None)
            composer.awaitSessionRemoved(defaultTurnKey)
        }
}

private data class DispatchHarness(
    val composer: SteerComposerUseCase,
    val port: TurnSteerPort,
)

private suspend fun dispatchHarness(
    activate: Boolean,
    port: TurnSteerPort = FakeTurnSteerPort(),
): DispatchHarness {
    val registry = TurnSessionRegistry()
    val session = started(port)
    if (activate) session.start()
    registry.register(session)
    return DispatchHarness(SteerComposerUseCase(registry), port)
}

/** Every insert loses without leaving a row behind, so submits read RejectedNotActive. */
private class RejectingInsertSteerPort : TurnSteerPort {
    override suspend fun insertPending(row: SteerRow): Boolean = false

    override suspend fun updatePendingVerbatim(
        id: SteerId,
        verbatim: String,
    ): Boolean = false

    override suspend fun transition(
        row: SteerRow,
        from: SteerPhase,
    ): Boolean = false

    override suspend fun load(id: SteerId): SteerRow? = null

    override suspend fun pending(): List<SteerRow> = emptyList()

    override suspend fun degraded(): List<SteerRow> = emptyList()
}
