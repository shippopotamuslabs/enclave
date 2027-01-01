package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
fun EnclaveSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onOptionSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    EnclaveSegmentedControl(
        options = options.map { EnclaveSegmentOption(label = it) },
        selectedIndex = selectedIndex,
        onOptionSelected = onOptionSelected,
        modifier = modifier,
    )
}

@JvmName("EnclaveSegmentedControlWithOptions")
@Composable
fun EnclaveSegmentedControl(
    options: List<EnclaveSegmentOption>,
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
    val segmentShape = RoundedCornerShape((trackCorner - trackPadding).coerceAtLeast(0.dp))
    // Track (ENC-1149): surfaceContainerHighest reads visibly lighter than
    // the sheet/card surface in Dark (Surface3 on Surface1/sheet BgBase) and
    // stays a visible step darker than the white card in Light.
    Row(
        modifier =
            modifier
                .height(40.dp)
                .selectableGroup()
                .enclaveSurface(
                    backgroundColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    borderColor = borderColor,
                    withShadow = false,
                    shape = RoundedCornerShape(trackCorner),
                ).padding(trackPadding),
    ) {
        options.forEachIndexed { index, option ->
            SegmentedControlItem(
                option = option,
                selected = index == selectedIndex,
                shape = segmentShape,
                onClick = { onOptionSelected(index) },
            )
        }
    }
}

@Composable
private fun RowScope.SegmentedControlItem(
    option: EnclaveSegmentOption,
    selected: Boolean,
    shape: Shape,
    onClick: () -> Unit,
) {
    val contentColor =
        if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    val backgroundModifier =
        if (selected) Modifier.background(MaterialTheme.colorScheme.primary, shape) else Modifier
    Box(
        modifier =
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(shape)
                .then(backgroundModifier)
                .selectable(
                    selected = selected,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Tab,
                    onClick = onClick,
                ).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        SegmentContent(option = option, selected = selected, contentColor = contentColor)
    }
}

@Composable
private fun SegmentContent(
    option: EnclaveSegmentOption,
    selected: Boolean,
    contentColor: Color,
) {
    val icon = option.icon
    Row(
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = contentColor,
            )
        }
        SegmentLabel(label = option.label, selected = selected, contentColor = contentColor)
        option.trailingChipLabel?.let { chipLabel ->
            SegmentTrailingChip(label = chipLabel, selected = selected)
        }
    }
}

@Composable
private fun SegmentTrailingChip(
    label: String,
    selected: Boolean,
) {
    val chipBackground =
        if (selected) {
            MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.20f)
        } else {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
        }
    val chipContentColor =
        if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
    Box(
        modifier =
            Modifier
                .clip(EnclaveThemeAccessor.shapes.pillShape)
                .background(chipBackground, EnclaveThemeAccessor.shapes.pillShape)
                .padding(horizontal = ShippopotamusSpacing.s8, vertical = ShippopotamusSpacing.s1),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = chipContentColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun SegmentLabel(
    label: String,
    selected: Boolean,
    contentColor: Color,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        color = contentColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
