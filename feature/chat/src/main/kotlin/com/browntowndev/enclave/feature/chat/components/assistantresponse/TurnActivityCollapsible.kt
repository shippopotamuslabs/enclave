package com.browntowndev.enclave.feature.chat.components.assistantresponse

import kotlin.time.Duration.Companion.seconds
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.R
import com.browntowndev.enclave.feature.chat.components.DynamicThinkingAnimation
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.mapping.TurnActivityEntry
import com.browntowndev.enclave.feature.chat.mapping.TurnActivityLabel
import com.browntowndev.enclave.feature.chat.mapping.TurnActivitySummary
import com.browntowndev.enclave.feature.chat.mapping.activeTurnActivityEntry
import com.browntowndev.enclave.feature.chat.mapping.filesTouchedLabel
import com.browntowndev.enclave.feature.chat.mapping.finishedTurnActivityHeaderLabel
import com.browntowndev.enclave.feature.chat.mapping.liveTurnActivityHeaderLabel
import com.browntowndev.enclave.feature.chat.mapping.streamingThoughtEntryLabel
import com.browntowndev.enclave.feature.chat.mapping.thoughtEntryLabel
import com.browntowndev.enclave.feature.chat.mapping.toolsEntryLabel

private const val TURN_ACTIVITY_TOGGLE_ANIMATION_MILLIS = 200

/** Bulb-slot width shared by the header row and the tree indent (ENC-1446). */
private val bulbSlotWidth = 46.dp
private val treeStubWidth = 16.dp
private val headerVerticalPadding = 8.dp
private val bulbIconSize = 24.dp
private val treeStubGap = 8.dp

// Line starts one stub gap below the bulb icon: header padding + half the
// bulb box and icon (icon is centered) + the icon height + the gap.
private val treeLineTopOffset =
    headerVerticalPadding + bulbSlotWidth / 2 + bulbIconSize / 2 + treeStubGap

// Last stub sits at the center of its 48dp-min sub-row, 24dp above the bottom.
private val treeLineBottomInset = 24.dp

/**
 * The per-run activity collapsible (ENC-1446): a lightbulb header over one
 * run's thinking and tool waves in order. Every run starts collapsed
 * (ENC-1481): [live] only drives the header, which names the active entry
 * while the run is live (ENC-1463) and shows the aggregate label after it
 * finishes. The expanded state changes only on a user tap, so a live run
 * finishing never resets what the user chose. Sub-rows
 * open the existing thinking and tool-call sheets; no new detail surface
 * exists behind this row.
 */
internal data class TurnActivityCollapsibleArgs(
    val summary: TurnActivitySummary,
    val live: Boolean,
    val isPreview: Boolean,
    val onOpenToolCallsSheet: (TranscriptSegmentUi.ToolCallsRow) -> Unit,
    val onOpenThinkingSheet: (
        text: String,
        durationSeconds: Long?,
        streaming: Boolean,
        elapsedForComplete: Int,
    ) -> Unit,
    /**
     * Stable identity of this run's expanded state, remembered under this
     * key alone. Production passes a message-scoped key (message id plus
     * anchor ordinal) so LazyColumn slot reuse across messages cannot leak
     * one run's tap state into another run, and live transitions never
     * reset it.
     */
    val expandedStateKey: String,
    /** Fixture override for screenshot previews; production passes null and starts collapsed. */
    val initiallyExpanded: Boolean? = null,
    /**
     * Indicator start for a phase-live header (ENC-1483): when the turn
     * phase is Thinking but no thought segment streams yet (chunkless
     * reasoning gap after a wave), the header ticks from this start
     * instead of an active entry. Null in every other state.
     */
    val liveThinkingStartTimeMs: Long? = null,
)

