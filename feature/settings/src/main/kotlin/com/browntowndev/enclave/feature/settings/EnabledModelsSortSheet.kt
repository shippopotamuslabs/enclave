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
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusShapeScale
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

internal const val ENABLED_MODELS_SORT_FOOTER_NOTE =
    "Price sort applies to Cloud and BYOK: Fal and Local carry no pricing, so Media sorts by Name and Category."

// ENC-943 (LongParameterList, 6 params): Sort sheet hoisting surface; split select/flip callbacks are the contract.
@Suppress("LongParameterList")
@Composable
internal fun EnabledModelsSortIfVisible(
    show: Boolean,
    sortOption: EnabledModelsSortOptionUi,
    sourceTab: EnabledModelsSourceTabUi,
    onSelect: (EnabledModelsSortOptionUi) -> Unit,
    onFlipDirection: (EnabledModelsSortOptionUi) -> Unit,
    onDismiss: () -> Unit,
) {
    if (show) {
        EnabledModelsSortSheet(
            sortOption = sortOption,
            sourceTab = sourceTab,
            onSelect = onSelect,
            onFlipDirection = onFlipDirection,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun EnabledModelsSortSheet(
    sortOption: EnabledModelsSortOptionUi,
    sourceTab: EnabledModelsSourceTabUi,
    onSelect: (EnabledModelsSortOptionUi) -> Unit,
    onFlipDirection: (EnabledModelsSortOptionUi) -> Unit,
    onDismiss: () -> Unit,
) {
    EnabledModelsSheet(onDismiss = onDismiss) {
        EnabledModelsSortContent(
            sortOption = sortOption,
            sourceTab = sourceTab,
            onSelect = onSelect,
            onFlipDirection = onFlipDirection,
            onDismiss = onDismiss,
        )
    }
}

/**
 * Sort sheet body with source-scoped fields and a single 48dp naked
 * direction-flip control rendered on the selected row only.
 */
// ENC-943 (LongParameterList, 6 params): Sort sheet body hoisting surface; modifier is the trailing layout contract.
@Suppress("LongParameterList")
@Composable
internal fun EnabledModelsSortContent(
    sortOption: EnabledModelsSortOptionUi,
    onSelect: (EnabledModelsSortOptionUi) -> Unit,
    onFlipDirection: (EnabledModelsSortOptionUi) -> Unit = {},
    onDismiss: () -> Unit,
    sourceTab: EnabledModelsSourceTabUi = EnabledModelsSourceTabUi.ENCLAVE_CLOUD,
    modifier: Modifier = Modifier,
) {
    val fields = allowedEnabledModelsSortFields(sourceTab)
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
            fields.forEachIndexed { index, sort ->
                if (index > 0) {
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
        Text(
            text = ENABLED_MODELS_SORT_FOOTER_NOTE,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.padding(top = ShippopotamusSpacing.s4),
        )
    }
}

private val SORT_DIVIDER_INSET = ShippopotamusSpacing.s16 + 20.dp + ShippopotamusSpacing.s8
private val SORT_DIRECTION_TARGET_SIZE = 48.dp

@Composable
private fun EnabledModelsSortRow(
    sort: EnabledModelsSortUi,
    sortOption: EnabledModelsSortOptionUi,
    onSelect: (EnabledModelsSortOptionUi) -> Unit,
    onFlipDirection: (EnabledModelsSortOptionUi) -> Unit,
) {
    val isSelected = sortOption.sort == sort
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
                .padding(start = ShippopotamusSpacing.s16, end = ShippopotamusSpacing.s8),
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
        if (isSelected) {
            SortDirectionButton(
                direction = sortOption.direction,
                onClick = onTap,
            )
        }
    }
}

@Composable
private fun SortDirectionButton(
    direction: EnabledModelsSortDirectionUi,
    onClick: () -> Unit,
) {
    val isAscending = direction == EnabledModelsSortDirectionUi.ASCENDING
    EnclaveIconButton(
        onClick = onClick,
        icon = if (isAscending) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
        contentDescription = if (isAscending) "Ascending" else "Descending",
        size = SORT_DIRECTION_TARGET_SIZE,
    )
}
