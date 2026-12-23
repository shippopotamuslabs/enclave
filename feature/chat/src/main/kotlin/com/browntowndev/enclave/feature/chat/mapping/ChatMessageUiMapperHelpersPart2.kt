package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageTranscriptSegment
import com.browntowndev.enclave.domain.util.formatTimeOfDay
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.feature.chat.ThinkingDataUi

internal fun generatingIndicatorState(message: Message): IndicatorState =
    if (isAwaitingFirstToken(message)) {
        IndicatorState.Processing
    } else {
        IndicatorState.Generating(thinkingData = thinkingDataOrNull(message))
    }

internal fun isAwaitingFirstToken(message: Message): Boolean =
    message.content.text.isBlank() &&
        message.thinkingRaw.isNullOrBlank() &&
        !message.hasOpenThinkingTranscriptSegment()

internal fun thinkingDataOrNull(message: Message): ThinkingDataUi? {
    val raw = message.thinkingRaw
    val duration = aggregateThinkingDurationSeconds(message)
    if (raw.isNullOrBlank() || duration == null) return null
    return ThinkingDataUi(
        thinkingDurationSeconds = duration,
        thinkingRaw = raw,
        thinkingStartTime = message.thinkingStartTime ?: 0L,
    )
}

internal fun formatTimestamp(timestamp: Long?): String {
    if (timestamp == null || timestamp == 0L) return ""
    return formatTimeOfDay(timestamp)
}

internal fun Message.hasOpenThinkingTranscriptSegment(): Boolean {
    val last = transcriptSegments.lastOrNull() as? MessageTranscriptSegment.Thinking ?: return false
    return last.thinkingEndTime == null
}

internal fun thinkingIndicatorState(message: Message): IndicatorState.Thinking {
    val duration = aggregateThinkingDurationSeconds(message)
    return IndicatorState.Thinking(
        thinkingRaw = message.thinkingRaw ?: "",
        thinkingDurationSeconds = duration ?: 0L,
        thinkingStartTime = message.thinkingStartTime ?: 0L,
    )
}