@Composable
internal fun TurnActivityCollapsible(
    args: TurnActivityCollapsibleArgs,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(args.expandedStateKey) {
        mutableStateOf(args.initiallyExpanded ?: false)
    }
    // Keeps the tree line drawn for the whole exit animation, not only
    // while [expanded] is true: it drops one animation length after the
    // collapse starts, when the tree has finished shrinking away.
    var keepTreeLine by remember(args.expandedStateKey) {
        mutableStateOf(args.initiallyExpanded ?: false)
    }
    LaunchedEffect(expanded) {
        if (expanded) {
            keepTreeLine = true
        } else {
            delay(TURN_ACTIVITY_TOGGLE_ANIMATION_MILLIS.toLong())
            keepTreeLine = false
        }
    }
    val liveState =
        rememberLiveTurnActivityState(args.summary, args.live, args.isPreview, args.liveThinkingStartTimeMs)
    Box(modifier = modifier.fillMaxWidth()) {
        TurnActivityTreeLine(
            visible = expanded || keepTreeLine,
            modifier = Modifier.matchParentSize(),
        )
        Column {
            TurnActivityHeader(
                summary = args.summary,
                live = args.live,
                liveState = liveState,
                expanded = expanded,
                onToggle = { expanded = !expanded },
            )
            AnimatedVisibility(
                visible = expanded,
                enter =
                    expandVertically(tween(durationMillis = TURN_ACTIVITY_TOGGLE_ANIMATION_MILLIS)) +
                        fadeIn(tween(durationMillis = TURN_ACTIVITY_TOGGLE_ANIMATION_MILLIS)),
                exit =
                    shrinkVertically(tween(durationMillis = TURN_ACTIVITY_TOGGLE_ANIMATION_MILLIS)) +
                        fadeOut(tween(durationMillis = TURN_ACTIVITY_TOGGLE_ANIMATION_MILLIS)),
            ) {
                TurnActivityTree(
                    summary = args.summary,
                    isPreview = args.isPreview,
                    onOpenToolCallsSheet = args.onOpenToolCallsSheet,
                    onOpenThinkingSheet = args.onOpenThinkingSheet,
                    liveState = liveState,
                )
            }
        }
    }
}

/** Vertical tree line behind the header and sub-rows, while [visible]. */
@Composable
private fun TurnActivityTreeLine(
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    val border = EnclaveThemeAccessor.colors.borderSubtle
    Canvas(modifier = modifier) {
        val lineX = (bulbSlotWidth / 2).toPx()
        val startY = treeLineTopOffset.toPx()
        val endY = size.height - treeLineBottomInset.toPx()
        if (endY > startY) {
            drawLine(
                color = border,
                start = androidx.compose.ui.geometry.Offset(lineX, startY),
                end = androidx.compose.ui.geometry.Offset(lineX, endY),
                strokeWidth = 1.dp.toPx(),
            )
        }
    }
}

@Composable
private fun TurnActivityHeader(
    summary: TurnActivitySummary,
    live: Boolean,
    liveState: LiveTurnActivityState,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) { onToggle() }
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .padding(vertical = headerVerticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(bulbSlotWidth), contentAlignment = Alignment.Center) {
            // Live runs show the dynamic matrix in the bulb slot; finished
            // runs keep the lightbulb. Same 46dp slot either way, so the
            // header text never jumps. The matrix is a fixed 22dp canvas
            // centered in its slot, close to the 24dp bulb.
            if (live) {
                DynamicThinkingAnimation(modifier = Modifier.size(bulbSlotWidth))
            } else {
                Icon(
                    painter = painterResource(R.drawable.lightbulb),
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(bulbIconSize),
                )
            }
        }
        Spacer(modifier = Modifier.width(5.dp))
        if (live) {
            Text(
                text = liveTurnActivityHeaderLabel(liveState.activeEntry, liveState.elapsedSeconds),
                style = EnclaveThemeAccessor.spec.typography.chatIndicator,
                color = colors.textMuted,
            )
        } else {
            val filesLabel = filesTouchedLabel(summary.filesTouched)
            Text(
                text =
                    buildAnnotatedString {
                        append(finishedTurnActivityHeaderLabel(summary))
                        if (filesLabel != null) {
                            append("  ")
                            withStyle(SpanStyle(color = colors.textMuted, fontWeight = FontWeight.Normal)) {
                                append(filesLabel)
                            }
                        }
                    },
                style = EnclaveThemeAccessor.spec.typography.chatIndicator,
                color = colors.textPrimary,
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        TurnActivityChevron(expanded = expanded)
    }
}

