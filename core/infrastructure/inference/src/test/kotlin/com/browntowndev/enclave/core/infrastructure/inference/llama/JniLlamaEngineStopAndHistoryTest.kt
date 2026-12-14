package com.browntowndev.enclave.core.infrastructure.inference.llama

import com.browntowndev.enclave.core.testing.FakeLoggingPort

import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.GenerationEvent
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.LlamaModelConfig
import com.browntowndev.enclave.domain.model.inference.LlamaSamplingConfig
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.domain.model.chat.ChatMessage as DomainChatMessage

class JniLlamaEngineStopAndHistoryTest {
    /**
     * Recording subclass fake for the owned [JniLlamaEngine] (ENC-648): overrides the
     * internal native seams so no native library is touched, counts direct stop
     * signals, and completes (or optionally blocks) generations through the
     * supplied callback.
     */
    private class FakeJniLlamaEngine : JniLlamaEngine(loggingPort = FakeLoggingPort()) {
        val stopSignalCount = AtomicInteger(0)
        val clearKvCacheCount = AtomicInteger(0)
        val unloadModelCount = AtomicInteger(0)
        val startedLatch = CountDownLatch(1)
        val releaseLatch = CountDownLatch(1)

        @Volatile
        var blockUntilReleased: Boolean = false

        override fun stopNativeCompletion() {
            stopSignalCount.incrementAndGet()
        }

        override fun clearNativeKvCache() {
            clearKvCacheCount.incrementAndGet()
        }

        override fun unloadNativeModel() {
            unloadModelCount.incrementAndGet()
        }

        override fun getContextSizeForCompression(): Int = 0

        override fun getContextUsageForCompression(): Int = 0

        @Suppress("LongParameterList")
        override fun startCompletion(
            roles: Array<String>,
            contents: Array<String>,
            imagePaths: Array<String>,
            temperature: Float,
            topK: Int,
            topP: Float,
            minP: Float,
            maxTokens: Int,
            repeatPenalty: Float,
            penaltyFreq: Float,
            penaltyPresent: Float,
            reasoningBudget: Int,
            callback: NativeTokenCallback,
            continuation: Boolean,
            prevMessageCount: Int,
        ) {
            callback.onToken("hello")
            if (blockUntilReleased) {
                startedLatch.countDown()
                releaseLatch.await(10, TimeUnit.SECONDS)
            }
            callback.onComplete(3, 5, 0)
        }
    }

    private fun markLoaded(engine: FakeJniLlamaEngine) {
        engine.modelLifecycle.loaded.set(true)
        engine.modelLifecycle.currentConfig =
            LlamaModelConfig(
                modelPath = "test",
                systemPrompt = "test",
                sampling =
                    LlamaSamplingConfig(
                        contextWindow = 4096,
                        thinkingEnabled = true,
                        temperature = 0.7f,
                        topK = 40,
                        topP = 0.9f,
                        minP = 0.05f,
                        maxTokens = 100,
                        batchSize = 10,
                        gpuLayers = 0,
                        repeatPenalty = 1.0f,
                    ),
            )
    }

    @Test
    fun `stopGeneration when not generating is a no-op`() =
        runTest {
            val engine = FakeJniLlamaEngine()

            engine.stopGeneration()
            engine.stopGeneration()

            assertEquals(0, engine.stopSignalCount.get())
        }

    @Test
    fun `history snapshot is isolated from later appends`() =
        runTest {
            val engine = FakeJniLlamaEngine()
            markLoaded(engine)
            engine.startConversation("system")
            engine.appendMessage(DomainChatMessage(role = Role.USER, content = "one"))

            val snapshot = engine.historySnapshot()
            engine.appendMessage(DomainChatMessage(role = Role.USER, content = "two"))

            assertEquals(
                listOf(
                    ChatMessage(ChatRole.SYSTEM, "system"),
                    ChatMessage(ChatRole.USER, "one"),
                ),
                snapshot,
            )
            assertEquals(3, engine.historySnapshot().size)
        }

