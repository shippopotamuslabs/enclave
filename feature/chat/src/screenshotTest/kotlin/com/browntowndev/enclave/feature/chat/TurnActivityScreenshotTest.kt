package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponseTranscript
import com.browntowndev.enclave.feature.chat.components.assistantresponse.TurnActivityCollapsible
import com.browntowndev.enclave.feature.chat.components.assistantresponse.TurnActivityCollapsibleArgs
import com.browntowndev.enclave.feature.chat.mapping.aggregateTurnActivity

/**
 * ENC-1446 goldens: the per-turn activity collapsible live (expanded tree),
 * finished collapsed (aggregate header), and finished expanded, Light and
 * Dark, staged against the approved mockup renders.
 */

private fun activityRecord(
    callId: String,
    toolName: String,
    status: ToolCallStatus = ToolCallStatus.COMPLETED,
    argumentsJson: String = "{}",
    failureMessage: String? = null,
) = ToolCallRecord(
    callId = callId,
    toolName = toolName,
    status = status,
    durationMs = 900L,
    argumentsJson = argumentsJson,
    failureMessage = failureMessage,
)

private fun fileWrite(
    callId: String,
    path: String,
) = activityRecord(callId = callId, toolName = "write_file", argumentsJson = """{"path":"$path"}""")

private fun fileEdit(
    callId: String,
    path: String,
) = activityRecord(callId = callId, toolName = "edit_file", argumentsJson = """{"path":"$path"}""")

private fun thoughtSegment(
    ordinal: Int,
    durationSeconds: Long,
) = TranscriptSegmentUi.ThinkingBlock(
    ordinal = ordinal,
    text = "Plan the change, run the tools, then verify the result.",
    durationSeconds = durationSeconds,
)

private fun liveSegments(): List<TranscriptSegmentUi> =
    listOf(
        TranscriptSegmentUi.AnswerBlock(
            ordinal = 0,
            text = "On it — removing the old config UI and wiring everything through the gateway.",
        ),
        screenshotWave(
            ordinal = 1,
            fileWrite("w1", "ui/ConfigScreen.kt"),
            fileWrite("w2", "ui/ConfigState.kt"),
            fileWrite("w3", "gateway/Route.kt"),
            fileEdit("e1", "gateway/Route.kt"),
            fileEdit("e2", "di/AppModule.kt"),
        ),
        thoughtSegment(ordinal = 2, durationSeconds = 10L),
        screenshotWave(
            ordinal = 3,
            activityRecord(callId = "r1", toolName = "run_command", argumentsJson = """{"command":"./gradlew test"}"""),
            activityRecord(
                callId = "r2",
                toolName = "write_file",
                status = ToolCallStatus.RUNNING,
                argumentsJson = """{"path":"gateway/RouteTest.kt"}""",
            ),
        ),
        TranscriptSegmentUi.AnswerBlock(
            ordinal = 4,
            text = "Gateway routing is in and the old settings UI is gone.",
            isStreaming = true,
        ),
    )

private fun finishedSegments(): List<TranscriptSegmentUi> =
    listOf(
        thoughtSegment(ordinal = 0, durationSeconds = 10L),
        screenshotWave(
            ordinal = 1,
            fileWrite("w1", "ui/ConfigScreen.kt"),
            fileWrite("w2", "ui/ConfigState.kt"),
            fileWrite("w3", "gateway/Route.kt"),
            fileEdit("e1", "di/AppModule.kt"),
            fileEdit("e2", "ui/ConfigViewModel.kt"),
        ),
        screenshotWave(
            ordinal = 2,
            fileEdit("e3", "gateway/RouteTest.kt"),
            activityRecord(callId = "r1", toolName = "run_command", argumentsJson = """{"command":"./gradlew test"}"""),
        ),
        TranscriptSegmentUi.AnswerBlock(
            ordinal = 3,
            text = "The old route is removed and the gateway path is live.",
        ),
    )

/** Finished turn whose one wave mixes three completed writes with a failed edit (ENC-1446 correction). */
private fun finishedFailureSegments(): List<TranscriptSegmentUi> =
    listOf(
        thoughtSegment(ordinal = 0, durationSeconds = 8L),
        screenshotWave(
            ordinal = 1,
            fileWrite("w1", "ui/ConfigScreen.kt"),
            fileWrite("w2", "ui/ConfigState.kt"),
            fileWrite("w3", "gateway/Route.kt"),
            activityRecord(
                callId = "e-fail",
                toolName = "edit_file",
                status = ToolCallStatus.FAILED,
                argumentsJson = """{"path":"ui/ConfigViewModel.kt"}""",
                failureMessage = "old_text did not match ui/ConfigViewModel.kt",
            ),
        ),
        TranscriptSegmentUi.AnswerBlock(
            ordinal = 2,
            text = "Gateway routing is in; one edit needs a retry.",
        ),
    )

