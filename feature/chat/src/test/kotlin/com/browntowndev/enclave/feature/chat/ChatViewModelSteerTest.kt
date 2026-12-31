package com.browntowndev.enclave.feature.chat

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.usecase.chat.SteerComposerUseCase
import com.browntowndev.enclave.application.usecase.chat.TurnSession
import com.browntowndev.enclave.application.usecase.chat.TurnSessionFactory
import com.browntowndev.enclave.application.usecase.chat.TurnSessionRegistry
import com.browntowndev.enclave.application.usecase.chat.observeQueue
import com.browntowndev.enclave.application.usecase.chat.releaseSteer
import com.browntowndev.enclave.application.usecase.chat.retractQueuedSteer
import com.browntowndev.enclave.application.usecase.chat.submitSteer
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeExtractedUrlTracker
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.core.testing.FakeStudioPort
import com.browntowndev.enclave.core.testing.FakeTurnSteerPort
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.MainDispatcherRule
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.feature.chat.delegates.ChatSteerEditor
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Mode
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.util.SystemClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

/**
 * ENC-1355: state-based ViewModel tests for the queued-steer bubbles and the
 * composer edit state in `ChatSteerEditor` ([ChatSteerEditor.queuedSteersFlow],
 * [ChatSteerEditor.beginSteerEdit], [ChatSteerEditor.onSteerEditTextChange],
 * [ChatSteerEditor.saveSteerEdit], [ChatSteerEditor.cancelSteerEdit],
 * [ChatSteerEditor.removeSteerFromQueue]). The harness resolves steers
 * through a real [TurnSessionRegistry], so assertions read resulting UI and
 * session-queue state (FIFO texts, held flags, edit draft) only.
 */
