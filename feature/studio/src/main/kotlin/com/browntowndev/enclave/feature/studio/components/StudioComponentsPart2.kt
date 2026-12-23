package com.browntowndev.enclave.feature.studio.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.studio.StudioAspectRatioUi

private fun aspectRatioValue(ratio: StudioAspectRatioUi): Float =
    when (ratio) {
        StudioAspectRatioUi.ONE_ONE -> 1f
        StudioAspectRatioUi.THREE_FOUR -> 3f / 4f
        StudioAspectRatioUi.FOUR_THREE -> 4f / 3f
        StudioAspectRatioUi.NINE_SIXTEEN -> 9f / 16f
        StudioAspectRatioUi.SIXTEEN_NINE -> 16f / 9f
        StudioAspectRatioUi.TWO_THREE -> 2f / 3f
        StudioAspectRatioUi.THREE_TWO -> 3f / 2f
        StudioAspectRatioUi.TWENTY_ONE_NINE -> 21f / 9f
        StudioAspectRatioUi.FIVE_FOUR -> 5f / 4f
    }

@Composable
fun AspectRatioSelector(
    selected: StudioAspectRatioUi,
    options: List<StudioAspectRatioUi>,
    onSelected: (StudioAspectRatioUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { ratio ->
            AspectRatioOption(
                ratio = ratio,
                isSelected = selected == ratio,
                onSelected = onSelected,
            )
        }
    }
}

@Composable
private fun aspectRatioFill(isSelected: Boolean): Color =
    if (isSelected) {
        EnclaveThemeAccessor.colors.textPrimary
    } else {
        EnclaveThemeAccessor.colors.textMuted.copy(alpha = 0.3f)
    }

private fun aspectRatioBorderWidth(isSelected: Boolean): androidx.compose.ui.unit.Dp =
    if (isSelected) 2.dp else 0.dp

@Composable
private fun aspectRatioBorderColor(isSelected: Boolean): Color =
    if (isSelected) EnclaveThemeAccessor.colors.accent else Color.Transparent

@Composable
private fun aspectRatioLabelColor(isSelected: Boolean): Color =
    if (isSelected) {
        EnclaveThemeAccessor.colors.textPrimary
    } else {
        EnclaveThemeAccessor.colors.textMuted
    }

private fun aspectRatioLabelWeight(isSelected: Boolean): FontWeight =
    if (isSelected) FontWeight.Bold else FontWeight.Normal

@Composable
private fun AspectRatioOption(
    ratio: StudioAspectRatioUi,
    isSelected: Boolean,
    onSelected: (StudioAspectRatioUi) -> Unit,
) {
    val ratioValue = aspectRatioValue(ratio)
    Column(
        modifier =
            Modifier
                .clickable { onSelected(ratio) }
                .width(IntrinsicSize.Min),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .height(48.dp)
                    .width(48.dp * ratioValue.coerceAtLeast(0.5f).coerceAtMost(2f))
                    .clip(EnclaveThemeAccessor.shapes.panel)
                    .background(
                        color = aspectRatioFill(isSelected),
                    ).border(
                        width = aspectRatioBorderWidth(isSelected),
                        color = aspectRatioBorderColor(isSelected),
                        shape = EnclaveThemeAccessor.shapes.thumbnailCorner,
                    ),
        )
        Text(
            text = ratio.ratio,
            style = EnclaveThemeAccessor.spec.typography.labelSmall,
            color = aspectRatioLabelColor(isSelected),
            fontWeight = aspectRatioLabelWeight(isSelected),
        )
    }
}
