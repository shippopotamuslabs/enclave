package com.browntowndev.enclave.core.infrastructure.inference


import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.artifact.MimeType
import com.browntowndev.enclave.domain.model.chat.AccumulatedMessages
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

class ActiveChatTurnStoreMergeCharacterizationTest {
    private val key =
        ActiveChatTurnKey(
            chatId = ChatId("chat"),
            assistantMessageId = MessageId("A"),
        )

    @Test
    @Tag("characterization")
    fun `mergeDistinct empty receiver and empty incoming stays empty`() =
        runTest {
            val store = ActiveChatTurnStore()
            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("A") to snapshot(content = "A"))))
            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("A") to snapshot(content = "A plus"))))

            assertEquals(emptyList<String>(), mediaUris(store))
        }

    @Test
    @Tag("characterization")
    fun `mergeDistinct empty incoming keeps receiver values`() =
        runTest {
            val store = ActiveChatTurnStore()
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to
                                snapshot(content = "A", generatedMediaUris = listOf("content://media/1")),
                        ),
                ),
            )
            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("A") to snapshot(content = "A plus"))))

            assertEquals(listOf("content://media/1"), mediaUris(store))
        }

    @Test
    @Tag("characterization")
    fun `mergeDistinct empty receiver takes incoming values`() =
        runTest {
            val store = ActiveChatTurnStore()
            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("A") to snapshot(content = "A"))))
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to
                                snapshot(
                                    content = "A plus",
                                    generatedMediaUris = listOf("content://media/1", "content://media/2"),
                                ),
                        ),
                ),
            )

            assertEquals(listOf("content://media/1", "content://media/2"), mediaUris(store))
        }

    @Test
    @Tag("characterization")
    fun `mergeDistinct disjoint lists keep receiver first then incoming`() =
        runTest {
            val store = ActiveChatTurnStore()
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to snapshot(content = "A", generatedMediaUris = listOf("u1")),
                        ),
                ),
            )
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to snapshot(content = "A plus", generatedMediaUris = listOf("u2", "u3")),
                        ),
                ),
            )

            assertEquals(listOf("u1", "u2", "u3"), mediaUris(store))
        }

    @Test
    @Tag("characterization")
    fun `mergeDistinct overlapping lists keep first seen order without repeats`() =
        runTest {
            val store = ActiveChatTurnStore()
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to snapshot(content = "A", generatedMediaUris = listOf("u1", "u2")),
                        ),
                ),
            )
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to snapshot(content = "A plus", generatedMediaUris = listOf("u2", "u3")),
                        ),
                ),
            )

            assertEquals(listOf("u1", "u2", "u3"), mediaUris(store))
        }

    @Test
    @Tag("characterization")
    fun `mergeDistinct duplicates within incoming are preserved when receiver is non-empty`() =
        runTest {
            val store = ActiveChatTurnStore()
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to snapshot(content = "A", generatedMediaUris = listOf("u1")),
                        ),
                ),
            )
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to snapshot(content = "A plus", generatedMediaUris = listOf("u2", "u2")),
                        ),
                ),
            )

            assertEquals(listOf("u1", "u2", "u2"), mediaUris(store))
        }

    @Test
    @Tag("characterization")
    fun `mergeDistinct duplicates within receiver are preserved`() =
        runTest {
            val store = ActiveChatTurnStore()
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to snapshot(content = "A", generatedMediaUris = listOf("u1", "u1")),
                        ),
                ),
            )
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to snapshot(content = "A plus", generatedMediaUris = listOf("u2")),
                        ),
                ),
            )

            assertEquals(listOf("u1", "u1", "u2"), mediaUris(store))
        }

    @Test
    @Tag("characterization")
    fun `mergeArtifacts empty incoming keeps receiver values`() =
        runTest {
            val store = ActiveChatTurnStore()
            val artifact = artifact("artifact-1", "content")
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to snapshot(content = "A", artifacts = listOf(artifact)),
                        ),
                ),
            )
            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("A") to snapshot(content = "A plus"))))

            assertEquals(listOf(artifact), artifacts(store))
        }

    @Test
    @Tag("characterization")
    fun `mergeArtifacts merged equal to receiver keeps receiver values`() =
        runTest {
            val store = ActiveChatTurnStore()
            val artifact = artifact("artifact-1", "content")
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to snapshot(content = "A", artifacts = listOf(artifact)),
                        ),
                ),
            )
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to
                                snapshot(
                                    content = "A plus",
                                    artifacts = listOf(artifact("artifact-1", "x")),
                                ),
                        ),
                ),
            )

            assertEquals(listOf(artifact), artifacts(store))
        }

    @Test
    @Tag("characterization")
    fun `mergeArtifacts merged equal to incoming takes incoming values`() =
        runTest {
            val store = ActiveChatTurnStore()
            val artifact = artifact("artifact-1", "content")
            store.publish(key, AccumulatedMessages(messages = mapOf(MessageId("A") to snapshot(content = "A"))))
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to snapshot(content = "A plus", artifacts = listOf(artifact)),
                        ),
                ),
            )

            assertEquals(listOf(artifact), artifacts(store))
        }

    @Test
    @Tag("characterization")
    fun `mergeArtifacts disjoint artifact ids are unioned in order`() =
        runTest {
            val store = ActiveChatTurnStore()
            val first = artifact("artifact-1", "content one")
            val second = artifact("artifact-2", "content two")
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to snapshot(content = "A", artifacts = listOf(first)),
                        ),
                ),
            )
            store.publish(
                key,
                AccumulatedMessages(
                    messages =
                        mapOf(
                            MessageId("A") to snapshot(content = "A plus", artifacts = listOf(second)),
                        ),
                ),
            )

            assertEquals(listOf(first, second), artifacts(store))
        }

    private fun mediaUris(store: ActiveChatTurnStore): List<String>? =
        store.snapshotValue(key)?.messages?.get(MessageId("A"))?.generatedMediaUris

    private fun artifacts(store: ActiveChatTurnStore): List<ArtifactGenerationRequest>? =
        store.snapshotValue(key)?.messages?.get(MessageId("A"))?.artifacts

    private fun snapshot(
        content: String,
        artifacts: List<ArtifactGenerationRequest> = emptyList(),
        generatedMediaUris: List<String> = emptyList(),
    ): MessageSnapshot =
        MessageSnapshot(
            messageId = MessageId("A"),
            modelType = ModelType.FAST,
            content = content,
            thinkingRaw = "",
            artifacts = artifacts,
            generatedMediaUris = generatedMediaUris,
        )

    private fun artifact(
        artifactId: String,
        content: String,
    ): ArtifactGenerationRequest =
        ArtifactGenerationRequest(
            artifactId = artifactId,
            targetFormat = MimeType.PDF,
            title = "Artifact",
            content = content,
        )
}