@Composable
private fun TurnActivityChevron(expanded: Boolean) {
    val chevronRotation by
        animateFloatAsState(
            targetValue = if (expanded) 90f else 0f,
            animationSpec = tween(durationMillis = TURN_ACTIVITY_TOGGLE_ANIMATION_MILLIS),
            label = "turnActivityChevronRotation",
        )
    Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = EnclaveThemeAccessor.colors.textMuted,
        modifier =
            Modifier
                .size(18.dp)
                .graphicsLayer { rotationZ = chevronRotation },
    )
}

@Composable
private fun TurnActivityTree(
    summary: TurnActivitySummary,
    isPreview: Boolean,
    onOpenToolCallsSheet: (TranscriptSegmentUi.ToolCallsRow) -> Unit,
    onOpenThinkingSheet: (
        text: String,
        durationSeconds: Long?,
        streaming: Boolean,
        elapsedForComplete: Int,
    ) -> Unit,
    liveState: LiveTurnActivityState = LiveTurnActivityState(),
) {
    Column {
        summary.entries.forEach { entry ->
            key(entry.ordinal) {
                when (entry) {
                    is TurnActivityEntry.Thought ->
                        ThoughtActivitySubRow(
                            entry = entry,
                            isPreview = isPreview,
                            onOpenThinkingSheet = onOpenThinkingSheet,
                            sharedElapsedSeconds =
                                if (entry.ordinal == liveState.sharedStreamingThoughtOrdinal) {
                                    liveState.elapsedSeconds
                                } else {
                                    null
                                },
                        )
                    is TurnActivityEntry.Tools ->
                        ToolsActivitySubRow(
                            entry = entry,
                            onOpenToolCallsSheet = onOpenToolCallsSheet,
                        )
                }
            }
        }
    }
}

@Composable
private fun ThoughtActivitySubRow(
    entry: TurnActivityEntry.Thought,
    isPreview: Boolean,
    onOpenThinkingSheet: (
        text: String,
        durationSeconds: Long?,
        streaming: Boolean,
        elapsedForComplete: Int,
    ) -> Unit,
    sharedElapsedSeconds: Int? = null,
) {
    // When the collapsible hoisted the ticker for this same entry, the
    // shared elapsed wins and this row starts no ticker of its own (the
    // null entry below launches no effect); otherwise it tickers as before.
    val ownElapsedSeconds =
        rememberStreamingThoughtElapsed(
            if (sharedElapsedSeconds == null) entry else null,
            isPreview,
        )
    val elapsedSeconds = sharedElapsedSeconds ?: ownElapsedSeconds
    val label =
        if (entry.isStreaming) {
            streamingThoughtEntryLabel(elapsedSeconds)
        } else {
            thoughtEntryLabel(entry)
        }
    val duration =
        (entry.durationSeconds ?: 0L).toInt().coerceAtLeast(0)
    ActivitySubRow(
        label = label,
        onClick = {
            onOpenThinkingSheet(
                entry.text,
                if (entry.isStreaming) null else entry.durationSeconds,
                entry.isStreaming,
                if (entry.isStreaming) 0 else duration,
            )
        },
    )
}

@Composable
private fun ToolsActivitySubRow(
    entry: TurnActivityEntry.Tools,
    onOpenToolCallsSheet: (TranscriptSegmentUi.ToolCallsRow) -> Unit,
) {
    ActivitySubRow(label = toolsEntryLabel(entry), onClick = { onOpenToolCallsSheet(entry.wave) })
}

