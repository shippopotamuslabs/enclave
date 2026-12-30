package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip

@Composable
internal fun EnabledModelsSortChip(
    sortOption: EnabledModelsSortOptionUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isAscending = sortOption.direction == EnabledModelsSortDirectionUi.ASCENDING
    val sortArrow = if (isAscending) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward
    EnclaveFilterChip(
        label = "Sort: ${sortOption.fieldLabel}",
        selected = false,
        onClick = onClick,
        modifier = modifier,
        trailingIcon = {
            Icon(
                imageVector = sortArrow,
                contentDescription = if (isAscending) "Ascending" else "Descending",
                modifier = Modifier.size(16.dp),
            )
        },
    )
}
