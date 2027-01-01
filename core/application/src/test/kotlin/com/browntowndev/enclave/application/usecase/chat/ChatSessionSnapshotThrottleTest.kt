package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.isTerminalSnapshot
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatSessionSnapshotThrottleTest {
    private val messageId = MessageId("assistant-1")

    private fun snapshot(
        content: String,
        terminal: Boolean = false,
    ): AccumulatedMessages =
        AccumulatedMessages(
            messages =
                mapOf(
                    messageId to
                        MessageSnapshot(
                            messageId = messageId,
                            modelType = ModelType.MAIN,
                            content = content,
                            thinkingRaw = "",
                            isComplete = terminal,
                        ),
                ),
        )

    private fun contentsOf(snapshots: List<AccumulatedMessages?>): List<String> =
        snapshots.map { snapshot ->
            snapshot?.messages?.values?.firstOrNull()?.content ?: "<null>"
        }

    @Test
    fun `rapid non-terminal snapshots coalesce to the latest per window`() =
        runTest {
            val source = MutableSharedFlow<AccumulatedMessages?>(extraBufferCapacity = 16)
            val collected = mutableListOf<AccumulatedMessages?>()
            val job = launch { source.throttleNonTerminalSnapshotEmissions(windowMs = 50L).collect { collected.add(it) } }
            runCurrent()

            source.emit(snapshot("a"))
            runCurrent()
            source.emit(snapshot("b"))
            source.emit(snapshot("c"))
            runCurrent()

            assertEquals(listOf("a"), contentsOf(collected))

            advanceTimeBy(50L)
            runCurrent()

            assertEquals(listOf("a", "c"), contentsOf(collected))

            job.cancel()
        }

    @Test
    fun `terminal snapshot flushes immediately without waiting for the window`() =
        runTest {
            val source = MutableSharedFlow<AccumulatedMessages?>(extraBufferCapacity = 16)
            val collected = mutableListOf<AccumulatedMessages?>()
            val job = launch { source.throttleNonTerminalSnapshotEmissions(windowMs = 50L).collect { collected.add(it) } }
            runCurrent()

            source.emit(snapshot("a"))
            runCurrent()
            source.emit(snapshot("b"))
            runCurrent()
            source.emit(snapshot("done", terminal = true))
            runCurrent()

            assertEquals(listOf("a", "done"), contentsOf(collected))

            advanceTimeBy(100L)
            runCurrent()

            assertEquals(listOf("a", "done"), contentsOf(collected))

            job.cancel()
        }

    @Test
    fun `only fully terminal snapshots count as terminal`() {
        assertFalse(snapshot("live").isTerminalSnapshot())
        assertTrue(snapshot("done", terminal = true).isTerminalSnapshot())
        assertFalse(nullSnap().isTerminalSnapshot())
        assertFalse(AccumulatedMessages(emptyMap()).isTerminalSnapshot())
    }

    private fun nullSnap(): AccumulatedMessages? = null
}