@Composable
private fun ActivitySubRow(
    label: TurnActivityLabel,
    onClick: () -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    val border = colors.borderSubtle
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button) { onClick() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(bulbSlotWidth / 2))
        Box(
            modifier =
                Modifier
                    .width(treeStubWidth)
                    .heightIn(min = 1.dp)
                    .background(border),
        )
        Spacer(modifier = Modifier.width(treeStubGap))
        Text(
            text =
                buildAnnotatedString {
                    withStyle(SpanStyle(color = colors.textMuted)) { append(label.lead) }
                    if (label.emphasis.isNotEmpty()) {
                        append(" ")
                        withStyle(SpanStyle(color = colors.textPrimary, fontWeight = FontWeight.SemiBold)) {
                            append(label.emphasis)
                        }
                    }
                    if (label.detail != null) {
                        append("  ")
                        val detailColor: Color =
                            when {
                                label.detailIsError -> colors.error
                                label.detailIsRunning -> colors.accent
                                else -> colors.textMuted
                            }
                        withStyle(SpanStyle(color = detailColor)) { append(label.detail) }
                    }
                },
            style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.textMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * What the live header and tree share (ENC-1463): the active entry, its
 * elapsed seconds, and the ordinal of the streaming thought that owns
 * the hoisted ticker. All defaults mean "nothing is live".
 */
private data class LiveTurnActivityState(
    val activeEntry: TurnActivityEntry? = null,
    val elapsedSeconds: Int = 0,
    val sharedStreamingThoughtOrdinal: Int? = null,
)

/**
 * One ticker for the active streaming thought (ENC-1463): hoisted here so
 * the live header and that thought's sub-row share the same elapsed value
 * instead of running two tickers for the same entry. Null-safe: with no
 * active thought the tick returns 0 and starts no effect.
 */
@Composable
private fun rememberLiveTurnActivityState(
    summary: TurnActivitySummary,
    live: Boolean,
    isPreview: Boolean,
    fallbackThinkingStartTimeMs: Long?,
): LiveTurnActivityState {
    val activeEntry = if (live) activeTurnActivityEntry(summary) else null
    val activeThoughtEntry = activeEntry as? TurnActivityEntry.Thought
    val elapsedSeconds =
        rememberStreamingThoughtElapsed(
            activeThoughtEntry,
            isPreview,
            if (activeThoughtEntry == null) fallbackThinkingStartTimeMs else null,
        )
    return LiveTurnActivityState(
        activeEntry = activeEntry,
        elapsedSeconds = elapsedSeconds,
        sharedStreamingThoughtOrdinal = activeThoughtEntry?.ordinal,
    )
}

/**
 * Live tick for a streaming thought, as the retired live row did. A null
 * or finished [entry] returns 0 and starts no ticker unless
 * [fallbackStartMs] supplies an indicator start (ENC-1483), so callers can
 * hoist this unconditionally and pass the active thought only.
 */
@Composable
private fun rememberStreamingThoughtElapsed(
    entry: TurnActivityEntry.Thought?,
    isPreview: Boolean,
    fallbackStartMs: Long? = null,
): Int {
    val streamingEntry = entry?.takeIf { it.isStreaming }
    // Phase-live fallback (ENC-1483): no streaming entry in a chunkless
    // gap, so the tick bases on the indicator start instead.
    val startMs = streamingEntry?.thinkingStartTimeMs ?: fallbackStartMs
    val tickerKey: Any = streamingEntry?.ordinal ?: "indicator"
    // Seed from the start synchronously (ENC-1484): the effect below only
    // runs after composition, so a zero seed rendered "Thinking 0s" for
    // the first frame of every new ticker key — a new thought segment,
    // or the switch to the phase-live indicator start in a gap.
    var elapsedSeconds by remember(tickerKey, startMs) {
        mutableIntStateOf(
            if (startMs != null && startMs > 0L && !isPreview) {
                ((System.currentTimeMillis() - startMs) / 1000).toInt().coerceAtLeast(0)
            } else {
                0
            },
        )
    }
    if (startMs != null && startMs > 0L && !isPreview) {
        LaunchedEffect(tickerKey, startMs) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - startMs) / 1000).toInt()
                delay(1.seconds)
            }
        }
    }
    return elapsedSeconds
}
