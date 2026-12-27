package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.TurnStage
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.ShareState
import com.browntowndev.enclave.feature.chat.mapping.ChatMessageUiMapper
import com.browntowndev.enclave.feature.chat.mapping.PhotoAttachmentPolicy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatUiStateReducerTurnPhaseTest {
    private val chatId = ChatId("chat")
    private val stepOneId = MessageId("step-1")
    private val stepTwoId = MessageId("step-2")
    private val turnKey = ActiveChatTurnKey(chatId, stepTwoId)
    private val reducer = ChatUiStateReducer(ChatMessageUiMapper())

    @Test
    fun `E22 engine loading phase shows EngineLoading and blocks stop`() {
        val result =
            reduce(
                dbMessages = listOf(assistantRow(stepTwoId, MessageState.PROCESSING, createdAt = 2L)),
                activeTurnSnapshot =
                    AccumulatedMessages(
                        mapOf(
                            stepTwoId to
                                liveSnapshot(
                                    id = stepTwoId,
                                    turnPhase = TurnPhase.Active(TurnStage.LOADING),
                                ),
                        ),
                    ),
            )

        assertEquals(IndicatorState.EngineLoading, result.uiState.messages.single().indicatorState)
        assertTrue(result.uiState.isGenerating)
        assertFalse(result.uiState.canStop)
    }

    @Test
    fun `council row 13 completed step is complete while sibling active drives screen`() {
        val result =
            reduce(
                dbMessages =
                    listOf(
                        assistantRow(stepOneId, MessageState.COMPLETE, content = "step one answer", createdAt = 1L),
                        assistantRow(stepTwoId, MessageState.PROCESSING, createdAt = 2L),
                    ),
                activeTurnSnapshot =
                    AccumulatedMessages(
                        mapOf(
                            // Stale live snapshot for the completed step: the
                            // terminal DB row wins (slice D) and renders Complete.
                            stepOneId to
                                liveSnapshot(
                                    id = stepOneId,
                                    content = "stale live text",
                                    turnPhase = TurnPhase.Active(TurnStage.GENERATING),
                                ),
                            stepTwoId to
                                liveSnapshot(
                                    id = stepTwoId,
                                    content = "step two partial",
                                    turnPhase = TurnPhase.Active(TurnStage.GENERATING),
                                ),
                        ),
                    ),
            )

        val stepOne = result.uiState.messages.first { message -> message.id == stepOneId.value }
        val stepTwo = result.uiState.messages.first { message -> message.id == stepTwoId.value }
        assertTrue(stepOne.indicatorState is IndicatorState.Complete)
        assertEquals("step one answer", stepOne.content.text)
        assertTrue(stepTwo.indicatorState is IndicatorState.Generating)
        assertTrue(result.uiState.isGenerating)
        assertTrue(result.uiState.canStop)
    }

    @Test
    fun `council row 17 all steps terminal renders idle screen`() {
        val result =
            reduce(
                dbMessages =
                    listOf(
                        assistantRow(stepOneId, MessageState.COMPLETE, content = "step one answer", createdAt = 1L),
                        assistantRow(stepTwoId, MessageState.COMPLETE, content = "step two answer", createdAt = 2L),
                    ),
                activeTurnSnapshot =
                    AccumulatedMessages(
                        mapOf(
                            stepTwoId to
                                liveSnapshot(
                                    id = stepTwoId,
                                    content = "step two answer",
                                    turnPhase = TurnPhase.Terminal(TurnOutcome.Finished),
                                ),
                        ),
                    ),
            )

        assertTrue(
            result.uiState.messages.all { message -> message.indicatorState is IndicatorState.Complete },
        )
        assertFalse(result.uiState.isGenerating)
        assertTrue(result.uiState.canStop)
    }

    @Test
    fun `snapshot-only thinking row clamps to processing indicator with stop available`() {
        val result =
            reduce(
                dbMessages = emptyList(),
                activeTurnSnapshot =
                    AccumulatedMessages(
                        mapOf(
                            stepTwoId to
                                liveSnapshot(
                                    id = stepTwoId,
                                    turnPhase = TurnPhase.Active(TurnStage.THINKING),
                                ),
                        ),
                    ),
            )

        assertEquals(
            IndicatorState.Processing,
            result.uiState.messages.single().indicatorState,
        )
        assertTrue(result.uiState.isGenerating)
        assertTrue(result.uiState.canStop)
    }

    private fun assistantRow(
        id: MessageId,
        state: MessageState,
        content: String = "",
        createdAt: Long,
    ): Message =
        Message(
            id = id,
            chatId = chatId,
            role = Role.ASSISTANT,
            content = Content(text = content),
            messageState = state,
            createdAt = createdAt,
            modelType = ModelType.THINKING,
        )

    private fun liveSnapshot(
        id: MessageId,
        content: String = "",
        turnPhase: TurnPhase,
    ): MessageSnapshot =
        MessageSnapshot(
            messageId = id,
            modelType = ModelType.THINKING,
            content = content,
            thinkingRaw = "",
            messageState = MessageState.GENERATING,
            turnPhase = turnPhase,
        )

    private fun reduce(
        dbMessages: List<Message>,
        activeTurnSnapshot: AccumulatedMessages?,
    ) = reducer.reduce(
        ChatUiStateReducer.ReduceParams(
            settings = SettingsData(),
            inputText = "",
            selectedMode = ChatModeUi.COUNCIL,
            selectedImageUris = emptyList(),
            selectedFileName = null,
            speechState = SpeechState.Idle,
            attachmentPolicy = PhotoAttachmentPolicy(isEnabled = false, maxItems = 0, disabledReason = null),
            isGlobalInferenceBlocked = false,
            dbMessages = dbMessages,
            activeTurnKey = turnKey,
            activeTurnSnapshot = activeTurnSnapshot,
            hasTtsProviderAssigned = false,
            isPlayingTts = false,
            studioMediaMap = emptyMap(),
            shareState = ShareState.Idle,
            isReadOnly = false,
            sharedMessages = emptyList(),
            artifactExportSheet = com.browntowndev.enclave.feature.chat.ArtifactExportSheetState.Hidden,
            chatId = chatId,
            modelDisplayNames = emptyMap(),
        ),
    )
}
