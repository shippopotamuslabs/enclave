package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnSnapshotPort
import com.browntowndev.enclave.application.usecase.inference.ActiveChatTurnSnapshotUseCase
import com.browntowndev.enclave.application.usecase.inference.ObserveToolExecutionEventsUseCase
import com.browntowndev.enclave.application.usecase.inference.ParseAppendBlocksArtifactIdUseCase
import com.browntowndev.enclave.application.usecase.inference.ParseWebSearchResultUseCase
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.StartArtifactParams
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolExecutionEvent
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.feature.chat.FakeToolExecutionEventPort
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ToolExecutionBannerCoordinatorTest {
    private val chatId = ChatId("chat-1")
    private val assistantMessageId = MessageId("assistant-1")
    private val turnKey = ActiveChatTurnKey(chatId = chatId, assistantMessageId = assistantMessageId)

    private class RecordingSnapshotPort : ActiveChatTurnSnapshotPort {
        val attachedArtifacts = mutableListOf<ArtifactGenerationRequest>()

        override fun observe(key: ActiveChatTurnKey): Flow<AccumulatedMessages?> = emptyFlow()

        override suspend fun publish(
            key: ActiveChatTurnKey,
            snapshot: AccumulatedMessages,
        ) = Unit

        override suspend fun markWebSearchSourcesExtracted(
            key: ActiveChatTurnKey,
            urls: List<String>,
        ) = Unit

        override suspend fun attachArtifact(
            key: ActiveChatTurnKey,
            assistantMessageId: MessageId,
            artifact: ArtifactGenerationRequest,
        ) {
            attachedArtifacts += artifact
        }

        override suspend fun attachMedia(
            key: ActiveChatTurnKey,
            assistantMessageId: MessageId,
            mediaUris: List<String>,
            mediaIds: List<String>,
            mediaTypes: List<String>,
            prompts: List<String>,
        ) = Unit

        override suspend fun acknowledgeHandoff(key: ActiveChatTurnKey) = Unit

        override suspend fun clear(key: ActiveChatTurnKey) = Unit

        override suspend fun getSnapshot(key: ActiveChatTurnKey): AccumulatedMessages? = null
    }

    private fun startedEvent(
        eventId: String,
        decodedParameters: StartArtifactParams?,
    ) = ToolExecutionEvent.Started(
        eventId = eventId,
        toolName = ToolDefinition.START_ARTIFACT.name,
        argumentsJson = """{"title":"JSON Title"}""",
        chatId = chatId,
        userMessageId = MessageId("user-1"),
        modelType = ModelType.FAST,
        decodedParameters = decodedParameters,
    )

    @Test
    fun `start_artifact banner attaches artifact using decoded parameters from the event`() =
        runTest {
            val eventPort = FakeToolExecutionEventPort()
            val snapshotPort = RecordingSnapshotPort()
            val coordinator =
                ToolExecutionBannerCoordinator(
                    observeToolExecutionEventsUseCase = ObserveToolExecutionEventsUseCase(eventPort),
                    loggingPort = FakeLoggingPort(),
                    activeChatTurnSnapshotUseCase = ActiveChatTurnSnapshotUseCase(snapshotPort),
                    parseWebSearchResultUseCase = ParseWebSearchResultUseCase(),
                    parseAppendBlocksArtifactIdUseCase = ParseAppendBlocksArtifactIdUseCase(),
                    clock = SystemClock(),
                )
            coordinator.start(
                scope = backgroundScope,
                currentChatId = { chatId },
                initialChatId = chatId,
                activeTurnKey = { turnKey },
                onExtractingUrl = {},
            )

            runCurrent()
            eventPort.events.emit(startedEvent("tool-1", StartArtifactParams(title = "Decoded Title")))
            runCurrent()
            eventPort.events.emit(
                ToolExecutionEvent.Finished(
                    eventId = "tool-1",
                    chatId = chatId,
                    userMessageId = MessageId("user-1"),
                    resultJson = """{"artifactId":"art-1"}""",
                ),
            )
            runCurrent()
            advanceTimeBy(1_100)
            runCurrent()

            assertEquals(1, snapshotPort.attachedArtifacts.size)
            assertEquals("Decoded Title", snapshotPort.attachedArtifacts[0].title)
            assertEquals("art-1", snapshotPort.attachedArtifacts[0].artifactId)
        }

    @Test
    fun `start_artifact banner does not decode raw argumentsJson itself`() =
        runTest {
            // ENC-686: with no decoded parameters on the event, the title in
            // raw argumentsJson must NOT be picked up by feature code.
            val eventPort = FakeToolExecutionEventPort()
            val snapshotPort = RecordingSnapshotPort()
            val coordinator =
                ToolExecutionBannerCoordinator(
                    observeToolExecutionEventsUseCase = ObserveToolExecutionEventsUseCase(eventPort),
                    loggingPort = FakeLoggingPort(),
                    activeChatTurnSnapshotUseCase = ActiveChatTurnSnapshotUseCase(snapshotPort),
                    parseWebSearchResultUseCase = ParseWebSearchResultUseCase(),
                    parseAppendBlocksArtifactIdUseCase = ParseAppendBlocksArtifactIdUseCase(),
                    clock = SystemClock(),
                )
            coordinator.start(
                scope = backgroundScope,
                currentChatId = { chatId },
                initialChatId = chatId,
                activeTurnKey = { turnKey },
                onExtractingUrl = {},
            )

            runCurrent()
            eventPort.events.emit(startedEvent("tool-1", decodedParameters = null))
            runCurrent()
            eventPort.events.emit(
                ToolExecutionEvent.Finished(
                    eventId = "tool-1",
                    chatId = chatId,
                    userMessageId = MessageId("user-1"),
                    resultJson = """{"artifactId":"art-1"}""",
                ),
            )
            runCurrent()
            advanceTimeBy(1_100)
            runCurrent()

            assertTrue(snapshotPort.attachedArtifacts.isEmpty())
        }
}
