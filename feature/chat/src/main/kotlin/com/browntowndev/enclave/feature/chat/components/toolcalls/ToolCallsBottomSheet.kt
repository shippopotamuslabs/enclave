package com.browntowndev.enclave.feature.chat.components.toolcalls

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ToolCallCardUi
import com.browntowndev.enclave.feature.chat.ToolCallStatusUi
import com.browntowndev.enclave.feature.chat.TranscriptSegmentUi

/** Accordion step (ENC-1197): tapping the expanded card collapses it; tapping another expands only that one. */
internal fun nextExpandedCallId(
    currentCallId: String?,
    tappedCallId: String,
): String? = if (currentCallId == tappedCallId) null else tappedCallId

/** Wave count subtext for the sheet header (ENC-1197). */
internal fun toolWaveCountText(callCount: Int): String =
    if (callCount == 1) "1 tool call" else "$callCount tool calls"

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
                    text = toolWaveCountText(wave.calls.size),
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
            Text(
                text = card.title,
                style = EnclaveThemeAccessor.spec.typography.toolCallCardTitle,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
        ToolCallCardTrailing(card = card)
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = if (isExpanded) "Collapse tool call" else "Expand tool call",
            tint = colors.textMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun ToolCallCardTrailing(card: ToolCallCardUi) {
    val colors = EnclaveThemeAccessor.colors
    Column(horizontalAlignment = Alignment.End) {
        ToolCallStatusChip(status = card.status)
        card.durationText?.let { duration ->
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = duration,
                style = EnclaveThemeAccessor.spec.typography.toolCallDuration,
                color = colors.textMuted,
            )
        }
    }
}

/**
 * Expanded detail (ENC-1197 golden review): fields, result rows, and the
 * extract preview group on one sunken sub-surface inside the card
 * (`surfaceSunken`), so the card reads card → detail panel → raw block.
 * The Raw toggle sits below the panel on its own sunken block.
 */
@Composable
private fun ToolCallCardExpandedDetail(
    card: ToolCallCardUi,
    rawInitiallyOpen: Boolean,
) {
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
    val typography = EnclaveThemeAccessor.spec.typography
    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(12.dp))
        if (card.fields.isNotEmpty() || card.rows.isNotEmpty() || card.previewText != null) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(shapes.smallCorner))
                        .background(colors.surfaceSunken, RoundedCornerShape(shapes.smallCorner))
                        .padding(12.dp),
            ) {
                card.fields.forEach { field ->
                    ToolCallSectionLabel(text = field.label.uppercase())
                    Text(
                        text = field.value,
                        style = typography.toolCallFieldValue,
                        color = colors.textPrimary,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                ToolCallCardRows(card = card)
                ToolCallCardPreview(card = card)
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
        ToolCallRawSection(card = card, initiallyOpen = rawInitiallyOpen)
    }
}

/** Each result is its own row on the sunken panel: title primary, domain muted below it. */
@Composable
private fun ToolCallCardRows(card: ToolCallCardUi) {
    if (card.rows.isEmpty()) return
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    ToolCallSectionLabel(text = "RESULTS")
    Spacer(modifier = Modifier.height(4.dp))
    card.rows.forEachIndexed { index, row ->
        if (index > 0) Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = row.title,
            style = typography.toolCallFieldValue,
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        row.subtitle?.let { subtitle ->
            Text(
                text = subtitle,
                style = typography.bodySmall,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
}

@Composable
private fun ToolCallCardPreview(card: ToolCallCardUi) {
    val preview = card.previewText ?: return
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    ToolCallSectionLabel(text = "PREVIEW")
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = preview,
        style = typography.bodySmall,
        color = colors.textPrimary,
    )
}

