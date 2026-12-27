package com.browntowndev.enclave.feature.chat.components.toolcalls

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ToolCallCardUi
import com.browntowndev.enclave.feature.chat.ToolCallDetailRowUi

/**
 * Expanded detail (ENC-1197 golden review): fields, result rows, and the
 * extract preview group on one sunken sub-surface inside the card
 * (`surfaceSunken`), so the card reads card → detail panel → raw block.
 * The Raw card sits below the panel and contains its toggle and payload.
 */
@Composable
internal fun ToolCallCardExpandedDetail(
    card: ToolCallCardUi,
    rawInitiallyOpen: Boolean,
) {
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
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
                ToolCallCardFields(card = card)
                ToolCallCardRows(card = card)
                ToolCallCardPreview(card = card)
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
        ToolCallRawSection(card = card, initiallyOpen = rawInitiallyOpen)
    }
}

/** Hairline row divider inside the sunken detail panel (ENC-1197 mockup pass). */
@Composable
private fun ToolCallDetailDivider() {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(EnclaveThemeAccessor.colors.borderSubtle),
    )
}

/**
 * Label/value fields (ENC-1197 mockup pass): sentence-case muted label in
 * a fixed left column, value beside it, hairline between rows.
 */
@Composable
private fun ToolCallCardFields(card: ToolCallCardUi) {
    if (card.fields.isEmpty()) return
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    card.fields.forEachIndexed { index, field ->
        if (index > 0) {
            Spacer(modifier = Modifier.height(6.dp))
            ToolCallDetailDivider()
            Spacer(modifier = Modifier.height(6.dp))
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = field.label,
                style = typography.toolCallFieldLabel,
                color = colors.textMuted,
                modifier = Modifier.width(104.dp),
            )
            Text(
                text = field.value,
                style = typography.toolCallFieldValue,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
}

/** True when every row carries tabular labels and a non-domain value (ENC-1197 mockup pass). */
private fun List<ToolCallDetailRowUi>.isTabular(): Boolean =
    isNotEmpty() &&
        all { it.valueLabel != null && !isDomainLike(it.subtitle) }

/**
 * Result rows (ENC-1197 mockup pass): tabular payloads render a headed
 * two-column output table; every other row is its own raised card on the
 * sunken panel with an initials avatar, bold title, and domain pill.
 */
@Composable
private fun ToolCallCardRows(card: ToolCallCardUi) {
    if (card.rows.isEmpty()) return
    ToolCallSectionLabel(text = if (card.rows.isTabular()) "Output" else "Top results")
    Spacer(modifier = Modifier.height(6.dp))
    if (card.rows.isTabular()) {
        ToolCallCardTabularRows(card.rows)
    } else {
        card.rows.forEachIndexed { index, row ->
            if (index > 0) Spacer(modifier = Modifier.height(8.dp))
            ToolCallResultRowCard(row = row)
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
}

@Composable
private fun ToolCallCardTabularRows(rows: List<ToolCallDetailRowUi>) {
    val colors = EnclaveThemeAccessor.colors
    val typography = EnclaveThemeAccessor.spec.typography
    val titleLabel = rows.firstOrNull()?.titleLabel
    val valueLabel = rows.firstOrNull()?.valueLabel
    if (titleLabel != null && valueLabel != null) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = titleLabel,
                style = typography.toolCallFieldLabel,
                color = colors.textMuted,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueLabel,
                style = typography.toolCallFieldLabel,
                color = colors.textMuted,
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        ToolCallDetailDivider()
    }
    rows.forEachIndexed { index, row ->
        if (index > 0) {
            Spacer(modifier = Modifier.height(6.dp))
            ToolCallDetailDivider()
            Spacer(modifier = Modifier.height(6.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = row.title,
                style = typography.toolCallFieldValue,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            row.subtitle?.let { value ->
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = value,
                    style = typography.toolCallFieldValue.copy(fontFeatureSettings = "tnum"),
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ToolCallResultRowCard(row: ToolCallDetailRowUi) {
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
    val typography = EnclaveThemeAccessor.spec.typography
    val shape = RoundedCornerShape(shapes.smallCorner)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.surfaceRaised, shape)
                .padding(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        ToolCallResultAvatar(row = row)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.title,
                style = typography.toolCallFieldValue.copy(fontWeight = FontWeight.Medium),
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = row.subtitle
            if (isDomainLike(subtitle) && subtitle != null) {
                Spacer(modifier = Modifier.height(4.dp))
                ToolCallDomainPill(domain = subtitle)
            } else if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = typography.bodySmall,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        row.subtitle?.takeIf { !isDomainLike(it) && row.valueLabel != null }?.let { value ->
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = value,
                style = typography.toolCallFieldValue.copy(fontFeatureSettings = "tnum"),
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Small square initials avatar at the head of a result row card (ENC-1197 mockup pass). */
@Composable
private fun ToolCallResultAvatar(row: ToolCallDetailRowUi) {
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
    val typography = EnclaveThemeAccessor.spec.typography
    val shape = RoundedCornerShape(shapes.extraSmallCorner)
    Box(
        modifier =
            Modifier
                .size(32.dp)
                .clip(shape)
                .background(colors.surfaceSunken, shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = toolRowInitials(row.title, row.subtitle),
            style = typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = colors.textPrimary,
        )
    }
}

/**
 * Domain pill under a result title (ENC-1197 mockup pass): darkest canvas
 * role with hairline border — the mockup's black pill in dark, a bordered
 * pale pill in light.
 */
@Composable
private fun ToolCallDomainPill(domain: String) {
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
    val typography = EnclaveThemeAccessor.spec.typography
    Box(
        modifier =
            Modifier
                .clip(shapes.pillShape)
                .background(colors.surfaceBase, shapes.pillShape)
                .border(1.dp, colors.borderSubtle, shapes.pillShape)
                .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = domain,
            style = typography.toolCallChipLabel,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ToolCallCardPreview(card: ToolCallCardUi) {
    val preview = card.previewText ?: return
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
    val typography = EnclaveThemeAccessor.spec.typography
    ToolCallSectionLabel(text = toolPreviewLabel(card.toolName))
    Spacer(modifier = Modifier.height(6.dp))
    // Third depth level inside the sunken panel (ENC-1197 mockup pass):
    // bordered raised box around the extract / document preview text.
    val shape = RoundedCornerShape(shapes.smallCorner)
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.surfaceRaised, shape)
                .border(1.dp, colors.borderSubtle, shape)
                .padding(10.dp),
    ) {
        Text(
            text = preview,
            style = typography.bodySmall,
            color = colors.textPrimary,
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
}

/** Section label for the preview box (ENC-1197 mockup pass). */
