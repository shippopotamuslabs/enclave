package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusShapeScale
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
internal fun EnabledModelsSortIfVisible(
    show: Boolean,
    sortOption: EnabledModelsSortOptionUi,
    onSelect: (EnabledModelsSortOptionUi) -> Unit,
    onFlipDirection: (EnabledModelsSortOptionUi) -> Unit,
    onDismiss: () -> Unit,
) {
    if (show) {
        EnabledModelsSortSheet(
            sortOption = sortOption,
            onSelect = onSelect,
            onFlipDirection = onFlipDirection,
            onDismiss = onDismiss,
        )
    }
}

/**
 * Sort sheet (ENC-1075): one grouped list of sort fields. Tapping an
 * unselected field fires [onSelect] and dismisses (the wrapper owns
 * dismissal); tapping the selected row flips its direction in place via
 * [onFlipDirection] and the sheet stays open.
 */
@Composable
private fun EnabledModelsSortSheet(
    sortOption: EnabledModelsSortOptionUi,
    onSelect: (EnabledModelsSortOptionUi) -> Unit,
    onFlipDirection: (EnabledModelsSortOptionUi) -> Unit,
    onDismiss: () -> Unit,
) {
    EnabledModelsSheet(onDismiss = onDismiss) {
        EnabledModelsSortContent(
            sortOption = sortOption,
            onSelect = onSelect,
            onFlipDirection = onFlipDirection,
            onDismiss = onDismiss,
        )
    }
}

/**
 * Sort sheet body (ENC-1075): three field rows in one grouped container.
 * Each row leads with a radio (selected iff it is the current field) and
 * ends with a direction arrow: the selected row shows the live direction
 * at full strength; unselected rows preview their field's default
 * direction, faded. Split from the sheet wrapper so previews and
 * screenshot tests can stage the body over a full page.
 */
@Composable
internal fun EnabledModelsSortContent(
    sortOption: EnabledModelsSortOptionUi,
    onSelect: (EnabledModelsSortOptionUi) -> Unit,
    onFlipDirection: (EnabledModelsSortOptionUi) -> Unit = {},
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
    ) {
        EnclaveSheetHeader(
            title = "Sort models",
            subtitle = "Choose a field. Tap the arrow to flip direction.",
            onDismiss = onDismiss,
        )
        val groupShape = RoundedCornerShape(ShippopotamusShapeScale.large)
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(groupShape)
                    .background(EnclaveThemeAccessor.colors.surfaceSunken),
        ) {
            EnabledModelsSortUi.entries.forEachIndexed { index, sort ->
                if (index > 0) {
                    // Inset past the radio so the divider starts under the
                    // row text, like a platform grouped list.
                    EnclaveDivider(modifier = Modifier.padding(start = SORT_DIVIDER_INSET))
                }
                EnabledModelsSortRow(
                    sort = sort,
                    sortOption = sortOption,
                    onSelect = onSelect,
                    onFlipDirection = onFlipDirection,
                )
            }
        }
    }
}

private val SORT_DIVIDER_INSET = ShippopotamusSpacing.s16 + 20.dp + ShippopotamusSpacing.s8

private const val SORT_UNSELECTED_ARROW_ALPHA = 0.5f

@Composable
private fun EnabledModelsSortRow(
    sort: EnabledModelsSortUi,
    sortOption: EnabledModelsSortOptionUi,
    onSelect: (EnabledModelsSortOptionUi) -> Unit,
    onFlipDirection: (EnabledModelsSortOptionUi) -> Unit,
) {
    val isSelected = sortOption.sort == sort
    val displayDirection = if (isSelected) sortOption.direction else sort.defaultDirection
    val isAscending = displayDirection == EnabledModelsSortDirectionUi.ASCENDING
    val onTap: () -> Unit =
        if (isSelected) {
            { onFlipDirection(sortOption.flipped) }
        } else {
            { onSelect(sort.defaultOption) }
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .selectable(selected = isSelected, role = Role.RadioButton, onClick = onTap)
                .padding(horizontal = ShippopotamusSpacing.s16),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
    ) {
        RadioButton(
            selected = isSelected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = EnclaveThemeAccessor.colors.accent),
        )
        Text(
            text = sort.defaultOption.fieldLabel,
            style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            color = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        EnclaveIconButton(
            onClick = onTap,
            icon = if (isAscending) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = if (isAscending) "Ascending" else "Descending",
            modifier = if (isSelected) Modifier else Modifier.alpha(SORT_UNSELECTED_ARROW_ALPHA),
            iconTint = EnclaveThemeAccessor.colors.textPrimary,
        )
    }
}
