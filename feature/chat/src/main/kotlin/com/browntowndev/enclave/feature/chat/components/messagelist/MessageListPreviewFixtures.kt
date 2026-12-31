package com.browntowndev.enclave.feature.chat.components.messagelist

import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.ContentUi
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.MessageRole
import com.browntowndev.enclave.feature.chat.PipelineStepUi
import com.browntowndev.enclave.feature.chat.ThinkingDataUi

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

// ENC-943 (LongMethod, 61 lines): Preview fixture builder: declarative sample data.; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongMethod")
internal fun draftOneAllStatesMessages(): List<ChatMessage> =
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

// ENC-943 (LongMethod, 61 lines): Preview fixture builder: declarative sample data.; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongMethod")
internal fun finalAllStatesMessages(): List<ChatMessage> =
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

internal fun fullChainWithFinalThinkingMessages(): List<ChatMessage> =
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

internal fun previewFullChainFinalMessage(): ChatMessage =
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

internal fun fullChainNoFinalThinkingMessages(): List<ChatMessage> =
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

internal fun variousStepsInProgressMessages(): List<ChatMessage> =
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
