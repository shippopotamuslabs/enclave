package com.browntowndev.enclave.feature.chat.components.messagelist

import com.browntowndev.enclave.feature.chat.ChatMessage
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.PipelineStepUi
import com.browntowndev.enclave.feature.chat.ThinkingDataUi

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
