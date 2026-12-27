package com.browntowndev.enclave.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.testing.EnclaveStagedSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.chat.ToolCallRecord
import com.browntowndev.enclave.domain.model.chat.ToolCallStatus
import com.browntowndev.enclave.feature.chat.components.ToolCallBanner
import com.browntowndev.enclave.feature.chat.components.assistantresponse.AssistantResponseTranscript
import com.browntowndev.enclave.feature.chat.components.toolcalls.ToolCallSummaryRow
import com.browntowndev.enclave.feature.chat.components.toolcalls.ToolCallsSheetContent
import com.browntowndev.enclave.feature.chat.mapping.ToolCallUiMapper
import com.browntowndev.enclave.feature.chat.mapping.toolBannerUiFor

/**
 * ENC-1197 goldens: the tool-call summary row and bottom sheet in every
 * state, Light and Dark, plus one expanded card per tool family and the
 * LiveVoice overlay banner fed by ToolVisuals. Sheet samples stage the
 * production sheet body in the shared staged-sheet chrome (a live sheet
 * records blank in the preview harness, per ENC-444).
 *
 * The reloaded previews build their records the way the ENC-1196 DB
 * decode hands them back (verbatim persisted fields) and must render
 * pixel-identical to the live previews of the same turn.
 */

private fun tcRecord(
    callId: String,
    toolName: String,
    status: ToolCallStatus = ToolCallStatus.COMPLETED,
    durationMs: Long? = 400L,
    summary: String? = null,
    detailJson: String? = null,
    argumentsJson: String = "{}",
    resultJson: String? = null,
    failureMessage: String? = null,
    resultTruncated: Boolean = false,
) = ToolCallRecord(
    callId = callId,
    toolName = toolName,
    status = status,
    durationMs = durationMs,
    summary = summary,
    detailJson = detailJson,
    argumentsJson = argumentsJson,
    resultJson = resultJson,
    failureMessage = failureMessage,
    resultTruncated = resultTruncated,
)

private fun waveOf(
    vararg records: ToolCallRecord,
    ordinal: Int = 0,
): TranscriptSegmentUi.ToolCallsRow =
    TranscriptSegmentUi.ToolCallsRow(
        ordinal = ordinal,
        label = ToolCallUiMapper.waveLabel(records.toList()),
        isRunning = records.any { it.status == ToolCallStatus.RUNNING },
        calls = records.map { ToolCallUiMapper.toCardUi(it) },
        failedCount = ToolCallUiMapper.waveFailedCount(records.toList()),
    )

private val webSearchRecord =
    tcRecord(
        callId = "c-web",
        toolName = "web_search",
        durationMs = 1200L,
        summary = "Searched the web for \"cats\" - 2 results",
        detailJson =
            """{"query":"cats","count":2,"results":[{"title":"All about cats","url":"https://example.com/cats"},{"title":"Cat care guide","url":"https://pets.example.org/guide"}]}""",
        argumentsJson = """{"query":"cats"}""",
        resultJson = """{"results":[{"title":"All about cats","url":"https://example.com/cats"}]}""",
    )

private val webExtractRecord =
    tcRecord(
        callId = "c-extract",
        toolName = "web_extract",
        durationMs = 65000L,
        summary = "Read example.com (42 chars)",
        detailJson = """{"url":"https://example.com/a","host":"example.com","size":42}""",
        argumentsJson = """{"urls":["https://example.com/a"]}""",
        resultJson = """{"url":"https://example.com/a","content":"Extracted body text about cats and care."}""",
    )

private val artifactRecord =
    tcRecord(
        callId = "c-artifact",
        toolName = "start_artifact",
        durationMs = 300L,
        summary = "Document \"Quarterly Plan\" - id art-1 - 3 blocks",
        detailJson = """{"title":"Quarterly Plan","artifactId":"art-1","blocks":3}""",
        argumentsJson = """{"title":"Quarterly Plan"}""",
        resultJson = """{"artifact_id":"art-1"}""",
    )

private val mediaRecord =
    tcRecord(
        callId = "c-media",
        toolName = "generate_image",
        durationMs = 2400L,
        summary = "Generated image: \"a red kite\"",
        detailJson = """{"type":"image","count":1,"prompt":"a red kite"}""",
        argumentsJson = """{"prompt":"a red kite"}""",
        resultJson = """{"image":"content://media/1"}""",
    )