@Composable
private fun TurnActivitySample(
    segments: List<TranscriptSegmentUi>,
    streaming: Boolean,
) {
    val message =
        ChatMessage(
            id = "assistant-turn",
            chatId = "chat-1",
            role = MessageRole.Assistant,
            content = ContentUi(text = ""),
            formattedTimestamp = "10:31 AM",
            transcriptSegments = segments,
        )
    Column(
        modifier =
            Modifier
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp)
                .width(360.dp),
    ) {
        AssistantResponseTranscript(
            message = message,
            contentText = "",
            isStreaming = streaming,
            isPreview = true,
            trailingStatusIndicator = null,
            onOpenToolCallsSheet = {},
            onOpenThinkingSheet = { _, _, _, _ -> },
        )
    }
}

@Composable
private fun TurnActivityExpandedSample() {
    val segments = finishedSegments()
    val summary = aggregateTurnActivity(segments)!!
    Column(
        modifier =
            Modifier
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp)
                .width(360.dp),
    ) {
        TurnActivityCollapsible(
            args =
                TurnActivityCollapsibleArgs(
                    summary = summary,
                    live = false,
                    isPreview = true,
                    onOpenToolCallsSheet = {},
                    onOpenThinkingSheet = { _, _, _, _ -> },
                    expandedStateKey = "preview-turn-activity-expanded",
                    initiallyExpanded = true,
                ),
        )
    }
}

@PreviewTest
@Preview(name = "TurnActivity Live Expanded Tonal Light", showBackground = true)
@Composable
fun TurnActivityLiveExpandedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        TurnActivitySample(segments = liveSegments(), streaming = true)
    }
}

@PreviewTest
@Preview(name = "TurnActivity Live Expanded Tonal Dark", showBackground = true)
@Composable
fun TurnActivityLiveExpandedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        TurnActivitySample(segments = liveSegments(), streaming = true)
    }
}

@PreviewTest
@Preview(name = "TurnActivity Finished Collapsed Tonal Light", showBackground = true)
@Composable
fun TurnActivityFinishedCollapsedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        TurnActivitySample(segments = finishedSegments(), streaming = false)
    }
}

@PreviewTest
@Preview(name = "TurnActivity Finished Collapsed Tonal Dark", showBackground = true)
@Composable
fun TurnActivityFinishedCollapsedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        TurnActivitySample(segments = finishedSegments(), streaming = false)
    }
}

@PreviewTest
@Preview(name = "TurnActivity Finished Expanded Tonal Light", showBackground = true)
@Composable
fun TurnActivityFinishedExpandedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        TurnActivityExpandedSample()
    }
}

@PreviewTest
@Preview(name = "TurnActivity Finished Expanded Tonal Dark", showBackground = true)
@Composable
fun TurnActivityFinishedExpandedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        TurnActivityExpandedSample()
    }
}

@Composable
private fun TurnActivityFailureExpandedSample() {
    val segments = finishedFailureSegments()
    val summary = aggregateTurnActivity(segments)!!
    Column(
        modifier =
            Modifier
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp)
                .width(360.dp),
    ) {
        TurnActivityCollapsible(
            args =
                TurnActivityCollapsibleArgs(
                    summary = summary,
                    live = false,
                    isPreview = true,
                    onOpenToolCallsSheet = {},
                    onOpenThinkingSheet = { _, _, _, _ -> },
                    expandedStateKey = "preview-turn-activity-failure-expanded",
                    initiallyExpanded = true,
                ),
        )
    }
}

@PreviewTest
@Preview(name = "TurnActivity Finished Expanded Failure Tonal Light", showBackground = true)
@Composable
fun TurnActivityFinishedExpandedFailureTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        TurnActivityFailureExpandedSample()
    }
}

@PreviewTest
@Preview(name = "TurnActivity Finished Expanded Failure Tonal Dark", showBackground = true)
@Composable
fun TurnActivityFinishedExpandedFailureTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        TurnActivityFailureExpandedSample()
    }
}
