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
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.ToolCallCardUi

@Composable
internal fun ToolCallRawSection(
    card: ToolCallCardUi,
    initiallyOpen: Boolean,
) {
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
    val typography = EnclaveThemeAccessor.spec.typography
    var isOpen by remember(card.callId) { mutableStateOf(initiallyOpen) }
    // Toggle on its own full-width sunken block (ENC-1197 golden review):
    // same surface treatment as the open ARGUMENTS / RESULT blocks below.
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(shapes.smallCorner))
                .background(colors.surfaceSunken, RoundedCornerShape(shapes.smallCorner))
                .clickable { isOpen = !isOpen }
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Raw call",
            style = typography.labelMedium,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = if (isOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
            contentDescription = if (isOpen) "Hide raw call" else "Show raw call",
            tint = colors.textMuted,
            modifier = Modifier.size(18.dp),
        )
    }
    if (isOpen) {
        Spacer(modifier = Modifier.height(8.dp))
        ToolCallSectionLabel(text = "ARGUMENTS")
        Spacer(modifier = Modifier.height(4.dp))
        ToolCallRawBlock(text = card.argumentsJson, truncated = card.argumentsTruncated)
        card.resultJson?.let { result ->
            Spacer(modifier = Modifier.height(8.dp))
            ToolCallSectionLabel(text = "RESULT")
            Spacer(modifier = Modifier.height(4.dp))
            ToolCallRawBlock(text = result, truncated = card.resultTruncated)
        }
    }
}

@Composable
internal fun ToolCallRawBlock(
    text: String,
    truncated: Boolean,
) {
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
    val typography = EnclaveThemeAccessor.spec.typography
    Column(modifier = Modifier.fillMaxWidth()) {
        ToolCallSunkenBlock(boundedScroll = true) {
            Text(
                text = text,
                style = typography.toolCallRawText,
                color = colors.textPrimary,
            )
        }
        if (truncated) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Truncated",
                style = typography.labelSmall,
                color = colors.textMuted,
            )
        }
    }
}

/** Muted uppercase section label shared by the sheet cards (ENC-1197 chomp fix). */
@Composable
internal fun ToolCallSectionLabel(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.toolCallFieldLabel,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
}

/**
 * Shared sunken rounded block for preview and raw payloads (ENC-1197 chomp
 * fix). Raw blocks scroll internally capped at 160dp; preview blocks size
 * to content. Same clip/background/padding in both cases.
 */
@Composable
internal fun ToolCallSunkenBlock(
    boundedScroll: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    val shapes = EnclaveThemeAccessor.shapes
    val shape = RoundedCornerShape(shapes.smallCorner)
    var blockModifier =
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceSunken, shape)
    if (boundedScroll) {
        blockModifier = blockModifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState())
    }
    Box(modifier = blockModifier.padding(10.dp)) { content() }
}
