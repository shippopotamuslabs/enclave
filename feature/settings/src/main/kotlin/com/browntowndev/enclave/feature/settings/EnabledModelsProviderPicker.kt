package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@Composable
internal fun EnabledProviderPickerIfVisible(
    show: Boolean,
    labs: List<String>,
    selectedLab: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    if (show) {
        EnabledProviderPickerSheet(
            labs = labs,
            selectedLab = selectedLab,
            onSelect = onSelect,
            onDismiss = onDismiss,
        )
    }
}

/**
 * Searchable provider picker sheet (ENC-1075), following the
 * OpenRouterProvidersBottomSheet pattern: one modal sheet over the
 * shared sheet content. Picking a row fires [onSelect] and dismisses;
 * "All providers" clears the lab selection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EnabledProviderPickerSheet(
    labs: List<String>,
    selectedLab: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        EnabledProviderPickerContent(
            labs = labs,
            selectedLab = selectedLab,
            onSelect = onSelect,
            onDismiss = onDismiss,
        )
    }
}

/**
 * Picker sheet body (ENC-1075): local search state filters [labs]
 * case-insensitively; the selected lab (or "All providers" when none is
 * selected) is visibly marked. Split from the sheet wrapper so previews
 * and screenshot tests can stage the body over a full page.
 */
@Composable
internal fun EnabledProviderPickerContent(
    labs: List<String>,
    selectedLab: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    val filteredLabs =
        remember(labs, query) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                labs
            } else {
                labs.filter { it.contains(trimmed, ignoreCase = true) }
            }
        }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
    ) {
        EnclaveSheetHeader(
            title = "Provider",
            subtitle = "Choose a provider, or use all providers.",
            onDismiss = onDismiss,
        )
        EnclaveSearchField(
            value = query,
            onValueChange = { query = it },
            placeholder = "Search providers",
        )
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        ) {
            item(key = "provider-all") {
                EnclaveSelectionCard(
                    title = "All providers",
                    isSelected = selectedLab == null,
                    onClick = { onSelect(null) },
                )
            }
            if (query.isNotBlank() && filteredLabs.isEmpty()) {
                item(key = "provider-no-match") {
                    Text(
                        text = "No providers match your search.",
                        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
            }
            items(items = filteredLabs, key = { lab -> "provider-$lab" }) { lab ->
                EnclaveSelectionCard(
                    title = lab,
                    isSelected = selectedLab == lab,
                    onClick = { onSelect(lab) },
                )
            }
        }
    }
}

private val enabledModelsSortOptions =
    listOf(
        EnabledModelsSortUi.NAME to EnabledModelsSortDirectionUi.ASCENDING,
        EnabledModelsSortUi.NAME to EnabledModelsSortDirectionUi.DESCENDING,
        EnabledModelsSortUi.PRICE to EnabledModelsSortDirectionUi.ASCENDING,
        EnabledModelsSortUi.PRICE to EnabledModelsSortDirectionUi.DESCENDING,
        EnabledModelsSortUi.CONTEXT to EnabledModelsSortDirectionUi.ASCENDING,
        EnabledModelsSortUi.CONTEXT to EnabledModelsSortDirectionUi.DESCENDING,
    )

internal fun enabledModelsSortFieldLabel(sort: EnabledModelsSortUi): String =
    when (sort) {
        EnabledModelsSortUi.NAME -> "Name"
        EnabledModelsSortUi.PRICE -> "Price"
        EnabledModelsSortUi.CONTEXT -> "Context"
    }

private fun enabledModelsSortOptionLabel(
    sort: EnabledModelsSortUi,
    direction: EnabledModelsSortDirectionUi,
): String {
    val directionLabel =
        if (direction == EnabledModelsSortDirectionUi.ASCENDING) "ascending" else "descending"
    return "${enabledModelsSortFieldLabel(sort)} $directionLabel"
}

@Composable
internal fun EnabledModelsSortIfVisible(
    show: Boolean,
    sort: EnabledModelsSortUi,
    direction: EnabledModelsSortDirectionUi,
    onSelect: (EnabledModelsSortUi, EnabledModelsSortDirectionUi) -> Unit,
    onDismiss: () -> Unit,
) {
    if (show) {
        EnabledModelsSortSheet(
            sort = sort,
            direction = direction,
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EnabledModelsSortSheet(
    sort: EnabledModelsSortUi,
    direction: EnabledModelsSortDirectionUi,
    onSelect: (EnabledModelsSortUi, EnabledModelsSortDirectionUi) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        EnabledModelsSortContent(
            sort = sort,
            direction = direction,
            onSelect = onSelect,
            onDismiss = onDismiss,
        )
    }
}

/**
 * Sort sheet body (ENC-1075): the current field and direction are visibly
 * marked. Split from the sheet wrapper so previews and screenshot tests
 * can stage the body over a full page.
 */
@Composable
internal fun EnabledModelsSortContent(
    sort: EnabledModelsSortUi,
    direction: EnabledModelsSortDirectionUi,
    onSelect: (EnabledModelsSortUi, EnabledModelsSortDirectionUi) -> Unit,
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
            enabledModelsSortOptions.forEach { (optionSort, optionDirection) ->
                EnclaveSelectionCard(
                    title = enabledModelsSortOptionLabel(optionSort, optionDirection),
                    isSelected = sort == optionSort && direction == optionDirection,
                    onClick = { onSelect(optionSort, optionDirection) },
                )
            }
        }
    }
}
