package com.browntowndev.enclave.feature.chat.components.toolcalls

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ToolCallCardUi
import com.browntowndev.enclave.feature.chat.ToolCallDetailRowUi
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi
import com.browntowndev.enclave.feature.chat.mapping.ToolCallUiMapper

/** Accordion step (ENC-1197): tapping the expanded card collapses it; tapping another expands only that one. */
internal fun nextExpandedCallId(
    currentCallId: String?,
    tappedCallId: String,
): String? = if (currentCallId == tappedCallId) null else tappedCallId

/**
 * Sheet header subtext (ENC-1197 mockup pass): "This turn - N calls -
 * Xs total". The total segment drops when no call carries a duration
 * (for example a still-running wave).
 */
internal fun toolWaveHeaderSubtitle(calls: List<ToolCallCardUi>): String {
    val noun = if (calls.size == 1) "call" else "calls"
    val head = "This turn - ${calls.size} $noun"
    val totalMs = calls.mapNotNull { it.durationMs }.takeIf { it.isNotEmpty() }?.sum()
    val total = totalMs?.let { ToolCallUiMapper.formatToolDuration(it) }
    return if (total == null) head else "$head - $total total"
}

/** True when [subtitle] reads as a bare host (no spaces, contains a dot). */
internal fun isDomainLike(subtitle: String?): Boolean =
    subtitle != null && subtitle.contains('.') && subtitle.none { it.isWhitespace() }

/**
 * Square-avatar initials for a result row (ENC-1197 mockup pass):
 * presentation-only, derived from the row's own text — the first two
 * letters of a domain's first label, else the first letters of the
 * title's first two words.
 */
internal fun toolRowInitials(
    title: String,
    subtitle: String?,
): String {
    val host = subtitle
    if (host != null && isDomainLike(host)) {
        return host.substringBefore('.').take(2).uppercase()
    }
    val initials =
        title.split(Regex("\\s+")).mapNotNull { word ->
            word.firstOrNull()?.uppercaseChar()
        }.take(2)
    return initials.joinToString("").ifBlank { "?" }
}

/**
 * Bottom sheet for one tool-call wave (ENC-1197): 24dp top corners via the
 * spec token, drag handle from the shared sheet chrome, header "Tool
 * calls" with the wave count as subtext, one accordion card per call with
 * the first card expanded on open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToolCallsBottomSheet(
    wave: TranscriptSegmentUi.ToolCallsRow,
    onDismiss: () -> Unit,
) {
    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetShape = EnclaveThemeAccessor.shapes.toolCallSheetShape,
    ) {
        ToolCallsSheetContent(wave = wave, onDismiss = onDismiss)
    }
}

/**
 * Sheet body, split out so screenshot tests stage it inside the staged
 * sheet chrome (the live sheet records blank in the preview harness).
 * [initialExpandedCallId] and [initialRawOpenCallId] exist for those
 * fixtures; production opens with the first card expanded, raw closed.
 */
@Composable
internal fun ToolCallsSheetContent(
    wave: TranscriptSegmentUi.ToolCallsRow,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    initialExpandedCallId: String? = null,
    initialRawOpenCallId: String? = null,
) {
    var expandedCallId by remember(wave.ordinal) {
        mutableStateOf(initialExpandedCallId ?: wave.calls.firstOrNull()?.callId)
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Tool calls",
                    style = EnclaveThemeAccessor.spec.typography.toolCallSheetTitle,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
                Text(
                    text = toolWaveHeaderSubtitle(wave.calls),
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
            EnclaveIconButton(
                onClick = onDismiss,
                icon = Icons.Filled.Close,
                contentDescription = "Close",
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
        ) {
            wave.calls.forEachIndexed { index, card ->
                if (index > 0) Spacer(modifier = Modifier.height(8.dp))
                ToolCallCard(
                    card = card,
                    isExpanded = expandedCallId == card.callId,
                    rawInitiallyOpen = initialRawOpenCallId == card.callId,
                    onToggle = {
                        expandedCallId = nextExpandedCallId(expandedCallId, card.callId)
                    },
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun ToolCallCard(
    card: ToolCallCardUi,
    isExpanded: Boolean,
    rawInitiallyOpen: Boolean,
    onToggle: () -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(shapes.largeCorner))
                .background(colors.surfaceBase, RoundedCornerShape(shapes.largeCorner))
                .padding(14.dp),
    ) {
        ToolCallCardHeader(card = card, isExpanded = isExpanded, onToggle = onToggle)
        if (isExpanded) {
            ToolCallCardExpandedDetail(card = card, rawInitiallyOpen = rawInitiallyOpen)
        }
    }
}

@Composable
private fun ToolCallCardHeader(
    card: ToolCallCardUi,
    isExpanded: Boolean,
    onToggle: () -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
    val tint = toolTintColor(card.tintToken)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable { onToggle() },
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier =
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(shapes.toolCallCorner))
                    .background(tint.copy(alpha = 0.12f), RoundedCornerShape(shapes.toolCallCorner)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = toolIconVector(card.iconToken),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            ToolCallCardTitleLine(card = card)
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = card.summary,
                style = EnclaveThemeAccessor.spec.typography.toolCallCardSummary,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        card.durationText?.let { duration ->
            Text(
                text = duration,
                style = EnclaveThemeAccessor.spec.typography.toolCallDuration,
                color = colors.textMuted,
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        // Mockup grammar (ENC-1197): chevron-down expanded, chevron-right collapsed.
        Icon(
            imageVector = if (isExpanded) Icons.Filled.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = if (isExpanded) "Collapse tool call" else "Expand tool call",
            tint = colors.textMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** Title line (ENC-1197 mockup pass): bold title with the status pill beside it. */
@Composable
private fun ToolCallCardTitleLine(card: ToolCallCardUi) {
    val colors = EnclaveThemeAccessor.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = card.title,
            style = EnclaveThemeAccessor.spec.typography.toolCallCardTitle,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Spacer(modifier = Modifier.width(8.dp))
        ToolCallStatusChip(status = card.status)
    }
}

/** Section label for the preview box (ENC-1197 mockup pass). */
internal fun toolPreviewLabel(toolName: String): String =
    when {
        toolName.contains("artifact") -> "Document preview"
        toolName == "web_extract" -> "Extract"
        else -> "Preview"
    }