private val videoRecord =
    tcRecord(
        callId = "c-video",
        toolName = "generate_video",
        durationMs = 5200L,
        summary = "Generated video: \"a kite over the sea\"",
        detailJson = """{"type":"video","count":1,"prompt":"a kite over the sea"}""",
        argumentsJson = """{"prompt":"a kite over the sea"}""",
        resultJson = """{"video":"content://media/2"}""",
    )

private val musicRecord =
    tcRecord(
        callId = "c-music",
        toolName = "generate_music",
        durationMs = 6100L,
        summary = "Generated music: \"calm piano loop\"",
        detailJson = """{"type":"music","count":1,"prompt":"calm piano loop"}""",
        argumentsJson = """{"prompt":"calm piano loop"}""",
        resultJson = """{"audio":"content://media/3"}""",
    )

private val codingRecord =
    tcRecord(
        callId = "c-coding",
        toolName = "run_command",
        durationMs = 900L,
        summary = "Command: ls -la",
        argumentsJson = """{"command":"ls -la","cwd":"/workspace"}""",
        resultJson = """{"exit_code":0,"stdout":"file.txt"}""",
    )

private val xRecord =
    tcRecord(
        callId = "c-x",
        toolName = "search_x_recent",
        durationMs = 800L,
        summary = "Searched X for \"kotlin\" - 1 result",
        detailJson =
            """{"query":"kotlin","count":1,"results":[{"title":"Kotlin 2.0 ships","url":"https://x.com/kotlin/status/1"}]}""",
        argumentsJson = """{"query":"kotlin"}""",
    )

private val memoryRecord =
    tcRecord(
        callId = "c-memory",
        toolName = "search_chat_history",
        durationMs = 600L,
        summary = "Chat history: trip plan",
        argumentsJson = """{"queries":["trip plan","flights"]}""",
        resultJson = """{"matches":2}""",
    )

private val discoveryRecord =
    tcRecord(
        callId = "c-discovery",
        toolName = "tool_discovery_tool",
        durationMs = 350L,
        summary = "Tool discovery: image generation",
        detailJson = """{"query":"generate an image","matched":2,"tools":["generate_image","generate_video"]}""",
        argumentsJson = """{"query":"generate an image"}""",
        resultJson = """{"tools":["generate_image","generate_video"]}""",
    )

private val contextRecord =
    tcRecord(
        callId = "c-context",
        toolName = "read_context_reference",
        status = ToolCallStatus.FAILED,
        durationMs = 180L,
        summary = "Context reference: failed - reference not found",
        argumentsJson = """{"referenceId":"onboarding-flow"}""",
        resultJson = """{"error":"not found"}""",
        failureMessage = "Context reference not found: onboarding-flow",
    )

private val visionRecord =
    tcRecord(
        callId = "c-vision",
        toolName = "attached_image_inspect",
        durationMs = 2100L,
        summary = "Attached image: golden retriever puppy",
        detailJson = """{"imageName":"IMG_2041.jpg","question":"What breed is this dog?"}""",
        argumentsJson = """{"question":"What breed is this dog?"}""",
        resultJson = """{"description":"A golden retriever puppy sitting on grass."}""",
    )

private val xCompanionRecord =
    tcRecord(
        callId = "c-xcompanion",
        toolName = "x_user_tweets",
        durationMs = 950L,
        summary = "X user posts: sean - 2 posts",
        argumentsJson = """{"username":"sean","maxResults":10}""",
        resultJson = """{"tweets":[{"text":"Shipping the tool-call sheet today.","likes":42},{"text":"Golden review fix pass next.","likes":7}]}""",
    )

private val genericRecord =
    tcRecord(
        callId = "c-generic",
        toolName = "some_future_tool",
        durationMs = 500L,
        summary = "Some Future Tool: hello",
        argumentsJson = """{"input":"hello"}""",
        resultJson = """{"ok":true}""",
    )

private val failedRecord =
    tcRecord(
        callId = "c-failed",
        toolName = "web_search",
        status = ToolCallStatus.FAILED,
        durationMs = 1100L,
        summary = "Web search: failed - network timed out",
        argumentsJson = """{"query":"cats"}""",
        resultJson = """{"error":"network timed out"}""",
        failureMessage = "network timed out",
    )

