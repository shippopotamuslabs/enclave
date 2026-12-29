// MockK is used only for LiteRT-LM SDK types (com.google.ai.edge.litertlm.*), a third-party SDK boundary.
@file:Suppress("ForbiddenMockKInTests")

package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.download.ExternalFilesDirectoryPort
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.core.testing.FakeActiveModelProvider
import com.browntowndev.enclave.core.testing.FakeEmbeddingEngine
import com.browntowndev.enclave.core.testing.FakeLocalModelPort
import com.browntowndev.enclave.core.testing.FakeToolArgumentsCodecPort
import com.browntowndev.enclave.core.testing.FakeToolExecutor
import com.browntowndev.enclave.core.testing.FakeToolSearchResolverPort
import com.browntowndev.enclave.core.testing.RecordingDebugLogSink
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.google.ai.edge.litertlm.Conversation
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class ConversationManagerImplHistoryTest {
    private val localModelRepository = FakeLocalModelPort()
    private val activeModelProvider = FakeActiveModelProvider()
    private val toolExecutor = FakeToolExecutor()

    private lateinit var manager: ConversationManagerImpl

    @BeforeEach
    fun setUp() {
        manager =
            ConversationManagerImpl(
                modelIntegrityVerifier = com.browntowndev.enclave.core.testing.FakeModelFileIntegrityVerifier(),
                monotonicToolActivation = InMemoryMonotonicToolActivationStore(),
                toolArgumentsCodecPort = FakeToolArgumentsCodecPort(),
                externalFilesDirectory = ExternalFilesDirectoryPort { null },
                imageToPngBytes = { error("No image expected") },
                localModelRepository = localModelRepository,
                activeModelProvider = activeModelProvider,
                toolExecutor = toolExecutor,
                embeddingEnginePort = FakeEmbeddingEngine(),
                toolSearchResolverPort = FakeToolSearchResolverPort(),
            )
    }

    @Test
    fun `setHistory identifies turn 2 as a continuation when starting from empty history`() =
        runTest {
            withRecordingDebugLog { logging ->
                val mockLiteRtConversation = mockk<Conversation>(relaxed = true)
                manager.conversation = mockLiteRtConversation
                manager.history = emptyList()

                val turn2History =
                    listOf(
                        ChatMessage(Role.USER, "Hello"),
                        ChatMessage(Role.ASSISTANT, "Hi there!"),
                    )
                manager.setHistory(turn2History)

                assertEquals(
                    1,
                    debugLogCount(logging, "History is a continuation. Reusing conversation."),
                )
                assertEquals(
                    0,
                    debugLogCount(logging, "History discontinuity detected"),
                )
            }
        }

    @Test
    fun `setHistory closes native conversation when rehydrated history is still empty`() =
        runTest {
            withRecordingDebugLog { logging ->
                val mockLiteRtConversation = mockk<Conversation>(relaxed = true)
                manager.conversation = mockLiteRtConversation
                manager.history = emptyList()

                manager.setHistory(emptyList())

                assertEquals(
                    1,
                    debugLogCount(logging, "Empty rehydrated history requires native conversation reset"),
                )
                verify(exactly = 1) { mockLiteRtConversation.close() }
                assertNull(manager.conversation)
            }
        }

    private fun debugLogCount(
        logging: RecordingDebugLogSink,
        messagePart: String,
    ): Int =
        logging.debugCalls.count { (tag, message) ->
            tag == "ConversationManagerPort" && message.contains(messagePart)
        }
}
