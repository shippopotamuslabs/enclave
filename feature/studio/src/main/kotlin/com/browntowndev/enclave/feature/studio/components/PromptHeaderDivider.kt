package com.browntowndev.enclave.feature.studio.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveGlassBarColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveGlassEffect
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurfaceEdges
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.util.rememberCopyToClipboard

private val PromptHeaderVerticalPadding = 10.dp

@Composable
private fun promptHeaderSurfaceModifier(
    omitTopBorder: Boolean,
    showSectionDivider: Boolean,
    borderColor: androidx.compose.ui.graphics.Color,
): Modifier {
    val headerBackground =
        enclaveGlassBarColor(
            if (omitTopBorder) {
                EnclaveThemeAccessor.colors.surfaceRaised
            } else {
                EnclaveThemeAccessor.colors.surfaceSunken
            },
        )
    return when {
        omitTopBorder -> {
            Modifier.enclaveSurfaceEdges(
                backgroundColor = headerBackground,
                borderColor = borderColor,
                shape = EnclaveThemeAccessor.shapes.promptHeaderShape,
                drawTop = false,
                drawBottom = true,
                drawStart = true,
                drawEnd = true,
                outlined = true,
            )
        }
        showSectionDivider -> {
            Modifier.enclaveSurfaceEdges(
                backgroundColor = headerBackground,
                borderColor = borderColor,
                drawBottom = false,
                drawStart = false,
                drawEnd = false,
                outlined = true,
            )
        }
        else -> {
            Modifier.enclaveSurface(
                backgroundColor = headerBackground,
                borderColor = borderColor,
                withShadow = false,
                outlined = true,
            )
        }
    }
}

@Composable
private fun RowScope.PromptHeaderTextBox(
    prompt: String,
    expanded: Boolean,
) {
    Box(
        modifier =
            Modifier
                .weight(1f)
                .then(
                    if (expanded) {
                        Modifier
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState())
                    } else {
                        Modifier
                    },
                ),
    ) {
        Text(
            text = prompt,
            style = EnclaveThemeAccessor.spec.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = if (expanded) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ENC-1439 keep (LongParameterList): public component whose isExpanded/onExpandedChange pair is the standard controlled-state Compose API; grouping the layout flags would obscure its 4 call sites including screenshot tests.
@Suppress("LongParameterList")
@Composable
fun PromptHeaderDivider(
    prompt: String,
    isExpanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    omitTopBorder: Boolean = false,
    showSectionDivider: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var localIsExpanded by rememberSaveable { mutableStateOf(false) }
    val expanded = isExpanded ?: localIsExpanded
    val updateExpanded = onExpandedChange ?: { value -> localIsExpanded = value }
    val copyToClipboard = rememberCopyToClipboard("Enclave Prompt")
    val borderColor = enclaveBorderColor()
    val glass = EnclaveThemeAccessor.glass
    val surfaceModifier =
        promptHeaderSurfaceModifier(
            omitTopBorder = omitTopBorder,
            showSectionDivider = showSectionDivider,
            borderColor = borderColor,
        )

    Box(
        modifier =
            modifier
                .zIndex(1f)
                .fillMaxWidth()
                .enclaveGlassEffect(glass.topBar)
                .then(surfaceModifier)
                .animateContentSize()
                .then(if (!expanded) Modifier.clickable { updateExpanded(true) } else Modifier),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = EnclaveThemeAccessor.screenHorizontalPadding,
                        vertical = PromptHeaderVerticalPadding,
                    ),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            PromptHeaderTextBox(prompt = prompt, expanded = expanded)

            EnclaveSecondaryIconButton(
                onClick = { copyToClipboard(prompt) },
                icon = Icons.Default.ContentCopy,
                contentDescription = "Copy prompt",
                size = EnclaveThemeAccessor.iconTileSize,
            )

            EnclaveSecondaryIconButton(
                onClick = { updateExpanded(!expanded) },
                icon = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Collapse" else "Expand",
                size = EnclaveThemeAccessor.iconTileSize,
                iconTint = EnclaveThemeAccessor.colors.textPrimary,
            )
        }
    }
}
