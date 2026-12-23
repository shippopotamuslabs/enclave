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
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ChatModeUi
import com.browntowndev.enclave.feature.chat.ContentUi
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.PipelineStepUi
import com.browntowndev.enclave.feature.chat.ThinkingDataUi
import com.browntowndev.enclave.feature.chat.ToolCallBannerKind
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi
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
private fun MessageListPreviewHost(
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
            chatMode = ChatModeUi.THINKING,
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
            chatMode = ChatModeUi.FAST,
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

// DRAFT_ONE - Thinking (streaming)
@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Pipeline: DRAFT_ONE Thinking")
@Composable
fun PreviewPipelineDraftOneThinking() {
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
                            IndicatorState.Thinking(
                                thinkingRaw =
                                    "# Draft 1 Analysis\n\n" +
                                        "Looking at the requirements:\n\n" +
                                        "1. Need efficient sorting\n" +
                                        "2. Should handle duplicates\n\n" +
                                        "```kotlin\n" +
                                        "fun sort(list: List<Int>): List<Int>\n" +
                                        "```",
                                thinkingDurationSeconds = 12,
                            ),
                        modelDisplayName = "Qwen 3 8B",
                    ),
                ),
        )
    }
}

// DRAFT_ONE - Processing
@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Pipeline: DRAFT_ONE Processing")
@Composable
fun PreviewPipelineDraftOneProcessing() {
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
                        content = ContentUi(text = "Write me a function to sort a list"),
                        formattedTimestamp = "10:30 AM",
                    ),
                    ChatMessage(
                        id = "2",
                        chatId = "1",
                        role = MessageRole.Assistant,
                        content = ContentUi(text = "", pipelineStep = PipelineStepUi.DRAFT_ONE),
                        formattedTimestamp = "10:29 AM",
                        indicatorState = IndicatorState.Processing,
                        modelDisplayName = "Qwen 3 8B",
                    ),
                ),
        )
    }
}

// Full chain: DRAFT_ONE -> DRAFT_TWO -> SYNTHESIS -> FINAL (all complete with varied thinkingData)
@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Pipeline: Full Chain with FINAL Thinking")
@Composable
fun PreviewPipelineFullChainWithFinalThinking() {
    MessageListPreviewHost { isPreview ->
        MessageList(
            modifier = Modifier.fillMaxSize(),
            isPreview = isPreview,
            hasActiveIndicator = true,
            messages = fullChainWithFinalThinkingMessages(),
        )
    }
}

// Full chain: DRAFT_ONE -> DRAFT_TWO -> SYNTHESIS -> FINAL (all complete, FINAL without thinking)
@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Pipeline: Full Chain without FINAL Thinking")
@Composable
fun PreviewPipelineFullChainNoFinalThinking() {
    MessageListPreviewHost { isPreview ->
        MessageList(
            modifier = Modifier.fillMaxSize(),
            isPreview = isPreview,
            hasActiveIndicator = true,
            messages = fullChainNoFinalThinkingMessages(),
        )
    }
}

// Pipeline in progress: Thinking -> Generating -> Complete
@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Pipeline: Various Steps In Progress")
@Composable
fun PreviewPipelineVariousStepsInProgress() {
    MessageListPreviewHost { isPreview ->
        MessageList(
            modifier = Modifier.fillMaxSize(),
            isPreview = isPreview,
            hasActiveIndicator = true,
            messages = variousStepsInProgressMessages(),
        )
    }
}

// Single step: DRAFT_ONE in various states
@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Pipeline: DRAFT_ONE All States")
@Composable
fun PreviewPipelineDraftOneAllStates() {
    MessageListPreviewHost { isPreview ->
        MessageList(
            modifier = Modifier.fillMaxSize(),
            isPreview = isPreview,
            hasActiveIndicator = true,
            messages = draftOneAllStatesMessages(),
        )
    }
}

