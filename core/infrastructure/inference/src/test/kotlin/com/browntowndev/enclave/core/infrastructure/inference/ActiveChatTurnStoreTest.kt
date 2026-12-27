package com.browntowndev.enclave.core.infrastructure.inference


import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.WebSearchSource
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ActiveChatTurnStoreTest {
    private val key =
        ActiveChatTurnKey(
            chatId = ChatId("chat"),
            assistantMessageId = MessageId("assistant"),
        )

    @Test
    fun `publish then observe replays latest snapshot to late observer`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val snapshot = accumulated("streaming answer")

            store.publish(key, snapshot)

            assertEquals(snapshot, store.observe(key).first())
        }

    @Test
    fun `publish replaces current snapshot without content heuristics`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())

            store.publish(key, accumulated("longer answer"))
            store.publish(key, accumulated("short"))

            assertEquals(
                "short",
                store
                    .snapshotValue(key)
                    ?.messages
                    ?.get(MessageId("assistant"))
                    ?.content,
            )
        }

    @Test
    fun `terminal publish replaces current snapshot without hybridizing content and state`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())

            store.publish(key, accumulated("longer partial answer", MessageState.GENERATING))
            store.publish(key, accumulated("short", MessageState.COMPLETE))

            val snapshot = store.snapshotValue(key)?.messages?.get(MessageId("assistant"))

            assertEquals("short", snapshot?.content)
            assertEquals(MessageState.COMPLETE, snapshot?.messageState)
        }

    @Test
    fun `richer snapshot after premature complete replaces truncated complete content`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())

            store.publish(key, accumulated("want de", MessageState.GENERATING))
            store.publish(key, accumulated("want de", MessageState.COMPLETE))
            store.publish(key, accumulated("want deets on grok-3 benchmarks", MessageState.COMPLETE))

            val snapshot = store.snapshotValue(key)?.messages?.get(MessageId("assistant"))

            assertEquals("want deets on grok-3 benchmarks", snapshot?.content)
            assertEquals(MessageState.COMPLETE, snapshot?.messageState)
        }

    @Test
    fun `same length non-prefix snapshot replaces current snapshot`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())

            store.publish(key, accumulated("abcde"))
            store.publish(key, accumulated("vwxyz"))

            assertEquals(
                "vwxyz",
                store
                    .snapshotValue(key)
                    ?.messages
                    ?.get(MessageId("assistant"))
                    ?.content,
            )
        }

    @Test
    fun `equal length snapshot with additional source metadata is accepted`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val source =
                WebSearchSource(
                    messageId = MessageId("assistant"),
                    title = "Source",
                    url = "https://example.com",
                    content = "content",
                )

            store.publish(key, accumulated("answer"))
            store.publish(key, accumulated("answer", sources = listOf(source)))

            assertEquals(
                listOf(source),
                store
                    .snapshotValue(key)
                    ?.messages
                    ?.get(MessageId("assistant"))
                    ?.webSearchSources,
            )
        }

    @Test
    fun `markWebSearchSourcesExtracted updates active snapshot explicitly`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val source =
                WebSearchSource(
                    messageId = MessageId("assistant"),
                    title = "Source",
                    url = "https://example.com",
                    content = "content",
                )

            store.publish(key, accumulated("answer", sources = listOf(source)))
            store.markWebSearchSourcesExtracted(key, listOf("https://example.com"))

            val updatedSource =
                store
                    .snapshotValue(key)
                    ?.messages
                    ?.get(MessageId("assistant"))
                    ?.webSearchSources
                    ?.single()
            assertEquals(
                "answer",
                store
                    .snapshotValue(key)
                    ?.messages
                    ?.get(MessageId("assistant"))
                    ?.content,
            )
            assertEquals(true, updatedSource?.extracted)
        }

    @Test
    fun `clear emits null and removes snapshot`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val observed = mutableListOf<AccumulatedMessages?>()
            val collectJob =
                launch {
                    store.observe(key).collect { snapshot -> observed.add(snapshot) }
                }

            store.publish(key, accumulated("answer"))
            runCurrent()
            store.clear(key)
            runCurrent()

            assertEquals(null, observed.last())
            assertNull(store.snapshotValue(key))
            collectJob.cancel()
        }

    // E18 (ENC-1194 slice D): late publishes and attaches for a terminal
    // key are dropped and logged; the terminal snapshot stands.
    @Test
    fun `late publish for terminal key is dropped and logged`() =
        runTest {
            val logging = FakeLoggingPort()
            val store = ActiveChatTurnStore(logging)
            store.publish(key, accumulated("final", state = MessageState.COMPLETE))

            store.publish(key, accumulated("late", state = MessageState.GENERATING))

            val message = store.snapshotValue(key)?.messages?.get(key.assistantMessageId)
            assertEquals("final", message?.content)
            assertEquals(MessageState.COMPLETE, message?.messageState)
            assertEquals(1, logging.warningCalls.count { it.second.contains("publish") })
        }

    @Test
    fun `attach for terminal key is dropped and logged`() =
        runTest {
            val logging = FakeLoggingPort()
            val store = ActiveChatTurnStore(logging)
            store.publish(key, accumulated("final", state = MessageState.COMPLETE))

            store.attachArtifact(key, key.assistantMessageId, artifact("late"))
            store.attachMedia(
                key = key,
                assistantMessageId = key.assistantMessageId,
                mediaUris = listOf("content://late"),
                mediaIds = listOf("media-late"),
                mediaTypes = listOf("image"),
                prompts = listOf("late"),
            )

            val message = store.snapshotValue(key)?.messages?.get(key.assistantMessageId)
            assertEquals("final", message?.content)
            assertEquals(0, message?.artifacts?.size)
            assertEquals(0, message?.generatedMediaUris?.size)
            assertEquals(2, logging.warningCalls.size)
        }

    // Slice G chomp: FAILED/CANCELLED are terminal too — a late live
    // publish must not regress them, and attaches must drop.
    @Test
    fun `late publish for failed key is dropped and logged`() =
        runTest {
            val logging = FakeLoggingPort()
            val store = ActiveChatTurnStore(logging)
            store.publish(key, accumulated("partial", state = MessageState.FAILED))

            store.publish(key, accumulated("late", state = MessageState.GENERATING))

            val message = store.snapshotValue(key)?.messages?.get(key.assistantMessageId)
            assertEquals("partial", message?.content)
            assertEquals(MessageState.FAILED, message?.messageState)
            assertEquals(1, logging.warningCalls.count { it.second.contains("publish") })
        }

    @Test
    fun `late publish for cancelled key is dropped and logged`() =
        runTest {
            val logging = FakeLoggingPort()
            val store = ActiveChatTurnStore(logging)
            store.publish(key, accumulated("cancelled", state = MessageState.CANCELLED))

            store.publish(key, accumulated("late", state = MessageState.GENERATING))

            val message = store.snapshotValue(key)?.messages?.get(key.assistantMessageId)
            assertEquals("cancelled", message?.content)
            assertEquals(MessageState.CANCELLED, message?.messageState)
            assertEquals(1, logging.warningCalls.count { it.second.contains("publish") })
        }

    @Test
    fun `attach for failed key is dropped and logged`() =
        runTest {
            val logging = FakeLoggingPort()
            val store = ActiveChatTurnStore(logging)
            store.publish(key, accumulated("partial", state = MessageState.FAILED))

            store.attachArtifact(key, key.assistantMessageId, artifact("late"))
            store.attachMedia(
                key = key,
                assistantMessageId = key.assistantMessageId,
                mediaUris = listOf("content://late"),
                mediaIds = listOf("media-late"),
                mediaTypes = listOf("image"),
                prompts = listOf("late"),
            )

            val message = store.snapshotValue(key)?.messages?.get(key.assistantMessageId)
            assertEquals("partial", message?.content)
            assertEquals(0, message?.artifacts?.size)
            assertEquals(0, message?.generatedMediaUris?.size)
            assertEquals(2, logging.warningCalls.size)
        }

    // ENC-1194 chomp: a collector started before retire must re-resolve
    // to the recreated entry and see the terminal publish, not suspend
    // forever on the detached entry flow.
    @Test
    fun `observe survives retire and sees republish on recreated entry`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val observed = mutableListOf<AccumulatedMessages?>()
            val collectJob =
                launch {
                    store.observe(key).collect { snapshot -> observed.add(snapshot) }
                }
            runCurrent()

            store.publish(key, accumulated("streaming", state = MessageState.GENERATING))
            runCurrent()
            store.clear(key)
            runCurrent()
            store.publish(key, accumulated("final", state = MessageState.COMPLETE))
            runCurrent()

            val lastMessage = observed.lastOrNull()?.messages?.get(key.assistantMessageId)
            assertEquals("final", lastMessage?.content)
            assertEquals(MessageState.COMPLETE, lastMessage?.messageState)
            collectJob.cancel()
        }

    // ENC-1194 chomp: retire-on-sight between the terminal publish and
    // the watcher processing it must not strand the watcher on
    // flowOf(null); the terminal snapshot stays replayable.
    @Test
    fun `background watcher resolves terminal snapshot even when retire races its emission`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val watcher =
                async {
                    store.observe(key).firstOrNull { snapshot ->
                        snapshot?.messages?.values?.any {
                            it.messageState == MessageState.COMPLETE
                        } == true
                    }
                }
            runCurrent()

            store.publish(key, accumulated("streaming", state = MessageState.GENERATING))
            runCurrent()
            store.publish(key, accumulated("final", state = MessageState.COMPLETE))
            // Retire before the watcher processes the terminal emission.
            store.clear(key)

            val terminal = watcher.await()
            assertEquals(
                MessageState.COMPLETE,
                terminal?.messages?.get(key.assistantMessageId)?.messageState,
            )
            assertEquals(
                "final",
                terminal?.messages?.get(key.assistantMessageId)?.content,
            )
        }

    // ENC-1194 chomp: a council seat's snapshot lives under the primary
    // key; clearing by the seat message must retire the holder entry.
    @Test
    fun `clearForMessage retires the entry holding the message under another key`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val seatId = MessageId("assistant-seat")
            val seatSnapshot =
                AccumulatedMessages(
                    messages =
                        mapOf(
                            seatId to
                                MessageSnapshot(
                                    messageId = seatId,
                                    modelType = ModelType.DEFAULT,
                                    content = "seat streaming",
                                    thinkingRaw = "",
                                    messageState = MessageState.GENERATING,
                                ),
                        ),
                )
            store.publish(key, seatSnapshot)

            store.clearForMessage(key.chatId, seatId)

            assertNull(store.snapshotValue(key))
            assertNull(store.observeForMessage(key.chatId, seatId).first())
        }

    @Test
    fun `attachArtifact appends multiple artifacts for same message`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val artifact1 = artifact("title 1")
            val artifact2 = artifact("title 2")

            // Must publish before attaching to ensure a snapshot exists
            store.publish(key, accumulated("initial content"))
            store.attachArtifact(key, key.assistantMessageId, artifact1)
            store.attachArtifact(key, key.assistantMessageId, artifact2)

            val artifacts =
                store
                    .snapshotValue(key)
                    ?.messages
                    ?.get(key.assistantMessageId)
                    ?.artifacts ?: emptyList()

            assertEquals(2, artifacts.size)
            assertEquals("title 1", artifacts[0].title)
            assertEquals("title 2", artifacts[1].title)
        }

    @Test
    fun `attachArtifact before first publish is replaced by publish`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val artifact = artifact("prepublish artifact")

            store.attachArtifact(key, key.assistantMessageId, artifact)
            store.publish(key, accumulated("streamed answer"))

            val message = store.snapshotValue(key)?.messages?.get(key.assistantMessageId)

            assertEquals("streamed answer", message?.content)
            assertEquals(emptyList<com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest>(), message?.artifacts)
        }

    @Test
    fun `attachMedia before first publish is replaced by publish`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())

            store.attachMedia(
                key = key,
                assistantMessageId = key.assistantMessageId,
                mediaUris = listOf("content://media/1"),
                mediaIds = listOf("media-1"),
                mediaTypes = listOf("image"),
                prompts = listOf("draw it"),
            )
            store.publish(key, accumulated("streamed answer"))

            val message = store.snapshotValue(key)?.messages?.get(key.assistantMessageId)

            assertEquals("streamed answer", message?.content)
            assertEquals(emptyList<String>(), message?.generatedMediaUris)
            assertEquals(emptyList<String>(), message?.generatedMediaAssetIds)
        }

    // ENC-1214 chomp: attachMedia still dedups through the retained
    // generatedMediums()/mergeDistinct() helpers, so their edge cases
    // keep direct coverage here after the publish-merge tests retired.
    @Test
    fun `attachMedia dedups overlapping uris keeping first seen order and fields`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            store.publish(
                key,
                accumulated(
                    "A",
                    mediaUris = listOf("u1", "u2"),
                    mediaIds = listOf("a1", "a2"),
                    mediaTypes = listOf("image", "audio"),
                    prompts = listOf("p1", "p2"),
                ),
            )

            store.attachMedia(
                key = key,
                assistantMessageId = key.assistantMessageId,
                mediaUris = listOf("u2", "u3"),
                mediaIds = listOf("aX", "a3"),
                mediaTypes = listOf("video", "video"),
                prompts = listOf("pX", "p3"),
            )

            val message = mediaMessage(store)
            assertEquals(listOf("u1", "u2", "u3"), message.generatedMediaUris)
            assertEquals(listOf("a1", "a2", "a3"), message.generatedMediaAssetIds)
            assertEquals(listOf("image", "audio", "video"), message.generatedMediaTypes)
            assertEquals(listOf("p1", "p2", "p3"), message.generatedMediaPrompts)
        }

    @Test
    fun `attachMedia keeps media lists aligned when types repeat across uris`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            store.publish(
                key,
                accumulated(
                    "A",
                    mediaUris = listOf("u1", "u2"),
                    mediaIds = listOf("a1", "a2"),
                    mediaTypes = listOf("image", "image"),
                    prompts = listOf("p1", "p2"),
                ),
            )

            store.attachMedia(
                key = key,
                assistantMessageId = key.assistantMessageId,
                mediaUris = listOf("u2", "u3"),
                mediaIds = listOf("a2", "a3"),
                mediaTypes = listOf("image", "video"),
                prompts = listOf("p2", "p3"),
            )

            val message = mediaMessage(store)
            assertEquals(listOf("u1", "u2", "u3"), message.generatedMediaUris)
            assertEquals(listOf("a1", "a2", "a3"), message.generatedMediaAssetIds)
            assertEquals(listOf("image", "image", "video"), message.generatedMediaTypes)
            assertEquals(listOf("p1", "p2", "p3"), message.generatedMediaPrompts)
        }

    @Test
    fun `attachMedia removes duplicates within incoming uris`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            store.publish(key, accumulated("A", mediaUris = listOf("u1")))

            store.attachMedia(
                key = key,
                assistantMessageId = key.assistantMessageId,
                mediaUris = listOf("u2", "u2"),
                mediaIds = emptyList(),
                mediaTypes = emptyList(),
                prompts = emptyList(),
            )

            assertEquals(listOf("u1", "u2"), mediaMessage(store).generatedMediaUris)
        }

    @Test
    fun `attachMedia removes duplicates within existing uris`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            store.publish(key, accumulated("A", mediaUris = listOf("u1", "u1")))

            store.attachMedia(
                key = key,
                assistantMessageId = key.assistantMessageId,
                mediaUris = listOf("u2"),
                mediaIds = emptyList(),
                mediaTypes = emptyList(),
                prompts = emptyList(),
            )

            assertEquals(listOf("u1", "u2"), mediaMessage(store).generatedMediaUris)
        }

    @Test
    fun `attachMedia with empty incoming keeps existing media`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            store.publish(key, accumulated("A", mediaUris = listOf("content://media/1")))

            store.attachMedia(
                key = key,
                assistantMessageId = key.assistantMessageId,
                mediaUris = emptyList(),
                mediaIds = emptyList(),
                mediaTypes = emptyList(),
                prompts = emptyList(),
            )

            assertEquals(listOf("content://media/1"), mediaMessage(store).generatedMediaUris)
        }

    @Test
    fun `attachMedia to message without media takes incoming values`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            store.publish(key, accumulated("A"))

            store.attachMedia(
                key = key,
                assistantMessageId = key.assistantMessageId,
                mediaUris = listOf("u1", "u2"),
                mediaIds = listOf("a1", "a2"),
                mediaTypes = listOf("image", "video"),
                prompts = listOf("p1", "p2"),
            )

            val message = mediaMessage(store)
            assertEquals(listOf("u1", "u2"), message.generatedMediaUris)
            assertEquals(listOf("a1", "a2"), message.generatedMediaAssetIds)
            assertEquals(listOf("image", "video"), message.generatedMediaTypes)
            assertEquals(listOf("p1", "p2"), message.generatedMediaPrompts)
        }

    private fun mediaMessage(store: ActiveChatTurnStore): MessageSnapshot =
        checkNotNull(store.snapshotValue(key)?.messages?.get(key.assistantMessageId))

    @Test
    fun `publish replaces snapshot including attached artifacts`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val artifact = artifact("persisted artifact")

            // Publish first to establish the snapshot
            store.publish(key, accumulated("initial text"))
            // Attach artifact
            store.attachArtifact(key, key.assistantMessageId, artifact)

            // Publish a new snapshot (e.g. streaming text update)
            val newSnapshot = accumulated("updated text")
            store.publish(key, newSnapshot)

            val message = store.snapshotValue(key)?.messages?.get(key.assistantMessageId)

            assertEquals("updated text", message?.content)
            assertEquals(0, message?.artifacts?.size)
        }

    @Test
    fun `clear removes all artifacts along with snapshot`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            store.publish(key, accumulated("to be cleared"))
            store.attachArtifact(key, key.assistantMessageId, artifact("to be cleared"))

            store.clear(key)

            assertNull(store.snapshotValue(key))
        }

    private fun artifact(title: String): com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest =
        com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest(
            artifactId = "artifact-$title",
            title = title,
            targetFormat = com.browntowndev.enclave.domain.model.artifact.MimeType.PDF,
            content = "Stub content for $title",
        )

    private fun accumulated(
        content: String,
        state: MessageState = MessageState.GENERATING,
        sources: List<WebSearchSource> = emptyList(),
        mediaUris: List<String> = emptyList(),
        mediaIds: List<String> = emptyList(),
        mediaTypes: List<String> = emptyList(),
        prompts: List<String> = emptyList(),
    ): AccumulatedMessages =
        AccumulatedMessages(
            messages =
                mapOf(
                    MessageId("assistant") to
                        MessageSnapshot(
                            messageId = MessageId("assistant"),
                            modelType = ModelType.DEFAULT,
                            content = content,
                            thinkingRaw = "",
                            messageState = state,
                            webSearchSources = sources,
                            generatedMediaUris = mediaUris,
                            generatedMediaAssetIds = mediaIds,
                            generatedMediaTypes = mediaTypes,
                            generatedMediaPrompts = prompts,
                        ),
                ),
        )
}