private val cancelledRecord =
    tcRecord(
        callId = "c-cancelled",
        toolName = "web_search",
        status = ToolCallStatus.CANCELLED,
        durationMs = 250L,
        summary = "Searched the web for \"cats\"",
        argumentsJson = """{"query":"cats"}""",
    )

private val runningRecord =
    tcRecord(
        callId = "c-running",
        toolName = "web_search",
        status = ToolCallStatus.RUNNING,
        durationMs = null,
        summary = "Searched the web for \"cats\"",
        argumentsJson = """{"query":"cats"}""",
    )

@Composable
private fun ToolCallRowSample(wave: TranscriptSegmentUi.ToolCallsRow) {
    Column(
        modifier =
            Modifier
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp)
                .width(360.dp),
    ) {
        ToolCallSummaryRow(row = wave, onOpenSheet = {})
    }
}

@Composable
private fun ToolCallsSheetSample(
    wave: TranscriptSegmentUi.ToolCallsRow,
    expandedCallId: String? = null,
    rawOpenCallId: String? = null,
) {
    EnclaveStagedSheet(sheetShape = EnclaveThemeAccessor.shapes.toolCallSheetShape) {
        ToolCallsSheetContent(
            wave = wave,
            onDismiss = {},
            initialExpandedCallId = expandedCallId,
            initialRawOpenCallId = rawOpenCallId,
        )
    }
}

@Composable
private fun CompletedTurnSample() {
    val waveOne = waveOf(webSearchRecord, ordinal = 1)
    val waveTwo = waveOf(webExtractRecord, ordinal = 4)
    val message =
        ChatMessage(
            id = "assistant-turn",
            chatId = "chat-1",
            role = MessageRole.Assistant,
            content = ContentUi(text = ""),
            formattedTimestamp = "10:31 AM",
            transcriptSegments =
                listOf(
                    TranscriptSegmentUi.ThinkingBlock(
                        ordinal = 0,
                        text = "Plan the search.",
                        durationSeconds = 4L,
                    ),
                    waveOne,
                    TranscriptSegmentUi.AnswerBlock(ordinal = 2, text = "Found two good options."),
                    TranscriptSegmentUi.ThinkingBlock(
                        ordinal = 3,
                        text = "Read the best page.",
                        durationSeconds = 2L,
                    ),
                    waveTwo,
                    TranscriptSegmentUi.AnswerBlock(ordinal = 5, text = "Here is the summary."),
                ),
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
            isStreaming = false,
            isPreview = true,
            trailingStatusIndicator = null,
            onOpenToolCallsSheet = {},
            onOpenThinkingSheet = { _, _, _, _ -> },
        )
    }
}

@PreviewTest
@Preview(name = "ToolCalls Completed Turn Tonal Light", showBackground = true)
@Composable
fun ToolCallsCompletedTurnTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        CompletedTurnSample()
    }
}

@PreviewTest
@Preview(name = "ToolCalls Completed Turn Tonal Dark", showBackground = true)
@Composable
fun ToolCallsCompletedTurnTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        CompletedTurnSample()
    }
}

@PreviewTest
@Preview(name = "ToolCalls Sheet First Expanded Tonal Light", showBackground = true)
@Composable
fun ToolCallsSheetFirstExpandedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(webSearchRecord, failedRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Sheet First Expanded Tonal Dark", showBackground = true)
@Composable
fun ToolCallsSheetFirstExpandedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(webSearchRecord, failedRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Sheet Raw Open Tonal Light", showBackground = true)
@Composable
fun ToolCallsSheetRawOpenTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(webSearchRecord.copy(resultTruncated = true)), rawOpenCallId = "c-web")
    }
}

