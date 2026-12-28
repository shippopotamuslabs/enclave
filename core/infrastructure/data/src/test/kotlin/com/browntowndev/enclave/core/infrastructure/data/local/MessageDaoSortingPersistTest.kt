package com.browntowndev.enclave.core.infrastructure.data.local

import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessagePersistPayload
import com.browntowndev.enclave.core.infrastructure.data.local.dao.message.MessageWithFiles
import com.browntowndev.enclave.core.infrastructure.data.repository.createFrameworkInMemoryEnclaveDatabase
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension
import java.util.Date

/**
 * ENC-460 keeper: split from [MessageDaoSortingTest].
 * `persistAllMessageData` uses manual `RoomDatabase.withTransaction`,
 * whose Android implementation goes through `getOpenHelper()` and ignores
 * the SQLiteDriver (Room 2.8.4/2.8.5) — so this stays on Robolectric with
 * the framework driver until Room fixes the driver branch.
 */
@ExtendWith(RobolectricExtension::class)
@OptIn(ExperimentalCoroutinesApi::class)
@Tag("slow")
class MessageDaoSortingPersistTest {
    private lateinit var database: EnclaveDatabase
    private lateinit var dao: MessageDao

    @BeforeEach
    fun setup() {
        database =
            createFrameworkInMemoryEnclaveDatabase(
                ApplicationProvider.getApplicationContext(),
            )
        dao = database.messageDao()
    }

    @AfterEach
    fun tearDown() {
        database.close()
    }

    @Test
    fun `persistAllMessageData emits completed content and state atomically`() =
        runTest {
            val chatId = ChatId("chat-atomic")
            val assistantMessageId = MessageId("assistant")

            database.chatDao().upsert(
                ChatEntity(
                    id = chatId,
                    name = "Test Chat",
                    created = Date(),
                    lastModified = Date(),
                    pinned = false,
                ),
            )
            dao.upsert(
                MessageEntity(
                    id = assistantMessageId,
                    chatId = chatId,
                    role = Role.ASSISTANT,
                    messageState = MessageState.GENERATING,
                    content = "partial",
                    createdAt = null,
                ),
            )

            val emissions = mutableListOf<List<MessageWithFiles>>()
            val firstEmissionReceived = CompletableDeferred<Unit>()
            val collectJob =
                launch {
                    dao
                        .getMessagesByChatIdFlow(chatId)
                        .take(2)
                        .collect {
                            emissions += it
                            firstEmissionReceived.complete(Unit)
                        }
                }

            // Room runs the flow query on its own executor, off the test
            // scheduler, so runCurrent() cannot prove the first emission
            // landed. Wait for the collector itself: if persist lands first,
            // the only emission carries the final state and take(2) hangs.
            firstEmissionReceived.await()
            dao.persistAllMessageData(
                MessagePersistPayload(
                    messageId = assistantMessageId,
                    modelType = ModelType.DEFAULT,
                    thinkingStartTime = 0L,
                    thinkingEndTime = 0L,
                    thinkingDuration = null,
                    thinkingRaw = null,
                    content = "final answer",
                    messageState = MessageState.COMPLETE,
                    pipelineStep = null,
                ),
            )
            collectJob.join()

            val finalMessage = emissions.last().single { it.message.id == assistantMessageId }.message
            assertEquals("final answer", finalMessage.content)
            assertEquals(MessageState.COMPLETE, finalMessage.messageState)
            assertTrue(finalMessage.createdAt != null && finalMessage.createdAt > 0L)
            assertTrue(
                emissions.none { emission ->
                    val message = emission.single { it.message.id == assistantMessageId }.message
                    val finalContentWithoutCompleteState =
                        message.content == "final answer" && message.messageState != MessageState.COMPLETE
                    val completeStateWithoutFinalContent =
                        message.messageState == MessageState.COMPLETE && message.content != "final answer"
                    finalContentWithoutCompleteState || completeStateWithoutFinalContent
                },
            )
        }
}