// FINAL step states
@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Pipeline: FINAL All States")
@Composable
fun PreviewPipelineFinalAllStates() {
    MessageListPreviewHost { isPreview ->
        MessageList(
            modifier = Modifier.fillMaxSize(),
            isPreview = isPreview,
            hasActiveIndicator = true,
            messages = finalAllStatesMessages(),
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000, name = "Message list — tool call banner")
@Composable
fun PreviewMessageListWithToolCall() {
    MessageListPreviewHost { isPreview ->
        val messageId = "active_msg"
        MessageList(
            modifier = Modifier.fillMaxSize(),
            isPreview = isPreview,
            hasActiveIndicator = true,
            activeIndicatorMessageId = messageId,
            activeToolCallBanner =
                ToolCallBannerUi(
                    kind = ToolCallBannerKind.SEARCH,
                    label = "Searching for quantum computing basics...",
                ),
            messages =
                listOf(
                    ChatMessage(
                        id = "1",
                        chatId = "1",
                        role = MessageRole.User,
                        content = ContentUi(text = "What is quantum computing?"),
                        formattedTimestamp = "10:30 AM",
                    ),
                    ChatMessage(
                        id = messageId,
                        chatId = "1",
                        role = MessageRole.Assistant,
                        content = ContentUi(text = ""),
                        formattedTimestamp = "10:31 AM",
                        indicatorState = IndicatorState.Processing,
                        modelDisplayName = "Qwen 3 8B",
                    ),
                ),
        )
    }
}

private fun previewUserMessage(
    id: String,
    text: String,
    timestamp: String,
): ChatMessage =
    ChatMessage(
        id = id,
        chatId = "1",
        role = MessageRole.User,
        content = ContentUi(text = text),
        formattedTimestamp = timestamp,
    )

private data class PreviewAssistantMessageArgs(
    val id: String,
    val text: String,
    val timestamp: String,
    val indicatorState: IndicatorState? = null,
    val pipelineStep: PipelineStepUi? = null,
    val modelDisplayName: String = "Qwen 3 8B",
)

private fun previewAssistantMessage(
    previewAssistantMessageArgs: PreviewAssistantMessageArgs,
): ChatMessage {
    return ChatMessage(
        id = previewAssistantMessageArgs.id,
        chatId = "1",
        role = MessageRole.Assistant,
        content = ContentUi(text = previewAssistantMessageArgs.text, pipelineStep = previewAssistantMessageArgs.pipelineStep),
        formattedTimestamp = previewAssistantMessageArgs.timestamp,
        indicatorState = previewAssistantMessageArgs.indicatorState,
        modelDisplayName = previewAssistantMessageArgs.modelDisplayName,
    )
}

private fun draftOneAllStatesMessages(): List<ChatMessage> =
    listOf(
        previewUserMessage("1", "Task 1", "10:30 AM"),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "2",
                text = "",
                timestamp = "10:29 AM",
                indicatorState = IndicatorState.Thinking(thinkingRaw = "Thinking...", thinkingDurationSeconds = 5),
                pipelineStep = PipelineStepUi.DRAFT_ONE,
                modelDisplayName = "Model",
            ),
        ),
        previewUserMessage("3", "Task 2", "10:28 AM"),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "4",
                text = "",
                timestamp = "10:27 AM",
                indicatorState = IndicatorState.Processing,
                pipelineStep = PipelineStepUi.DRAFT_ONE,
                modelDisplayName = "Model",
            ),
        ),
        previewUserMessage("5", "Task 3", "10:26 AM"),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "6",
                text = "",
                timestamp = "10:25 AM",
                indicatorState = IndicatorState.Generating(
                    thinkingData = ThinkingDataUi(thinkingDurationSeconds = 3, thinkingRaw = "Generating..."),
                ),
                pipelineStep = PipelineStepUi.DRAFT_ONE,
                modelDisplayName = "Model",
            ),
        ),
        previewUserMessage("7", "Task 4", "10:24 AM"),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "8",
                text = "Draft with thinking.",
                timestamp = "10:23 AM",
                indicatorState = IndicatorState.Complete(
                    thinkingData = ThinkingDataUi(thinkingDurationSeconds = 4, thinkingRaw = "Thought..."),
                ),
                pipelineStep = PipelineStepUi.DRAFT_ONE,
                modelDisplayName = "Model",
            ),
        ),
        previewUserMessage("9", "Task 5", "10:22 AM"),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "10",
                text = "Draft no thinking.",
                timestamp = "10:21 AM",
                indicatorState = IndicatorState.Complete(thinkingData = null),
                pipelineStep = PipelineStepUi.DRAFT_ONE,
                modelDisplayName = "Model",
            ),
        ),
    )

