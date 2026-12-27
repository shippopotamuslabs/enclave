package com.browntowndev.enclave.core.infrastructure.inference


import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class ActiveChatTurnStorePublishTest {
    private val key =
        ActiveChatTurnKey(
            chatId = ChatId("chat"),
            assistantMessageId = MessageId("A"),
        )

    @Test
    fun `publish update for B replaces whole snapshot and drops A`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val messageA = snapshot(id = MessageId("A"), content = "A")
            val messageB = snapshot(id = MessageId("B"), content = "B")

            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("A") to messageA)))

            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("B") to messageB)))

            assertEquals(null, store.snapshotValue(key)?.messages?.get(MessageId("A")))
            assertSame(messageB, store.snapshotValue(key)?.messages?.get(MessageId("B")))
        }

    @Test
    fun `publish replaces terminal snapshot with the incoming whole value`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val existing =
                snapshot(
                    id = MessageId("A"),
                    content = "A",
                    isComplete = true,
                    messageState = MessageState.COMPLETE,
                    artifacts = listOf(artifact()),
                    generatedMediaUris = listOf("content://media/1"),
                    generatedMediaAssetIds = listOf("media-1"),
                    generatedMediaTypes = listOf("image"),
                    generatedMediaPrompts = listOf("draw it"),
                )
            val incoming =
                snapshot(
                    id = MessageId("A"),
                    content = "A",
                    isComplete = true,
                    messageState = MessageState.COMPLETE,
                )

            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("A") to existing)))
            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("A") to incoming)))

            assertSame(incoming, store.snapshotValue(key)?.messages?.get(MessageId("A")))
        }

    @Test
    fun `publish never regresses a terminal message while siblings stay live`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val terminalA =
                snapshot(
                    id = MessageId("A"),
                    content = "final A",
                    isComplete = true,
                    messageState = MessageState.COMPLETE,
                )
            val liveB = snapshot(id = MessageId("B"), content = "B")
            val lateA = snapshot(id = MessageId("A"), content = "late A")
            val updatedB = snapshot(id = MessageId("B"), content = "B plus")

            store.publish(
                key,
                AccumulatedMessages(
                    messages = mapOf(MessageId("A") to terminalA, MessageId("B") to liveB),
                ),
            )
            store.publish(
                key,
                AccumulatedMessages(
                    messages = mapOf(MessageId("A") to lateA, MessageId("B") to updatedB),
                ),
            )

            assertSame(terminalA, store.snapshotValue(key)?.messages?.get(MessageId("A")))
            assertSame(updatedB, store.snapshotValue(key)?.messages?.get(MessageId("B")))
        }

    @Test
    fun `publish never drops a terminal message absent from incoming`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val terminalA =
                snapshot(
                    id = MessageId("A"),
                    content = "final A",
                    isComplete = true,
                    messageState = MessageState.COMPLETE,
                )
            val updatedB = snapshot(id = MessageId("B"), content = "B plus")

            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to terminalA,
                            MessageId("B") to snapshot(id = MessageId("B"), content = "B"),
                        ),
                ),
            )
            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("B") to updatedB)))

            assertSame(terminalA, store.snapshotValue(key)?.messages?.get(MessageId("A")))
            assertSame(updatedB, store.snapshotValue(key)?.messages?.get(MessageId("B")))
        }

    @Test
    fun `live publish with new transcript replaces prior snapshot`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val prior =
                snapshot(
                    id = MessageId("A"),
                    content = "",
                    messageState = MessageState.PROCESSING,
                )
            val updated =
                snapshot(
                    id = MessageId("A"),
                    content = "",
                    messageState = MessageState.THINKING,
                    transcriptSegments =
                        listOf(
                            MessageTranscriptSegment.Thinking(
                                ordinal = 0,
                                text = "planning",
                            ),
                        ),
                )

            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("A") to prior)))
            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("A") to updated)))

            val current = checkNotNull(store.snapshotValue(key)?.messages?.get(MessageId("A")))
            assertEquals(MessageState.THINKING, current.messageState)
            assertEquals(1, current.transcriptSegments.size)
        }

    @Test
    fun `publish with text change replaces artifact and media lists`() =
        runTest {
            val store = ActiveChatTurnStore(FakeLoggingPort())
            val existing =
                snapshot(
                    id = MessageId("A"),
                    content = "A",
                    artifacts = listOf(artifact()),
                    generatedMediaUris = listOf("content://media/1"),
                    generatedMediaAssetIds = listOf("media-1"),
                    generatedMediaTypes = listOf("image"),
                    generatedMediaPrompts = listOf("draw it"),
                )

            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("A") to existing)))
            val prior = checkNotNull(store.snapshotValue(key)?.messages?.get(MessageId("A")))
            store.publish(
                key,
                AccumulatedMessages(
                    messages = mapOf(MessageId("A") to snapshot(id = MessageId("A"), content = "A plus")),
                ),
            )
            val current = checkNotNull(store.snapshotValue(key)?.messages?.get(MessageId("A")))

            assertNotSame(prior, current)
            assertEquals("A plus", current.content)
            assertEquals(emptyList<ArtifactGenerationRequest>(), current.artifacts)
            assertEquals(emptyList<String>(), current.generatedMediaUris)
            assertEquals(emptyList<String>(), current.generatedMediaAssetIds)
            assertEquals(emptyList<String>(), current.generatedMediaTypes)
            assertEquals(emptyList<String>(), current.generatedMediaPrompts)
        }

    private fun snapshot(
        id: MessageId,
        content: String,
        isComplete: Boolean = false,
        messageState: MessageState = MessageState.GENERATING,
        transcriptSegments: List<MessageTranscriptSegment> = emptyList(),
        artifacts: List<ArtifactGenerationRequest> = emptyList(),
        generatedMediaUris: List<String> = emptyList(),
        generatedMediaAssetIds: List<String> = emptyList(),
        generatedMediaTypes: List<String> = emptyList(),
        generatedMediaPrompts: List<String> = emptyList(),
    ): MessageSnapshot =
        MessageSnapshot(
            messageId = id,
            modelType = ModelType.DEFAULT,
            content = content,
            thinkingRaw = "",
            isComplete = isComplete,
            messageState = messageState,
            transcriptSegments = transcriptSegments,
            artifacts = artifacts,
            generatedMediaUris = generatedMediaUris,
            generatedMediaAssetIds = generatedMediaAssetIds,
            generatedMediaTypes = generatedMediaTypes,
            generatedMediaPrompts = generatedMediaPrompts,
        )

    private fun artifact(): ArtifactGenerationRequest =
        ArtifactGenerationRequest(
            artifactId = "artifact-1",
            targetFormat = MimeType.PDF,
            title = "Artifact",
            content = "content",
        )
}