    @Test
    fun `concurrent appends are confined and none are lost`() =
        runTest {
            val engine = FakeJniLlamaEngine()
            markLoaded(engine)
            engine.startConversation("system")

            coroutineScope {
                (1..50).forEach { index ->
                    launch {
                        engine.appendMessage(
                            DomainChatMessage(role = Role.USER, content = "msg-$index"),
                        )
                    }
                }
            }

            val snapshot = engine.historySnapshot()
            assertEquals(51, snapshot.size)
            assertEquals(
                50,
                snapshot
                    .drop(1)
                    .map { it.content }
                    .toSet()
                    .size,
            )
        }

    @Test
    fun `resetConversation when idle clears history and KV cache without hanging`() =
        runTest {
            val engine = FakeJniLlamaEngine()
            markLoaded(engine)
            engine.startConversation("old system")
            engine.appendMessage(DomainChatMessage(role = Role.USER, content = "question"))

            engine.resetConversation("fresh system")

            assertEquals(
                listOf(ChatMessage(ChatRole.SYSTEM, "fresh system")),
                engine.historySnapshot(),
            )
            assertEquals(1, engine.clearKvCacheCount.get())
            assertEquals(0, engine.stopSignalCount.get())
        }

    @Test
    fun `unload when never loaded does not deadlock`() =
        runTest {
            val engine = FakeJniLlamaEngine()

            engine.unload()

            assertEquals(1, engine.unloadModelCount.get())
            assertEquals(1, engine.stopSignalCount.get())
            assertTrue(engine.historySnapshot().isEmpty())
            assertTrue(!engine.isLoaded())
        }

    @Test
    fun `generate appends assistant reply and clears generating for the next turn`() =
        runTest {
            val engine = FakeJniLlamaEngine()
            markLoaded(engine)
            engine.startConversation("system")
            engine.appendMessage(DomainChatMessage(role = Role.USER, content = "question"))

            val events = engine.generateWithOptions(GenerationOptions(reasoningBudget = 0)).toList()

            assertTrue(events.any { it is GenerationEvent.Completed && it.fullText == "hello" })
            assertEquals(ChatMessage(ChatRole.ASSISTANT, "hello"), engine.historySnapshot().last())

            val secondEvents =
                engine.generateWithOptions(GenerationOptions(reasoningBudget = 0)).toList()

            assertTrue(secondEvents.any { it is GenerationEvent.Completed })
        }

    @Test
    fun `stop signals directly and does not clear generating while native task is blocked`() =
        runBlocking {
            val engine = FakeJniLlamaEngine()
            markLoaded(engine)
            engine.startConversation("system")
            engine.appendMessage(DomainChatMessage(role = Role.USER, content = "question"))
            engine.blockUntilReleased = true

            val collecting =
                async(Dispatchers.IO) {
                    engine.generateWithOptions(GenerationOptions(reasoningBudget = 0)).toList()
                }
            try {
                val started =
                    withContext(Dispatchers.IO) { engine.startedLatch.await(5, TimeUnit.SECONDS) }
                assertTrue(started, "generation task should have started")

                engine.stopGeneration()

                // Direct signal: recorded before the blocked native task is released,
                // and generating stays set so a new generation is still rejected.
                assertEquals(1, engine.stopSignalCount.get())
                try {
                    engine.generateWithOptions(GenerationOptions(reasoningBudget = 0)).toList()
                    fail<Unit>("second generation must be rejected while the first is unwinding")
                } catch (expected: IllegalStateException) {
                    assertEquals("Generation already in progress", expected.message)
                }
            } finally {
                engine.releaseLatch.countDown()
            }

            val events = collecting.await()
            assertTrue(events.any { it is GenerationEvent.Completed && it.fullText == "hello" })
            assertEquals(ChatMessage(ChatRole.ASSISTANT, "hello"), engine.historySnapshot().last())

            engine.blockUntilReleased = false
            val secondEvents =
                engine.generateWithOptions(GenerationOptions(reasoningBudget = 0)).toList()
            assertTrue(secondEvents.any { it is GenerationEvent.Completed })
        }
}
