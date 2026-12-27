package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.ContentUi
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.PipelineStepUi
import com.browntowndev.enclave.feature.chat.ThinkingDataUi
import com.browntowndev.enclave.feature.chat.components.detailbottomsheet.ProvideDetailBottomSheet
import com.browntowndev.enclave.feature.chat.fakeLongMessages
import com.browntowndev.enclave.feature.chat.typographyPreviewMessages

/**
 * Mirrors [com.browntowndev.enclave.feature.chat.ChatScreen] composition locals and preview viewport.
 *
 * @param productionMarkdown When true, assistant replies use the full markdown renderer and bundled
 *   reading fonts (same as on device). When false, uses the lightweight preview markdown path.
 */
@Composable
internal fun MessageListPreviewHost(
    darkTheme: Boolean = true,
    productionMarkdown: Boolean = false,
    content: @Composable (isPreview: Boolean) -> Unit,
) {
    EnclaveTheme(darkTheme = darkTheme) {
        ProvideDetailBottomSheet {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(640.dp)
                        .background(EnclaveThemeAccessor.colors.surfaceBase),
            ) {
                content(!productionMarkdown)
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF18181B, name = "Typography — UI + reading fonts")
@Composable
fun PreviewMessageListTypography() {
    MessageListPreviewHost(productionMarkdown = true) { isPreview ->
        MessageList(
            modifier = Modifier.fillMaxSize(),
            messages = typographyPreviewMessages,
            hasActiveIndicator = false,
            isPreview = isPreview,
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Message list — empty")
@Composable
fun PreviewMessageListEmpty() {
    MessageListPreviewHost(darkTheme = false) { isPreview ->
        MessageList(
            modifier = Modifier.fillMaxSize(),
            messages = emptyList(),
            hasActiveIndicator = false,
            isPreview = isPreview,
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Message list — long")
@Composable
fun PreviewMessageListLong() {
    MessageListPreviewHost(productionMarkdown = true) { isPreview ->
        MessageList(
            modifier = Modifier.fillMaxSize(),
            messages = fakeLongMessages,
            hasActiveIndicator = true,
            isPreview = isPreview,
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Message list — thinking")
@Composable
fun PreviewMessageListThinking() {
    MessageListPreviewHost { isPreview ->
        MessageList(
            modifier = Modifier.fillMaxSize(),
            isPreview = isPreview,
            hasActiveIndicator = true,
            chatMode = ChatModeUi.DEFAULT,
            messages =
                listOf(
                    ChatMessage(
                        id = "1",
                        chatId = "1",
                        role = MessageRole.User,
                        content = ContentUi(text = "Explain quantum computing"),
                        formattedTimestamp = "10:30 AM",
                    ),
                    ChatMessage(
                        id = "2",
                        chatId = "1",
                        role = MessageRole.Assistant,
                        content = ContentUi(text = ""),
                        formattedTimestamp = "10:29 AM",
                        indicatorState =
                            IndicatorState.Thinking(
                                thinkingRaw =
                                    "# Quantum Computing Analysis\n\n" +
                                        "Let me break down quantum computing:\n\n" +
                                        "## Key Concepts\n\n" +
                                        "1. **Qubits** - Unlike bits, qubits can be 0, 1, or both\n" +
                                        "2. **Superposition** - Multiple states at once\n" +
                                        "3. **Entanglement** - Correlated qubit pairs\n\n" +
                                        "```python\n" +
                                        "# Example quantum circuit\n" +
                                        "circuit = QuantumCircuit(2)\n" +
                                        "circuit.h(0)  # Hadamard gate\n" +
                                        "circuit.cx(0, 1)  # CNOT\n" +
                                        "```",
                                thinkingDurationSeconds = 23,
                            ),
                        modelDisplayName = "Qwen 3 8B",
                    ),
                ),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Message list — processing")
@Composable
fun PreviewMessageListProcessing() {
    MessageListPreviewHost { isPreview ->
        MessageList(
            modifier = Modifier.fillMaxSize(),
            isPreview = isPreview,
            hasActiveIndicator = true,
            messages =
                listOf(
                    ChatMessage(
                        id = "1",
                        chatId = "1",
                        role = MessageRole.User,
                        content = ContentUi(text = "Hello?"),
                        formattedTimestamp = "10:30 AM",
                    ),
                    ChatMessage(
                        id = "2",
                        chatId = "1",
                        role = MessageRole.Assistant,
                        content = ContentUi(text = ""),
                        formattedTimestamp = "10:29 AM",
                        indicatorState = IndicatorState.Processing,
                        modelDisplayName = "Qwen 3 8B",
                    ),
                ),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Message list — generating")
@Composable
fun PreviewMessageListGenerating() {
    MessageListPreviewHost { isPreview ->
        MessageList(
            modifier = Modifier.fillMaxSize(),
            isPreview = isPreview,
            hasActiveIndicator = true,
            chatMode = ChatModeUi.DEFAULT,
            messages =
                listOf(
                    ChatMessage(
                        id = "1",
                        chatId = "1",
                        role = MessageRole.User,
                        content = ContentUi(text = "What is Docker?"),
                        formattedTimestamp = "10:30 AM",
                    ),
                    ChatMessage(
                        id = "2",
                        chatId = "1",
                        role = MessageRole.Assistant,
                        content = ContentUi(text = ""),
                        formattedTimestamp = "10:29 AM",
                        indicatorState =
                            IndicatorState.Generating(
                                thinkingData =
                                    ThinkingDataUi(
                                        thinkingDurationSeconds = 5,
                                        thinkingRaw =
                                            "Docker is a containerization platform. Let me explain:\n\n" +
                                                "- **Containers** vs VMs\n" +
                                                "- **Dockerfile** for images\n" +
                                                "- **docker-compose** for multi-container apps",
                                    ),
                            ),
                        modelDisplayName = "Qwen 3 8B",
                    ),
                ),
        )
    }
}

// DRAFT_ONE - Generating with ThinkingData
@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Pipeline: DRAFT_ONE Generating with Thinking")
@Composable
fun PreviewPipelineDraftOneGeneratingWithThinking() {
    MessageListPreviewHost { isPreview ->
        MessageList(
            modifier = Modifier.fillMaxSize(),
            isPreview = isPreview,
            hasActiveIndicator = true,
            chatMode = ChatModeUi.COUNCIL,
            messages =
                listOf(
                    ChatMessage(
                        id = "1",
                        chatId = "1",
                        role = MessageRole.User,
                        content = ContentUi(text = "Write me a function to sort a list"),
                        formattedTimestamp = "10:30 AM",
                    ),
                    ChatMessage(
                        id = "2",
                        chatId = "1",
                        role = MessageRole.Assistant,
                        content = ContentUi(text = "", pipelineStep = PipelineStepUi.DRAFT_ONE),
                        formattedTimestamp = "10:29 AM",
                        indicatorState =
                            IndicatorState.Generating(
                                thinkingData =
                                    ThinkingDataUi(
                                        thinkingDurationSeconds = 4,
                                        thinkingRaw =
                                            "Analyzing sorting algorithms...\n\n" +
                                                "- Quick sort seems optimal here\n" +
                                                "- Need to handle edge cases...",
                                    ),
                            ),
                        modelDisplayName = "Qwen 3 8B",
                    ),
                ),
        )
    }
}
