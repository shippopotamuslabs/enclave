package com.browntowndev.enclave.feature.chat.components.messagelist

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ContentUi
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.PipelineStepUi
import com.browntowndev.enclave.feature.chat.ToolCallBannerKind
import com.browntowndev.enclave.feature.chat.ToolCallBannerUi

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

internal fun previewUserMessage(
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

internal data class PreviewAssistantMessageArgs(
    val id: String,
    val text: String,
    val timestamp: String,
    val indicatorState: IndicatorState? = null,
    val pipelineStep: PipelineStepUi? = null,
    val modelDisplayName: String = "Qwen 3 8B",
)

internal fun previewAssistantMessage(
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
