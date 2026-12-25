package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
internal fun EnabledModelsSortIfVisible(
    show: Boolean,
    sortOption: EnabledModelsSortOptionUi,
    onSelect: (EnabledModelsSortOptionUi) -> Unit,
    onDismiss: () -> Unit,
) {
    if (show) {
        EnabledModelsSortSheet(
            sortOption = sortOption,
            onSelect = onSelect,
            onDismiss = onDismiss,
        )
    }
}

/**
 * Sort sheet (ENC-1075), following the provider picker pattern: one modal
 * sheet over the shared sheet content. Picking a row fires [onSelect]
 * and dismisses.
 */
@Composable
private fun EnabledModelsSortSheet(
    sortOption: EnabledModelsSortOptionUi,
    onSelect: (EnabledModelsSortOptionUi) -> Unit,
    onDismiss: () -> Unit,
) {
    EnabledModelsSheet(onDismiss = onDismiss) {
        EnabledModelsSortContent(
            sortOption = sortOption,
            onSelect = onSelect,
            onDismiss = onDismiss,
        )
    }
}

/**
 * Sort sheet body (ENC-1075): the current option is visibly marked.
 * Split from the sheet wrapper so previews and screenshot tests can
 * stage the body over a full page.
 */
@Composable
internal fun EnabledModelsSortContent(
    sortOption: EnabledModelsSortOptionUi,
    onSelect: (EnabledModelsSortOptionUi) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
    ) {
        EnclaveSheetHeader(
            title = "Sort models",
            subtitle = "Choose a field and direction.",
            onDismiss = onDismiss,
        )
        Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
            EnabledModelsSortOptionUi.entries.forEach { option ->
                EnclaveSelectionCard(
                    title = option.label,
                    isSelected = sortOption == option,
                    onClick = { onSelect(option) },
                )
            }
        }
    }
}