private fun finalAllStatesMessages(): List<ChatMessage> =
    listOf(
        previewUserMessage("1", "Q1", "10:30 AM"),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "2",
                text = "",
                timestamp = "10:29 AM",
                indicatorState = IndicatorState.Thinking(thinkingRaw = "Final thinking...", thinkingDurationSeconds = 10),
                pipelineStep = PipelineStepUi.FINAL,
                modelDisplayName = "Model",
            ),
        ),
        previewUserMessage("3", "Q2", "10:28 AM"),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "4",
                text = "",
                timestamp = "10:27 AM",
                indicatorState = IndicatorState.Processing,
                pipelineStep = PipelineStepUi.FINAL,
                modelDisplayName = "Model",
            ),
        ),
        previewUserMessage("5", "Q3", "10:26 AM"),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "6",
                text = "",
                timestamp = "10:25 AM",
                indicatorState = IndicatorState.Generating(
                    thinkingData = ThinkingDataUi(thinkingDurationSeconds = 5, thinkingRaw = "Final synthesis..."),
                ),
                pipelineStep = PipelineStepUi.FINAL,
                modelDisplayName = "Model",
            ),
        ),
        previewUserMessage("7", "Q4", "10:24 AM"),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "8",
                text = "Final WITH thinking.",
                timestamp = "10:23 AM",
                indicatorState = IndicatorState.Complete(
                    thinkingData = ThinkingDataUi(thinkingDurationSeconds = 6, thinkingRaw = "Final review..."),
                ),
                pipelineStep = PipelineStepUi.FINAL,
                modelDisplayName = "Model",
            ),
        ),
        previewUserMessage("9", "Q5", "10:22 AM"),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "10",
                text = "Final no thinking.",
                timestamp = "10:21 AM",
                indicatorState = IndicatorState.Complete(thinkingData = null),
                pipelineStep = PipelineStepUi.FINAL,
                modelDisplayName = "Model",
            ),
        ),
    )

private fun fullChainWithFinalThinkingMessages(): List<ChatMessage> =
    listOf(
        previewUserMessage("1", "Write me a function to sort a list", "10:30 AM"),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "2",
                text = "Here's my first draft approach...",
                timestamp = "10:29 AM",
                indicatorState = IndicatorState.Complete(
                    thinkingData =
                        ThinkingDataUi(
                            thinkingDurationSeconds = 5,
                            thinkingRaw = "Brainstorming approaches...",
                        ),
                ),
                pipelineStep = PipelineStepUi.DRAFT_ONE,
            ),
        ),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "3",
                text = "Refining the approach for efficiency...",
                timestamp = "10:28 AM",
                indicatorState = IndicatorState.Complete(
                    thinkingData =
                        ThinkingDataUi(
                            thinkingDurationSeconds = 7,
                            thinkingRaw =
                                "Analyzing complexity...\n\n" +
                                    "- QuickSort O(n log n) ✓\n" +
                                    "- Handle edge cases ✓",
                        ),
                ),
                pipelineStep = PipelineStepUi.DRAFT_TWO,
            ),
        ),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "4",
                text = "Combining the best ideas...",
                timestamp = "10:27 AM",
                indicatorState = IndicatorState.Complete(thinkingData = null),
                pipelineStep = PipelineStepUi.SYNTHESIS,
            ),
        ),
        previewFullChainFinalMessage(),
    )

