package com.browntowndev.enclave.core.infrastructure.data.repository

import androidx.test.core.app.ApplicationProvider
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.core.infrastructure.data.local.EnclaveDatabase
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.messageDao
import com.browntowndev.enclave.core.testing.FakeActiveChatTurnSnapshotPort
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MAX_TOOL_CALL_JSON_CHARS
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.domain.model.inference.ModelType
import app.cash.turbine.test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * ENC-1196: Room round-trip, re-persist parity, and restore normalization
 * for TOOL_CALLS transcript segments, over a real in-memory database.
 * Framework-driver keeper: persist uses manual withTransaction plus the
 * DAO @Transaction on replaceSegmentsForMessage (ENC-460).
 */
@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class ChatRepositoryImplToolCallPersistenceTest {
    private lateinit var database: EnclaveDatabase
    private lateinit var repository: ChatRepositoryImpl
    private lateinit var snapshotPort: FakeActiveChatTurnSnapshotPort

    private val chatId = ChatId("chat-1196")
    private val assistantId = MessageId("assistant-1196")
    private val turnKey = ActiveChatTurnKey(chatId, assistantId)

    @BeforeEach
    fun setup() =
        runTest {
            database =
                createFrameworkInMemoryEnclaveDatabase(
                    ApplicationProvider.getApplicationContext(),
                )
            snapshotPort = FakeActiveChatTurnSnapshotPort()
            repository =
                database.chatRepositoryImpl(
                    syncTrigger = RecordingCloudSyncTrigger(),
                    transactionProvider = RoomTransactionProvider(database),
                    activeChatTurnSnapshotPort = snapshotPort,
                )
            database.seedChat(chatId)
            database.messageDao().upsert(
                MessageEntity(
                    id = assistantId,
                    chatId = chatId,
                    role = Role.ASSISTANT,
                    messageState = MessageState.PROCESSING,
                    content = "",
                    createdAt = 1000L,
                ),
            )
        }

    @AfterEach
    fun tearDown() {
        database.close()
    }

    private suspend fun persist(
        segments: List<MessageTranscriptSegment>,
        messageId: MessageId = assistantId,
    ) {
        repository.persistTurnMessages(
            listOf(
                MessageSnapshot(
                    messageId = messageId,
                    modelType = ModelType.DEFAULT,
                    content = "answer",
                    thinkingRaw = "",
                    isComplete = true,
                    transcriptSegments = segments,
                ),
            ),
        )
    }

    private suspend fun readSegments(): List<MessageTranscriptSegment> =
        repository.getMessagesForChat(chatId).first().single { it.id == assistantId }.transcriptSegments

    private fun terminalRecord(
        callId: String,
        status: ToolCallStatus,
    ): ToolCallRecord =
        ToolCallRecord(
            callId = callId,
            toolName = "web_search",
            status = status,
            startedAtMs = 100L,
            durationMs = 42L,
            argumentsJson = """{"query":"cats"}""",
            summary = "summary-$callId",
            detailJson = """{"detail":"$callId"}""",
            resultJson = """{"result":"$callId"}""",
            failureMessage = if (status == ToolCallStatus.COMPLETED) null else "failure-$callId",
        )

    @Test
    fun `interleaved transcript with all terminal statuses round trips field identical`() =
        runTest {
            val atCapArgs = "a".repeat(MAX_TOOL_CALL_JSON_CHARS)
            val atCapResult = "r".repeat(MAX_TOOL_CALL_JSON_CHARS)
            val segments =
                listOf(
                    MessageTranscriptSegment.Thinking(
                        ordinal = 0,
                        text = "pondering",
                        thinkingDurationSeconds = 7L,
                        thinkingStartTime = 100L,
                        thinkingEndTime = 7100L,
                    ),
                    MessageTranscriptSegment.ToolCalls(
                        ordinal = 1,
                        calls =
                            listOf(
                                terminalRecord("c-completed", ToolCallStatus.COMPLETED),
                                terminalRecord("c-failed", ToolCallStatus.FAILED)
                                    .copy(argumentsJson = atCapArgs, argumentsTruncated = true),
                                terminalRecord("c-cancelled", ToolCallStatus.CANCELLED),
                                terminalRecord("c-interrupted", ToolCallStatus.INTERRUPTED)
                                    .copy(resultJson = atCapResult, resultTruncated = true),
                            ),
                    ),
                    MessageTranscriptSegment.AssistantText(ordinal = 2, text = "visible answer"),
                    MessageTranscriptSegment.ToolCalls(
                        ordinal = 3,
                        calls = listOf(ToolCallRecord(callId = "c-late", toolName = "web_fetch", status = ToolCallStatus.COMPLETED)),
                    ),
                )

            persist(segments)

            val read = readSegments()
            assertEquals(segments, read)
            val wave = read.filterIsInstance<MessageTranscriptSegment.ToolCalls>().first()
            assertTrue(wave.calls.all { it.argumentsJson.length <= MAX_TOOL_CALL_JSON_CHARS })
            assertTrue(wave.calls.all { (it.resultJson?.length ?: 0) <= MAX_TOOL_CALL_JSON_CHARS })
        }

    @Test
    fun `re-persist replaces tool call segments with no duplicates`() =
        runTest {
            val first =
                listOf(
                    MessageTranscriptSegment.Thinking(ordinal = 0, text = "first thought"),
                    MessageTranscriptSegment.ToolCalls(
                        ordinal = 1,
                        calls = listOf(terminalRecord("c-old", ToolCallStatus.COMPLETED)),
                    ),
                    MessageTranscriptSegment.AssistantText(ordinal = 2, text = "first answer"),
                )
            val second =
                listOf(
                    MessageTranscriptSegment.Thinking(ordinal = 0, text = "second thought"),
                    MessageTranscriptSegment.ToolCalls(
                        ordinal = 1,
                        calls = listOf(terminalRecord("c-new", ToolCallStatus.FAILED)),
                    ),
                    MessageTranscriptSegment.AssistantText(ordinal = 2, text = "second answer"),
                )

            persist(first)
            persist(second)

            assertEquals(second, readSegments())
            val activeRows = database.messageTranscriptSegmentDao().observeSegmentsForChat(chatId).first()
            assertEquals(second.size, activeRows.size)
            assertTrue(activeRows.all { it.pendingSync == 1 && !it.deleted })
        }

    private fun runningSegments(): List<MessageTranscriptSegment> =
        listOf(
            MessageTranscriptSegment.ToolCalls(
                ordinal = 0,
                calls =
                    listOf(
                        ToolCallRecord(
                            callId = "c-running",
                            toolName = "web_search",
                            status = ToolCallStatus.RUNNING,
                            startedAtMs = 500L,
                            argumentsJson = """{"query":"cats"}""",
                        ),
                        terminalRecord("c-done", ToolCallStatus.COMPLETED),
                    ),
            ),
        )

    @Test
    fun `stored running record surfaces interrupted without a live snapshot`() =
        runTest {
            persist(runningSegments())

            val read = readSegments()
            val wave = read.filterIsInstance<MessageTranscriptSegment.ToolCalls>().single()
            assertEquals(ToolCallStatus.INTERRUPTED, wave.calls[0].status)
            assertEquals(500L, wave.calls[0].startedAtMs)
            assertEquals("""{"query":"cats"}""", wave.calls[0].argumentsJson)
            assertEquals(ToolCallStatus.COMPLETED, wave.calls[1].status)
        }

    @Test
    fun `stored running record stays running with a live snapshot and normalizes after it`() =
        runTest {
            persist(runningSegments())
            snapshotPort.publish(
                turnKey,
                AccumulatedMessages(
                    mapOf(
                        assistantId to
                            MessageSnapshot(
                                messageId = assistantId,
                                modelType = ModelType.DEFAULT,
                                content = "",
                                thinkingRaw = "",
                            ),
                    ),
                ),
            )

            val liveWave =
                readSegments().filterIsInstance<MessageTranscriptSegment.ToolCalls>().single()
            assertEquals(ToolCallStatus.RUNNING, liveWave.calls[0].status)

            snapshotPort.clear(turnKey)
            val restoredWave =
                readSegments().filterIsInstance<MessageTranscriptSegment.ToolCalls>().single()
            assertEquals(ToolCallStatus.INTERRUPTED, restoredWave.calls[0].status)
        }

    private fun liveSnapshot(messageId: MessageId): MessageSnapshot =
        MessageSnapshot(
            messageId = messageId,
            modelType = ModelType.DEFAULT,
            content = "",
            thinkingRaw = "",
        )

    private fun runningStatusOf(segments: List<MessageTranscriptSegment>): ToolCallStatus =
        segments.filterIsInstance<MessageTranscriptSegment.ToolCalls>().single().calls[0].status

    @Test
    fun `running status flips on one collection when the snapshot clears without a room write`() =
        runTest {
            persist(runningSegments())
            snapshotPort.publish(turnKey, AccumulatedMessages(mapOf(assistantId to liveSnapshot(assistantId))))

            repository.getMessagesForChat(chatId).test {
                val liveRead = awaitItem().single { it.id == assistantId }.transcriptSegments
                assertEquals(ToolCallStatus.RUNNING, runningStatusOf(liveRead))

                snapshotPort.clear(turnKey)

                val restoredRead = awaitItem().single { it.id == assistantId }.transcriptSegments
                assertEquals(ToolCallStatus.INTERRUPTED, runningStatusOf(restoredRead))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `running record on a non-primary council seat stays running under the primary key`() =
        runTest {
            val seatId = MessageId("seat-1196")
            database.messageDao().upsert(
                MessageEntity(
                    id = seatId,
                    chatId = chatId,
                    role = Role.ASSISTANT,
                    messageState = MessageState.PROCESSING,
                    content = "",
                    createdAt = 2000L,
                ),
            )
            persist(runningSegments(), messageId = seatId)
            snapshotPort.publish(
                turnKey,
                AccumulatedMessages(
                    mapOf(
                        assistantId to liveSnapshot(assistantId),
                        seatId to liveSnapshot(seatId),
                    ),
                ),
            )

            val liveSeat =
                repository.getMessagesForChat(chatId).first().single { it.id == seatId }.transcriptSegments
            assertEquals(ToolCallStatus.RUNNING, runningStatusOf(liveSeat))

            snapshotPort.clear(turnKey)
            val restoredSeat =
                repository.getMessagesForChat(chatId).first().single { it.id == seatId }.transcriptSegments
            assertEquals(ToolCallStatus.INTERRUPTED, runningStatusOf(restoredSeat))
        }

    @Test
    fun `running record stays running when the live snapshot lookup fails`() =
        runTest {
            persist(runningSegments())
            snapshotPort.observeFlowOverride = flow { throw IllegalStateException("boom") }

            assertEquals(ToolCallStatus.RUNNING, runningStatusOf(readSegments()))
        }
}
