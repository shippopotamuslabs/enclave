package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusShapeScale
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
internal fun EnabledProviderPickerIfVisible(
    show: Boolean,
    labs: List<String>,
    selectedLabs: Set<String>,
    onToggleLab: (String) -> Unit,
    onSelectAllLabs: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    if (show) {
        EnabledProviderPickerSheet(
            labs = labs,
            selectedLabs = selectedLabs,
            onToggleLab = onToggleLab,
            onSelectAllLabs = onSelectAllLabs,
            onDismiss = onDismiss,
        )
    }
}

/** Shared modal-sheet wrapper for the Enabled Models picker and sort sheets (ENC-1075). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EnabledModelsSheet(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    EnclaveModalBottomSheet(onDismissRequest = onDismiss) {
        content()
    }
}

@Composable
private fun EnabledProviderPickerSheet(
    labs: List<String>,
    selectedLabs: Set<String>,
    onToggleLab: (String) -> Unit,
    onSelectAllLabs: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    EnabledModelsSheet(onDismiss = onDismiss) {
        EnabledProviderPickerContent(
            labs = labs,
            selectedLabs = selectedLabs,
            onToggleLab = onToggleLab,
            onSelectAllLabs = onSelectAllLabs,
            onDismiss = onDismiss,
        )
    }
}

private val PROVIDER_DIVIDER_INSET = ShippopotamusSpacing.s16 + 20.dp + ShippopotamusSpacing.s8

/**
 * Picker sheet body (ENC-1075): grouped multi-select. Local search filters
 * [labs]; checkboxes toggle labs in [selectedLabs] (the effective set).
 * Select all acts on the full [labs] list, not the filtered subset.
 */
// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
internal fun EnabledProviderPickerContent(
    labs: List<String>,
    selectedLabs: Set<String>,
    onToggleLab: (String) -> Unit,
    onSelectAllLabs: (Boolean) -> Unit,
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
    val allSelected = labs.isNotEmpty() && selectedLabs == labs.toSet()
    val triState =
        when {
            allSelected -> ToggleableState.On
            selectedLabs.isEmpty() -> ToggleableState.Off
            else -> ToggleableState.Indeterminate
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
        ProviderLabGroupedContainer(
            filteredLabs = filteredLabs,
            selectedLabs = selectedLabs,
            allSelected = allSelected,
            triState = triState,
            showNoMatch = query.isNotBlank() && filteredLabs.isEmpty(),
            onToggleLab = onToggleLab,
            onSelectAllLabs = onSelectAllLabs,
        )
    }
}

// ENC-943 (LongParameterList, 7 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
private fun ProviderLabGroupedContainer(
    filteredLabs: List<String>,
    selectedLabs: Set<String>,
    allSelected: Boolean,
    triState: ToggleableState,
    showNoMatch: Boolean,
    onToggleLab: (String) -> Unit,
    onSelectAllLabs: (Boolean) -> Unit,
) {
    val groupShape = RoundedCornerShape(ShippopotamusShapeScale.large)
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(groupShape)
                .background(EnclaveThemeAccessor.colors.surfaceSunken),
    ) {
        ProviderSelectAllRow(
            allSelected = allSelected,
            triState = triState,
            onClick = { onSelectAllLabs(!allSelected) },
        )
        EnclaveDivider(modifier = Modifier.padding(start = PROVIDER_DIVIDER_INSET))
        if (showNoMatch) {
            Text(
                text = "No providers match your search.",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = ShippopotamusSpacing.s16, vertical = ShippopotamusSpacing.s16),
            )
        } else {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp),
            ) {
                itemsIndexed(items = filteredLabs, key = { _, lab -> "provider-$lab" }) { index, lab ->
                    if (index > 0) {
                        EnclaveDivider(modifier = Modifier.padding(start = PROVIDER_DIVIDER_INSET))
                    }
                    ProviderLabRow(
                        lab = lab,
                        checked = lab in selectedLabs,
                        onToggle = { onToggleLab(lab) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProviderSelectAllRow(
    allSelected: Boolean,
    triState: ToggleableState,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .toggleable(value = allSelected, role = Role.Checkbox, onValueChange = { onClick() })
                .padding(horizontal = ShippopotamusSpacing.s16),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
    ) {
        TriStateCheckbox(
            state = triState,
            onClick = null,
            colors =
                CheckboxDefaults.colors(
                    checkedColor = EnclaveThemeAccessor.colors.accent,
                    uncheckedColor = EnclaveThemeAccessor.colors.accent,
                ),
        )
        Text(
            text = "Select all",
            style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            color = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ProviderLabRow(
    lab: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .toggleable(value = checked, role = Role.Checkbox, onValueChange = { onToggle() })
                    .padding(horizontal = ShippopotamusSpacing.s16),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                colors =
                    CheckboxDefaults.colors(
                        checkedColor = EnclaveThemeAccessor.colors.accent,
                        uncheckedColor = EnclaveThemeAccessor.colors.accent,
                    ),
            )
            Text(
                text = lab,
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = EnclaveThemeAccessor.colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
