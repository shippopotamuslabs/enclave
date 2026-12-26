package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
fun EnclaveSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onOptionSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val borderColor = enclaveBorderColor()
    val trackPadding = 4.dp
    // Track radius from the theme spec (ENC-1052): the pill token, so
    // track and segment clamp to a full pill at 40dp/32dp heights.
    // Nested radius (UI_DESIGN_SPEC §2): segment radius = track radius
    // minus track padding, so selected corners follow the track.
    val trackCorner = EnclaveThemeAccessor.shapes.segmentedCorner
    val segmentShape =
        RoundedCornerShape(
            (trackCorner - trackPadding).coerceAtLeast(0.dp),
        )
    // Track (ENC-1149): surfaceContainerHighest reads visibly lighter than
    // the sheet/card surface in Dark (Surface3 on Surface1/sheet BgBase) and
    // stays a visible step darker than the white card in Light.
    Row(
        modifier =
            modifier
                .height(40.dp)
                .enclaveSurface(
                    backgroundColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    borderColor = borderColor,
                    withShadow = false,
                    shape = RoundedCornerShape(trackCorner),
                ).padding(trackPadding),
    ) {
        options.forEachIndexed { index, option ->
            val selected = index == selectedIndex
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(segmentShape)
                        .then(
                            if (selected) {
                                Modifier.background(MaterialTheme.colorScheme.primary, segmentShape)
                            } else {
                                Modifier
                            },
                        ).clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onOptionSelected(index) },
                        ).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color =
                        if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
