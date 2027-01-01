package com.browntowndev.enclave.feature.chat.components.messagelist

import com.browntowndev.enclave.feature.chat.IndicatorState

/**
 * When interleaved transcript rows render thinking, the top thinking indicator is omitted.
 */
internal fun transcriptLayoutShowsTopThinkingIndicator(
    indicatorState: IndicatorState?,
    suppressDuplicateThoughtForHeader: Boolean,
): Boolean = (indicatorState is IndicatorState.Thinking) && !suppressDuplicateThoughtForHeader

/**
 * Engine loading / processing strips are fallbacks before transcript rows exist.
 * Once interleaved transcript segments are present, they own status UI.
 */
internal fun messageListShowsTopLevelStatusIndicator(
    indicatorState: IndicatorState?,
    hasTranscriptSegments: Boolean,
): Boolean {
    if (hasTranscriptSegments) return false
    return (indicatorState is IndicatorState.EngineLoading) || (indicatorState is IndicatorState.Processing)
}

/**
 * Once transcript rows exist, active processing/thinking status belongs after the latest transcript
 * segment so previous thinking and answer text do not move. A run that is still running (streaming
 * thought or running tool wave) already shows its live status in its collapsible (ENC-1479), so
 * the trailing strip stays hidden then and only fills the gaps between runs.
 */
internal fun transcriptLayoutShowsTrailingStatusIndicator(
    indicatorState: IndicatorState?,
    hasRunningActivity: Boolean,
): Boolean =
    when (indicatorState) {
        is IndicatorState.Processing -> !hasRunningActivity
        is IndicatorState.Thinking -> !hasRunningActivity
        else -> false
    }

/**
 * Aggregate "Thought for …" header above the assistant body is omitted when transcript segments
 * already carry per-chunk headers.
 */
internal fun transcriptLayoutShowsAggregateThoughtForHeader(
    indicatorState: IndicatorState?,
    suppressDuplicateThoughtForHeader: Boolean,
): Boolean {
    if ((indicatorState == null) || suppressDuplicateThoughtForHeader) return false
    val raw =
        when (indicatorState) {
            is IndicatorState.Generating -> indicatorState.thinkingData?.thinkingRaw
            is IndicatorState.Complete -> indicatorState.thinkingData?.thinkingRaw
            else -> null
        }
    return !raw.isNullOrBlank()
}