private fun previewFullChainFinalMessage(): ChatMessage =
    previewAssistantMessage(
        previewAssistantMessageArgs = PreviewAssistantMessageArgs(
            id = "5",
            text = "# Sorted List Function\n\n" +
                "Here's an efficient implementation:\n\n" +
                "```kotlin\n" +
                "fun <T> sort(list: List<T>): List<T> {\n" +
                "    return list.sorted()\n" +
                "}\n" +
                "```\n\n" +
                "This uses Kotlin's built-in `sorted()` which implements TimSort at O(n log n).",
            timestamp = "10:26 AM",
            indicatorState = IndicatorState.Complete(
                thinkingData =
                    ThinkingDataUi(
                        thinkingDurationSeconds = 3,
                        thinkingRaw =
                            "Final review:\n\n" +
                                "- Used built-in for simplicity\n" +
                                "- Generic type support ✓\n" +
                                "- Clear documentation ✓",
                    ),
            ),
            pipelineStep = PipelineStepUi.FINAL,
        ),
    )

private fun fullChainNoFinalThinkingMessages(): List<ChatMessage> =
    listOf(
        previewUserMessage("1", "Write me a function to sort a list", "10:30 AM"),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "2",
                text = "First draft approach ready.",
                timestamp = "10:29 AM",
                indicatorState = IndicatorState.Complete(thinkingData = null),
                pipelineStep = PipelineStepUi.DRAFT_ONE,
            ),
        ),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "3",
                text = "Refined for efficiency.",
                timestamp = "10:28 AM",
                indicatorState = IndicatorState.Complete(
                    thinkingData =
                        ThinkingDataUi(
                            thinkingDurationSeconds = 6,
                            thinkingRaw =
                                "Analyzing performance...\n\n" +
                                    "- O(n log n) achieved ✓",
                        ),
                ),
                pipelineStep = PipelineStepUi.DRAFT_TWO,
            ),
        ),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "4",
                text = "Combined all approaches.",
                timestamp = "10:27 AM",
                indicatorState = IndicatorState.Complete(
                    thinkingData =
                        ThinkingDataUi(
                            thinkingDurationSeconds = 4,
                            thinkingRaw = "Merging drafts...",
                        ),
                ),
                pipelineStep = PipelineStepUi.SYNTHESIS,
            ),
        ),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "5",
                text = "# Sorted List\n\n" +
                    "```kotlin\n" +
                    "fun <T> sort(list: List<T>): List<T> {\n" +
                    "    return list.sorted()\n" +
                    "}\n" +
                    "```",
                timestamp = "10:26 AM",
                indicatorState = IndicatorState.Complete(thinkingData = null),
                pipelineStep = PipelineStepUi.FINAL,
            ),
        ),
    )

private fun variousStepsInProgressMessages(): List<ChatMessage> =
    listOf(
        previewUserMessage("1", "Explain photosynthesis", "10:30 AM"),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "2",
                text = "",
                timestamp = "10:29 AM",
                indicatorState = IndicatorState.Thinking(
                    thinkingRaw =
                        "# Draft 1\n\n" +
                            "Photosynthesis is the process...",
                    thinkingDurationSeconds = 8,
                ),
                pipelineStep = PipelineStepUi.DRAFT_ONE,
            ),
        ),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "3",
                text = "",
                timestamp = "10:28 AM",
                indicatorState = IndicatorState.Generating(
                    thinkingData =
                        ThinkingDataUi(
                            thinkingDurationSeconds = 5,
                            thinkingRaw = "Analyzing chemical processes...",
                        ),
                ),
                pipelineStep = PipelineStepUi.DRAFT_TWO,
            ),
        ),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "4",
                text = "Synthesis complete.",
                timestamp = "10:27 AM",
                indicatorState = IndicatorState.Complete(thinkingData = null),
                pipelineStep = PipelineStepUi.SYNTHESIS,
            ),
        ),
        previewAssistantMessage(
            previewAssistantMessageArgs = PreviewAssistantMessageArgs(
                id = "5",
                text = "",
                timestamp = "10:26 AM",
                indicatorState = IndicatorState.Processing,
                pipelineStep = PipelineStepUi.FINAL,
            ),
        ),
    )