@PreviewTest
@Preview(name = "ToolCalls Sheet Raw Open Tonal Dark", showBackground = true)
@Composable
fun ToolCallsSheetRawOpenTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(webSearchRecord.copy(resultTruncated = true)), rawOpenCallId = "c-web")
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Running Tonal Light", showBackground = true)
@Composable
fun ToolCallsRowRunningTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallRowSample(wave = waveOf(runningRecord, webSearchRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Running Tonal Dark", showBackground = true)
@Composable
fun ToolCallsRowRunningTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallRowSample(wave = waveOf(runningRecord, webSearchRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Sheet Running Tonal Light", showBackground = true)
@Composable
fun ToolCallsSheetRunningTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(runningRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Sheet Running Tonal Dark", showBackground = true)
@Composable
fun ToolCallsSheetRunningTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(runningRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Sheet Cancelled Tonal Light", showBackground = true)
@Composable
fun ToolCallsSheetCancelledTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(cancelledRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Sheet Cancelled Tonal Dark", showBackground = true)
@Composable
fun ToolCallsSheetCancelledTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(cancelledRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Running Singular Tonal Light", showBackground = true)
@Composable
fun ToolCallsRowRunningSingularTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallRowSample(wave = waveOf(runningRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Running Singular Tonal Dark", showBackground = true)
@Composable
fun ToolCallsRowRunningSingularTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallRowSample(wave = waveOf(runningRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Performed Singular Tonal Light", showBackground = true)
@Composable
fun ToolCallsRowPerformedSingularTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallRowSample(wave = waveOf(webSearchRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Performed Singular Tonal Dark", showBackground = true)
@Composable
fun ToolCallsRowPerformedSingularTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallRowSample(wave = waveOf(webSearchRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row All Failed Tonal Light", showBackground = true)
@Composable
fun ToolCallsRowAllFailedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallRowSample(wave = waveOf(failedRecord, failedRecord.copy(callId = "c-failed-2")))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row All Failed Tonal Dark", showBackground = true)
@Composable
fun ToolCallsRowAllFailedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallRowSample(wave = waveOf(failedRecord, failedRecord.copy(callId = "c-failed-2")))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Mixed Tonal Light", showBackground = true)
@Composable
fun ToolCallsRowMixedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallRowSample(wave = waveOf(webSearchRecord, failedRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Mixed Tonal Dark", showBackground = true)
@Composable
fun ToolCallsRowMixedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallRowSample(wave = waveOf(webSearchRecord, failedRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Cancelled Tonal Light", showBackground = true)
@Composable
fun ToolCallsRowCancelledTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallRowSample(wave = waveOf(cancelledRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Cancelled Tonal Dark", showBackground = true)
@Composable
fun ToolCallsRowCancelledTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallRowSample(wave = waveOf(cancelledRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Running Failed Tonal Light", showBackground = true)
@Composable
fun ToolCallsRowRunningFailedTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallRowSample(wave = waveOf(runningRecord, failedRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Running Failed Tonal Dark", showBackground = true)
@Composable
fun ToolCallsRowRunningFailedTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallRowSample(wave = waveOf(runningRecord, failedRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Mixed Cancelled Tonal Light", showBackground = true)
@Composable
fun ToolCallsRowMixedCancelledTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallRowSample(wave = waveOf(webSearchRecord, cancelledRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Row Mixed Cancelled Tonal Dark", showBackground = true)
@Composable
fun ToolCallsRowMixedCancelledTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallRowSample(wave = waveOf(webSearchRecord, cancelledRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Reloaded Row Tonal Light", showBackground = true)
@Composable
fun ToolCallsReloadedRowTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallRowSample(wave = waveOf(
        tcRecord(
            callId = "c-web",
            toolName = "web_search",
            durationMs = 1200L,
            summary = "Searched the web for \"cats\" - 2 results",
            detailJson =
                """{"query":"cats","count":2,"results":[{"title":"All about cats","url":"https://example.com/cats"},{"title":"Cat care guide","url":"https://pets.example.org/guide"}]}""",
            argumentsJson = """{"query":"cats"}""",
            resultJson = """{"results":[{"title":"All about cats","url":"https://example.com/cats"}]}""",
        ),
    ))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Reloaded Row Tonal Dark", showBackground = true)
@Composable
fun ToolCallsReloadedRowTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallRowSample(wave = waveOf(
        tcRecord(
            callId = "c-web",
            toolName = "web_search",
            durationMs = 1200L,
            summary = "Searched the web for \"cats\" - 2 results",
            detailJson =
                """{"query":"cats","count":2,"results":[{"title":"All about cats","url":"https://example.com/cats"},{"title":"Cat care guide","url":"https://pets.example.org/guide"}]}""",
            argumentsJson = """{"query":"cats"}""",
            resultJson = """{"results":[{"title":"All about cats","url":"https://example.com/cats"}]}""",
        ),
    ))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Reloaded Sheet Tonal Light", showBackground = true)
@Composable
fun ToolCallsReloadedSheetTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(
        tcRecord(
            callId = "c-web",
            toolName = "web_search",
            durationMs = 1200L,
            summary = "Searched the web for \"cats\" - 2 results",
            detailJson =
                """{"query":"cats","count":2,"results":[{"title":"All about cats","url":"https://example.com/cats"},{"title":"Cat care guide","url":"https://pets.example.org/guide"}]}""",
            argumentsJson = """{"query":"cats"}""",
            resultJson = """{"results":[{"title":"All about cats","url":"https://example.com/cats"}]}""",
        ),
    ))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Reloaded Sheet Tonal Dark", showBackground = true)
@Composable
fun ToolCallsReloadedSheetTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(
        tcRecord(
            callId = "c-web",
            toolName = "web_search",
            durationMs = 1200L,
            summary = "Searched the web for \"cats\" - 2 results",
            detailJson =
                """{"query":"cats","count":2,"results":[{"title":"All about cats","url":"https://example.com/cats"},{"title":"Cat care guide","url":"https://pets.example.org/guide"}]}""",
            argumentsJson = """{"query":"cats"}""",
            resultJson = """{"results":[{"title":"All about cats","url":"https://example.com/cats"}]}""",
        ),
    ))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Web Search Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyWebSearchTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(webSearchRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Web Search Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyWebSearchTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(webSearchRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Web Extract Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyWebExtractTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(webExtractRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Web Extract Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyWebExtractTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(webExtractRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Artifact Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyArtifactTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(artifactRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Artifact Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyArtifactTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(artifactRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Media Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyMediaTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(mediaRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Media Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyMediaTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(mediaRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Media Video Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyMediaVideoTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(videoRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Media Video Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyMediaVideoTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(videoRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Media Music Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyMediaMusicTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(musicRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Media Music Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyMediaMusicTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(musicRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Coding Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyCodingTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(codingRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Coding Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyCodingTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(codingRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family X Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyXTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(xRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family X Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyXTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(xRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Memory Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyMemoryTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(memoryRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Memory Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyMemoryTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(memoryRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Discovery Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyDiscoveryTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(discoveryRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Discovery Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyDiscoveryTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(discoveryRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Context Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyContextTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(contextRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Context Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyContextTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(contextRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Vision Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyVisionTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(visionRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Vision Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyVisionTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(visionRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family XCompanion Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyXCompanionTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(xCompanionRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family XCompanion Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyXCompanionTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(xCompanionRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Generic Tonal Light", showBackground = true)
@Composable
fun ToolCallsFamilyGenericTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        ToolCallsSheetSample(wave = waveOf(genericRecord))
    }
}

@PreviewTest
@Preview(name = "ToolCalls Family Generic Tonal Dark", showBackground = true)
@Composable
fun ToolCallsFamilyGenericTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        ToolCallsSheetSample(wave = waveOf(genericRecord))
    }
}

@PreviewTest
@Preview(name = "LiveVoice Tool Banner Tonal Light", showBackground = true)
@Composable
fun LiveVoiceToolBannerTonalLightPreview() {
    EnclaveTheme(darkTheme = false) {
        Box(
        modifier =
            Modifier
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp)
                .width(360.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .enclaveSurface(
                        backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                        borderColor = enclaveBorderColor(),
                        withShadow = true,
                        shape = EnclaveThemeAccessor.shapes.panel,
                    ).padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            ToolCallBanner(banner = toolBannerUiFor("web_search"))
        }
    }
    }
}

@PreviewTest
@Preview(name = "LiveVoice Tool Banner Tonal Dark", showBackground = true)
@Composable
fun LiveVoiceToolBannerTonalDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        Box(
        modifier =
            Modifier
                .background(EnclaveThemeAccessor.colors.surfaceBase)
                .padding(16.dp)
                .width(360.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .enclaveSurface(
                        backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                        borderColor = enclaveBorderColor(),
                        withShadow = true,
                        shape = EnclaveThemeAccessor.shapes.panel,
                    ).padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            ToolCallBanner(banner = toolBannerUiFor("web_search"))
        }
    }
    }
}