@ExtendWith(MainDispatcherRule::class)
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelSteerTest {
    private val chatId = ChatId("chat")

    private data class SteerSetup(
        val harness: ChatViewModelTestSupport.Harness,
        val session: TurnSession,
    ) {
        val viewModel: ChatViewModel get() = harness.viewModel

        /** Session queue texts in FIFO order. */
        fun queuedTexts(): List<String> = session.observeQueue().value.map { queued -> queued.row.verbatim }

        /** Session queue held flags in FIFO order. */
        fun queuedHeld(): List<Boolean> = session.observeQueue().value.map { queued -> queued.held }

        /** Session queue ids in FIFO order. */
        fun queuedIds(): List<String> = session.observeQueue().value.map { queued -> queued.row.id.value }
    }

    /**
     * Builds a harness whose orchestrator resolves steers through a real
     * [TurnSessionRegistry]. The registered session holds [verbatims] as its
     * pending queue. When [adoptChat] is set, [chatId] becomes the
     * orchestrator's current chat.
     */
    private suspend fun steerSetup(
        verbatims: List<String>,
        adoptChat: Boolean,
        composerFactory: (TurnSessionRegistry) -> SteerComposerUseCase = { registry -> SteerComposerUseCase(registry) },
    ): SteerSetup {
        val registry = TurnSessionRegistry()
        val factory =
            TurnSessionFactory(
                chatPort = FakeChatPort(),
                snapshotPort = FakeActiveChatTurnSnapshotPort(),
                clock = SystemClock(),
                embeddingEngine = FakeEmbeddingEngine(),
                messagePort = FakeMessagePort(),
                extractedUrlTracker = FakeExtractedUrlTracker(),
            )
        factory.steerPort = FakeTurnSteerPort()
        val session =
            factory.start(
                mode = Mode.DEFAULT,
                key = ActiveChatTurnKey(chatId, MessageId("assistant")),
                userMessageId = MessageId("user"),
                primaryModelType = ModelType.DEFAULT,
            )
        registry.register(session)
        session.start()
        verbatims.forEach { verbatim -> session.submitSteer(verbatim) }
        val harness =
            ChatViewModelTestSupport.createHarness(
                settingsUseCases = FakeChatSettingsUseCases(),
                chatUseCases = FakeChatUseCases(),
                savedStateHandle = SavedStateHandle(),
                cancelInferenceUseCase = FakeCancelInferenceUseCase(),
                inferenceLockManager = FakeInferenceLockManager(),
                modelDisplayNamesUseCase = FakeGetModelDisplayNameUseCase(),
                activeModelProvider = FakeActiveModelProvider(),
                toolExecutionEventPort = FakeToolExecutionEventPort(),
                errorHandler = FakeViewModelErrorHandler(),
                activeChatTurnSnapshotPort = FakeActiveChatTurnSnapshotPort(),
                playbackController = FakeTtsPlaybackController(),
                studioRepository = FakeStudioPort(),
                shareChatUseCase = FakeShareChatUseCase(),
                chatRepository = FakeChatPort(),
                exportArtifactDocumentsUseCase = FakeExportArtifactDocumentsUseCase(),
                stageImageAttachmentUseCase = FakeStageImageAttachmentUseCase(),
                steerComposer = composerFactory(registry),
            )
        if (adoptChat) {
            harness.inferenceOrchestrator.adoptChatId(chatId)
        }
        return SteerSetup(harness = harness, session = session)
    }

    @Test
    fun `queue emission maps to uiState in FIFO order with held flags`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE, TWO), adoptChat = true)
            collectChatUiState(setup.viewModel)
            advanceUntilIdle()

            val queued = setup.viewModel.uiState.value.queuedSteers
            assertEquals(listOf(ONE, TWO), queued.map { it.text })
            assertEquals(setup.queuedIds(), queued.map { it.id })
            assertTrue(queued.all { !it.held })
            assertNull(setup.viewModel.uiState.value.steerEdit)
        }

    @Test
    fun `beginSteerEdit seeds the draft from the verbatim and holds the steer`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE, TWO), adoptChat = true)
            collectChatUiState(setup.viewModel)
            setup.viewModel.chatInputActions.onInputChange("draft")
            advanceUntilIdle()
            val secondId = setup.viewModel.uiState.value.queuedSteers[1].id

            setup.viewModel.chatSteerEditor.beginSteerEdit(secondId)
            advanceUntilIdle()

            assertEquals(SteerEditUi(steerId = secondId, draft = TWO), setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(false, true), setup.queuedHeld())
            assertEquals("draft", setup.viewModel.uiState.value.inputText)
        }

    @Test
    fun `steer edit text change updates only the draft`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE, TWO), adoptChat = true)
            collectChatUiState(setup.viewModel)
            setup.viewModel.chatInputActions.onInputChange("draft")
            advanceUntilIdle()
            val firstId = setup.viewModel.uiState.value.queuedSteers[0].id
            setup.viewModel.chatSteerEditor.beginSteerEdit(firstId)
            advanceUntilIdle()

            setup.viewModel.chatSteerEditor.onSteerEditTextChange("edited one")
            advanceUntilIdle()

            assertEquals("edited one", setup.viewModel.uiState.value.steerEdit?.draft)
            assertEquals(listOf(ONE, TWO), setup.queuedTexts())
            assertEquals("draft", setup.viewModel.uiState.value.inputText)
        }

    @Test
    fun `saveSteerEdit writes the draft back in place, releases the hold, and clears the edit`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE, TWO), adoptChat = true)
            collectChatUiState(setup.viewModel)
            setup.viewModel.chatInputActions.onInputChange("draft")
            advanceUntilIdle()
            val secondId = setup.viewModel.uiState.value.queuedSteers[1].id
            setup.viewModel.chatSteerEditor.beginSteerEdit(secondId)
            setup.viewModel.chatSteerEditor.onSteerEditTextChange("edited two")
            advanceUntilIdle()

            setup.viewModel.chatSteerEditor.saveSteerEdit()
            advanceUntilIdle()

            assertEquals(listOf(ONE, "edited two"), setup.queuedTexts())
            assertEquals(listOf(false, false), setup.queuedHeld())
            assertNull(setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(ONE, "edited two"), setup.viewModel.uiState.value.queuedSteers.map { it.text })
            assertEquals("draft", setup.viewModel.uiState.value.inputText)
        }

    @Test
    fun `blank save is a no-op and keeps the edit`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE, TWO), adoptChat = true)
            collectChatUiState(setup.viewModel)
            advanceUntilIdle()
            val firstId = setup.viewModel.uiState.value.queuedSteers[0].id
            setup.viewModel.chatSteerEditor.beginSteerEdit(firstId)
            setup.viewModel.chatSteerEditor.onSteerEditTextChange("   ")
            advanceUntilIdle()

            setup.viewModel.chatSteerEditor.saveSteerEdit()
            advanceUntilIdle()

            assertEquals(SteerEditUi(steerId = firstId, draft = "   "), setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(ONE, TWO), setup.queuedTexts())
            assertEquals(listOf(true, false), setup.queuedHeld())
        }

    @Test
    fun `cancelSteerEdit releases the hold, keeps the verbatim, and clears the edit`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE, TWO), adoptChat = true)
            collectChatUiState(setup.viewModel)
            setup.viewModel.chatInputActions.onInputChange("draft")
            advanceUntilIdle()
            val secondId = setup.viewModel.uiState.value.queuedSteers[1].id
            setup.viewModel.chatSteerEditor.beginSteerEdit(secondId)
            setup.viewModel.chatSteerEditor.onSteerEditTextChange("edited two")
            advanceUntilIdle()

            setup.viewModel.chatSteerEditor.cancelSteerEdit()
            advanceUntilIdle()

            assertNull(setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(ONE, TWO), setup.queuedTexts())
            assertEquals(listOf(false, false), setup.queuedHeld())
            assertEquals("draft", setup.viewModel.uiState.value.inputText)
        }

    @Test
    fun `removeSteerFromQueue retracts by id and clears the edit`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE, TWO, THREE), adoptChat = true)
            collectChatUiState(setup.viewModel)
            setup.viewModel.chatInputActions.onInputChange("draft")
            advanceUntilIdle()
            val queuedBefore = setup.viewModel.uiState.value.queuedSteers
            setup.viewModel.chatSteerEditor.beginSteerEdit(queuedBefore[1].id)
            advanceUntilIdle()

            setup.viewModel.chatSteerEditor.removeSteerFromQueue()
            advanceUntilIdle()

            assertNull(setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(ONE, THREE), setup.queuedTexts())
            assertEquals(
                listOf(queuedBefore[0].id, queuedBefore[2].id),
                setup.viewModel.uiState.value.queuedSteers.map { it.id },
            )
            assertEquals("draft", setup.viewModel.uiState.value.inputText)
        }

    @Test
    fun `queue emission without the editing steer auto-clears the edit`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE, TWO), adoptChat = true)
            collectChatUiState(setup.viewModel)
            advanceUntilIdle()
            val secondId = setup.viewModel.uiState.value.queuedSteers[1].id
            setup.viewModel.chatSteerEditor.beginSteerEdit(secondId)
            advanceUntilIdle()
            assertEquals(secondId, setup.viewModel.uiState.value.steerEdit?.steerId)

            setup.session.retractQueuedSteer(SteerId(secondId))
            advanceUntilIdle()

            assertNull(setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(ONE), setup.viewModel.uiState.value.queuedSteers.map { it.text })
        }

    @Test
    fun `queue shrinking ahead of the edit renumbers the derived banner position`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE, TWO, THREE), adoptChat = true)
            collectChatUiState(setup.viewModel)
            advanceUntilIdle()
            val queuedBefore = setup.viewModel.uiState.value.queuedSteers
            val thirdId = queuedBefore[2].id
            setup.viewModel.chatSteerEditor.beginSteerEdit(thirdId)
            advanceUntilIdle()

            fun derivedPosition(): Int {
                val state = setup.viewModel.uiState.value
                val editId = state.steerEdit?.steerId ?: return 0
                return state.queuedSteers.indexOfFirst { queued -> queued.id == editId } + 1
            }
            assertEquals(3, derivedPosition())
            assertEquals(3, setup.viewModel.uiState.value.queuedSteers.size)

            setup.session.retractQueuedSteer(SteerId(queuedBefore[0].id))
            advanceUntilIdle()

            assertEquals(listOf(queuedBefore[1].id, thirdId), setup.viewModel.uiState.value.queuedSteers.map { it.id })
            assertEquals(thirdId, setup.viewModel.uiState.value.steerEdit?.steerId)
            assertEquals(2, derivedPosition())
            assertEquals(2, setup.viewModel.uiState.value.queuedSteers.size)
        }

    @Test
    fun `beginSteerEdit with an unknown id is a no-op`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE), adoptChat = true)
            collectChatUiState(setup.viewModel)
            advanceUntilIdle()

            setup.viewModel.chatSteerEditor.beginSteerEdit("missing")
            advanceUntilIdle()

            assertNull(setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(false), setup.queuedHeld())
            assertEquals(listOf(ONE), setup.queuedTexts())
        }

    // ENC-1355 correction: switching the edit target releases the previous
    // steer hold, or that steer would stay held from delivery forever.
    @Test
    fun `beginSteerEdit on a different steer releases the previous hold`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE, TWO), adoptChat = true)
            collectChatUiState(setup.viewModel)
            setup.viewModel.chatInputActions.onInputChange("draft")
            advanceUntilIdle()
            val queued = setup.viewModel.uiState.value.queuedSteers
            setup.viewModel.chatSteerEditor.beginSteerEdit(queued[0].id)
            setup.viewModel.chatSteerEditor.onSteerEditTextChange("edited one")
            advanceUntilIdle()
            assertEquals(listOf(true, false), setup.queuedHeld())

            setup.viewModel.chatSteerEditor.beginSteerEdit(queued[1].id)
            advanceUntilIdle()

            assertEquals(SteerEditUi(steerId = queued[1].id, draft = TWO), setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(false, true), setup.queuedHeld())
            assertEquals(listOf(ONE, TWO), setup.queuedTexts())
            assertEquals("draft", setup.viewModel.uiState.value.inputText)
        }

    @Test
    fun `beginSteerEdit on the editing steer keeps the in-progress draft`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE, TWO), adoptChat = true)
            collectChatUiState(setup.viewModel)
            advanceUntilIdle()
            val firstId = setup.viewModel.uiState.value.queuedSteers[0].id
            setup.viewModel.chatSteerEditor.beginSteerEdit(firstId)
            setup.viewModel.chatSteerEditor.onSteerEditTextChange("edited one")
            advanceUntilIdle()

            setup.viewModel.chatSteerEditor.beginSteerEdit(firstId)
            advanceUntilIdle()

            assertEquals(SteerEditUi(steerId = firstId, draft = "edited one"), setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(true, false), setup.queuedHeld())
        }

    // ENC-1355 correction: while a save is in flight, typing and a second
    // save are ignored, so late keystrokes cannot lose to the save clearing
    // the edit and one save lands exactly one atomic call.
    @Test
    fun `save in flight ignores typing and a second save`() =
        runTest {
            var fakeComposer: ControllableSteerComposer? = null
            val setup =
                steerSetup(verbatims = listOf(ONE), adoptChat = true) { registry ->
                    ControllableSteerComposer(registry).also { fakeComposer = it }
                }
            collectChatUiState(setup.viewModel)
            advanceUntilIdle()
            val firstId = setup.viewModel.uiState.value.queuedSteers[0].id
            setup.viewModel.chatSteerEditor.beginSteerEdit(firstId)
            setup.viewModel.chatSteerEditor.onSteerEditTextChange("edited one")
            advanceUntilIdle()
            fakeComposer?.saveGate = kotlinx.coroutines.CompletableDeferred()

            setup.viewModel.chatSteerEditor.saveSteerEdit()
            assertTrue(setup.viewModel.chatSteerEditor.steerEditSaveInFlightState.value)
            setup.viewModel.chatSteerEditor.onSteerEditTextChange("late typing")
            assertEquals("edited one", setup.viewModel.chatSteerEditor.steerEditState.value?.draft)
            setup.viewModel.chatSteerEditor.saveSteerEdit()
            fakeComposer?.saveGate?.complete(Unit)
            advanceUntilIdle()

            assertEquals(listOf("edited one"), setup.queuedTexts())
            assertEquals(listOf(false), setup.queuedHeld())
            assertNull(setup.viewModel.uiState.value.steerEdit)
            assertTrue(!setup.viewModel.chatSteerEditor.steerEditSaveInFlightState.value)
            assertEquals(listOf(firstId to "edited one"), fakeComposer?.saveCalls)
        }

    @Test
    fun `failed save keeps the edit and draft, and a retry lands`() =
        runTest {
            var fakeComposer: ControllableSteerComposer? = null
            val setup =
                steerSetup(verbatims = listOf(ONE, TWO), adoptChat = true) { registry ->
                    ControllableSteerComposer(registry).also { fakeComposer = it }
                }
            collectChatUiState(setup.viewModel)
            advanceUntilIdle()
            val firstId = setup.viewModel.uiState.value.queuedSteers[0].id
            setup.viewModel.chatSteerEditor.beginSteerEdit(firstId)
            setup.viewModel.chatSteerEditor.onSteerEditTextChange("edited one")
            advanceUntilIdle()
            fakeComposer?.saveResult = false

            setup.viewModel.chatSteerEditor.saveSteerEdit()
            advanceUntilIdle()

            assertEquals(SteerEditUi(steerId = firstId, draft = "edited one"), setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(ONE, TWO), setup.queuedTexts())
            assertEquals(listOf(true, false), setup.queuedHeld())
            assertTrue(!setup.viewModel.chatSteerEditor.steerEditSaveInFlightState.value)

            fakeComposer?.saveResult = null
            setup.viewModel.chatSteerEditor.saveSteerEdit()
            advanceUntilIdle()

            assertEquals(listOf("edited one", TWO), setup.queuedTexts())
            assertEquals(listOf(false, false), setup.queuedHeld())
            assertNull(setup.viewModel.uiState.value.steerEdit)
        }

    @Test
    fun `save exception keeps the edit and clears the in-flight guard`() =
        runTest {
            var fakeComposer: ControllableSteerComposer? = null
            val setup =
                steerSetup(verbatims = listOf(ONE), adoptChat = true) { registry ->
                    ControllableSteerComposer(registry).also { fakeComposer = it }
                }
            collectChatUiState(setup.viewModel)
            advanceUntilIdle()
            val firstId = setup.viewModel.uiState.value.queuedSteers[0].id
            setup.viewModel.chatSteerEditor.beginSteerEdit(firstId)
            setup.viewModel.chatSteerEditor.onSteerEditTextChange("edited one")
            advanceUntilIdle()
            fakeComposer?.saveFailure = RuntimeException("db gone")

            setup.viewModel.chatSteerEditor.saveSteerEdit()
            advanceUntilIdle()

            assertEquals(SteerEditUi(steerId = firstId, draft = "edited one"), setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(ONE), setup.queuedTexts())
            assertEquals(listOf(true), setup.queuedHeld())
            assertTrue(!setup.viewModel.chatSteerEditor.steerEditSaveInFlightState.value)
        }

    // ENC-1355 completion: cancel captures the chat synchronously, so the
    // release lands on the original chat session even when the current
    // chat moves on before the launched release runs.
    @Test
    fun `cancelSteerEdit releases the hold on the captured chat`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE, TWO), adoptChat = true)
            collectChatUiState(setup.viewModel)
            advanceUntilIdle()
            val secondId = setup.viewModel.uiState.value.queuedSteers[1].id
            setup.viewModel.chatSteerEditor.beginSteerEdit(secondId)
            advanceUntilIdle()
            assertEquals(listOf(false, true), setup.queuedHeld())

            setup.viewModel.chatSteerEditor.cancelSteerEdit()
            setup.harness.inferenceOrchestrator.adoptChatId(ChatId("other"))
            advanceUntilIdle()

            assertEquals(listOf(false, false), setup.queuedHeld())
            assertNull(setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(ONE, TWO), setup.queuedTexts())
        }

    @Test
    fun `removeSteerFromQueue keeps the edit open when the retract is refused`() =
        runTest {
            var fakeComposer: ControllableSteerComposer? = null
            val setup =
                steerSetup(verbatims = listOf(ONE, TWO), adoptChat = true) { registry ->
                    ControllableSteerComposer(registry).also { fakeComposer = it }
                }
            collectChatUiState(setup.viewModel)
            advanceUntilIdle()
            val firstId = setup.viewModel.uiState.value.queuedSteers[0].id
            setup.viewModel.chatSteerEditor.beginSteerEdit(firstId)
            setup.viewModel.chatSteerEditor.onSteerEditTextChange("edited one")
            advanceUntilIdle()
            fakeComposer?.refuseRetract = true

            setup.viewModel.chatSteerEditor.removeSteerFromQueue()
            advanceUntilIdle()

            assertEquals(SteerEditUi(steerId = firstId, draft = "edited one"), setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(ONE, TWO), setup.queuedTexts())
            assertEquals(listOf(true, false), setup.queuedHeld())

            fakeComposer?.refuseRetract = false
            setup.viewModel.chatSteerEditor.removeSteerFromQueue()
            advanceUntilIdle()

            assertNull(setup.viewModel.uiState.value.steerEdit)
            assertEquals(listOf(TWO), setup.queuedTexts())
        }

    // ENC-1355 completion: a queue emission that re-emits the editing steer
    // with held == false (replacement session) re-asserts the hold.
    @Test
    fun `queue emission with held false for the editing steer re-holds it`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE, TWO), adoptChat = true)
            collectChatUiState(setup.viewModel)
            advanceUntilIdle()
            val firstId = setup.viewModel.uiState.value.queuedSteers[0].id
            setup.viewModel.chatSteerEditor.beginSteerEdit(firstId)
            advanceUntilIdle()
            assertEquals(listOf(true, false), setup.queuedHeld())

            assertTrue(setup.session.releaseSteer(SteerId(firstId)))
            advanceUntilIdle()

            assertEquals(listOf(true, false), setup.queuedHeld())
            assertEquals(firstId, setup.viewModel.uiState.value.steerEdit?.steerId)
        }

    @Test
    fun `queuedSteersFlow emits empty with no current chat`() =
        runTest {
            val setup = steerSetup(verbatims = listOf(ONE), adoptChat = false)

            setup.viewModel.chatSteerEditor.queuedSteersFlow().test {
                assertEquals(emptyList<QueuedSteerUi>(), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    private companion object {
        const val ONE = "steer one"
        const val TWO = "steer two"
        const val THREE = "steer three"
    }
}

/**
 * Recording [SteerComposerUseCase] over a real registry (ENC-1355
 * correction): delegates to the real atomic save and retract unless
 * [saveResult], [saveFailure], or [refuseRetract] injects a failure.
 */
private class ControllableSteerComposer(
    registry: TurnSessionRegistry,
) : SteerComposerUseCase(registry) {
    /** When set, the atomic save returns this instead of running for real. */
    var saveResult: Boolean? = null

    /** When set, the atomic save throws this after recording the call. */
    var saveFailure: Throwable? = null

    /** When set, the atomic save suspends until this gate completes. */
    var saveGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    /** When true, retract refuses and returns null while the steer stays queued. */
    var refuseRetract: Boolean = false

    /** Recorded atomic saves as steer id to text pairs, in call order. */
    val saveCalls = mutableListOf<Pair<String, String>>()

    override suspend fun updateSteerTextAndRelease(
        chatId: ChatId,
        steerId: SteerId,
        text: String,
    ): Boolean {
        saveCalls += steerId.value to text
        saveFailure?.let { throw it }
        saveGate?.await()
        return saveResult ?: super.updateSteerTextAndRelease(chatId, steerId, text)
    }

    override suspend fun retractSteer(
        chatId: ChatId,
        steerId: SteerId,
    ): String? = if (refuseRetract) null else super.retractSteer(chatId, steerId)
}
