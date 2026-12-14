package com.browntowndev.enclave.feature.studio.components

import android.content.ClipData
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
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
import kotlinx.coroutines.launch

private val PromptHeaderVerticalPadding = 10.dp

private const val PROMPT_CLIP_LABEL = "Enclave Prompt"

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
    val clipboard = LocalClipboard.current
    val coroutineScope = rememberCoroutineScope()
    val borderColor = enclaveBorderColor()
    val glass = EnclaveThemeAccessor.glass
    val headerBackground =
        enclaveGlassBarColor(
            if (omitTopBorder) {
                EnclaveThemeAccessor.colors.surfaceRaised
            } else {
                EnclaveThemeAccessor.colors.surfaceSunken
            },
        )

    Box(
        modifier =
            modifier
                .zIndex(1f)
                .fillMaxWidth()
                .enclaveGlassEffect(glass.topBar)
                .then(
                    when {
                        omitTopBorder -> {
                            Modifier.enclaveSurfaceEdges(
                                backgroundColor = headerBackground,
                                borderColor = borderColor,
                                shape =
                                    RoundedCornerShape(
                                        topStart = 0.dp,
                                        topEnd = 0.dp,
                                        bottomStart = EnclaveThemeAccessor.shapes.extraSmallCorner,
                                        bottomEnd = EnclaveThemeAccessor.shapes.extraSmallCorner,
                                    ),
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
                    },
                ).animateContentSize()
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

            EnclaveSecondaryIconButton(
                onClick = {
                    coroutineScope.launch {
                        clipboard.setClipEntry(
                            ClipEntry(ClipData.newPlainText(PROMPT_CLIP_LABEL, prompt)),
                        )
                    }
                },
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
