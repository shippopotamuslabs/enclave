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
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.mapping.TurnActivityEntry
import com.browntowndev.enclave.feature.chat.mapping.TurnActivityLabel
import com.browntowndev.enclave.feature.chat.mapping.TurnActivitySummary
import com.browntowndev.enclave.feature.chat.mapping.filesTouchedLabel
import com.browntowndev.enclave.feature.chat.mapping.finishedTurnActivityHeaderLabel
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
 * run's thinking and tool waves in order. Live runs start expanded
 * under a "Thinking" header; finished turns start collapsed under the
 * aggregate header. Sub-rows open the existing thinking and tool-call
 * sheets; no new detail surface exists behind this row.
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
    /** Fixture override for screenshot previews; production derives from [live]. */
    val initiallyExpanded: Boolean? = null,
)

@Composable
internal fun TurnActivityCollapsible(
    args: TurnActivityCollapsibleArgs,
    modifier: Modifier = Modifier,
) {
    val firstOrdinal = args.summary.entries.first().ordinal
    var expanded by remember(firstOrdinal, args.live) {
        mutableStateOf(args.initiallyExpanded ?: args.live)
    }
    // Keeps the tree line drawn for the whole exit animation, not only
    // while [expanded] is true: it drops one animation length after the
    // collapse starts, when the tree has finished shrinking away.
    var keepTreeLine by remember(firstOrdinal, args.live) {
        mutableStateOf(args.initiallyExpanded ?: args.live)
    }
    LaunchedEffect(expanded) {
        if (expanded) {
            keepTreeLine = true
        } else {
            delay(TURN_ACTIVITY_TOGGLE_ANIMATION_MILLIS.toLong())
            keepTreeLine = false
        }
    }
    val border = EnclaveThemeAccessor.colors.borderSubtle
    Box(modifier = modifier.fillMaxWidth()) {
        if (expanded || keepTreeLine) {
            Canvas(modifier = Modifier.matchParentSize()) {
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
        Column {
            TurnActivityHeader(
                summary = args.summary,
                live = args.live,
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
                )
            }
        }
    }
}

@Composable
private fun TurnActivityHeader(
    summary: TurnActivitySummary,
    live: Boolean,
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
            Icon(
                painter = painterResource(R.drawable.lightbulb),
                contentDescription = null,
                tint = colors.textMuted,
                modifier = Modifier.size(bulbIconSize),
            )
        }
        Spacer(modifier = Modifier.width(5.dp))
        if (live) {
            Text(
                text = "Thinking",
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
) {
    val elapsedSeconds = rememberStreamingThoughtElapsed(entry, isPreview)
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

/** Live tick for a streaming thought sub-row, as the retired live row did. */
@Composable
private fun rememberStreamingThoughtElapsed(
    entry: TurnActivityEntry.Thought,
    isPreview: Boolean,
): Int {
    val startMs = entry.thinkingStartTimeMs ?: 0L
    var elapsedSeconds by remember(entry.ordinal, startMs) { mutableIntStateOf(0) }
    if (entry.isStreaming && startMs > 0L && !isPreview) {
        LaunchedEffect(entry.ordinal, startMs) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - startMs) / 1000).toInt()
                delay(1.seconds)
            }
        }
    }
    return elapsedSeconds
}
