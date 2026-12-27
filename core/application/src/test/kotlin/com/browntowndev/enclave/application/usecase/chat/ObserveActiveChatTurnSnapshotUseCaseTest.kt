package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ObserveActiveChatTurnSnapshotUseCaseTest {
    private val chatId = ChatId("chat")
    private val primaryId = MessageId("assistant-primary")
    private val seatId = MessageId("assistant-seat")

    // ENC-1194 chomp: council seats share the primary key, so observing
    // by the seat key must still find the snapshot published under the
    // primary key.
    @Test
    fun `observing a council seat key yields the snapshot published under the primary key`() =
        runTest {
            val port = FakeActiveChatTurnSnapshotPort()
            val seatSnapshot =
                AccumulatedMessages(
                    messages =
                        mapOf(
                            seatId to
                                MessageSnapshot(
                                    messageId = seatId,
                                    modelType = ModelType.DRAFT_TWO,
                                    content = "seat streaming",
                                    thinkingRaw = "",
                                    messageState = MessageState.GENERATING,
                                ),
                        ),
                )
            port.publish(ActiveChatTurnKey(chatId, primaryId), seatSnapshot)
            val useCase = ObserveActiveChatTurnSnapshotUseCase(port)

            val observed = useCase(ActiveChatTurnKey(chatId, seatId)).first()

            assertEquals(seatSnapshot, observed)
        }

    @Test
    fun `clearForMessage clears the entry holding the message under the primary key`() =
        runTest {
            val port = FakeActiveChatTurnSnapshotPort()
            val primaryKey = ActiveChatTurnKey(chatId, primaryId)
            port.publish(
                primaryKey,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            seatId to
                                MessageSnapshot(
                                    messageId = seatId,
                                    modelType = ModelType.DRAFT_TWO,
                                    content = "seat streaming",
                                    thinkingRaw = "",
                                    messageState = MessageState.GENERATING,
                                ),
                        ),
                ),
            )
            val clearUseCase = ClearActiveChatTurnSnapshotUseCase(port)

            clearUseCase.clearForMessage(ActiveChatTurnKey(chatId, seatId))

            assertEquals(listOf(primaryKey), port.clearedKeys)
            assertEquals(null, port.getSnapshot(primaryKey))
        }
}
