package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MediaExplicitSearchControls(
    search: MediaSearchUiState,
    sortOption: EnabledModelsSortOptionUi,
    handlers: MediaSearchHandlers,
    onSortClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // While a search runs, the filters lock like the Search button: the
    // coordinator snapshots them at submit, so mid-flight edits go stale.
    val filtersLocked = search.status == MediaSearchStatusUi.LOADING
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        EnclaveSearchField(
            value = search.query,
            onValueChange = { changed -> if (!filtersLocked) handlers.onQueryChange(changed) },
            placeholder = "Search Fal models",
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
        ) {
            MEDIA_CATEGORY_FILTERS.forEach { (value, label) ->
                EnclaveFilterChip(
                    label = label,
                    selected = search.category == value,
                    onClick = { if (!filtersLocked) handlers.onCategoryChange(value) },
                )
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
        ) {
            MEDIA_STATUS_FILTERS.forEach { (value, label) ->
                EnclaveFilterChip(
                    label = label,
                    selected = search.statusFilter == value,
                    onClick = { if (!filtersLocked) handlers.onStatusFilterChange(value) },
                )
            }
            EnabledModelsSortChip(sortOption = sortOption, onClick = onSortClick)
        }
        EnclavePrimaryButton(
            text = "Search",
            onClick = handlers.onSubmit,
            enabled = search.status != MediaSearchStatusUi.LOADING,
            modifier = Modifier.fillMaxWidth(),
        )
        MediaSearchStatusFeedback(search = search)
    }
}

@Composable
private fun MediaSearchStatusFeedback(search: MediaSearchUiState) {
    when (search.status) {
        MediaSearchStatusUi.IDLE -> Unit
        MediaSearchStatusUi.LOADING ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
            ) {
                EnclaveCircularProgressIndicator()
                Text(
                    text = "Searching Fal models…",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        MediaSearchStatusUi.BACKOFF,
        MediaSearchStatusUi.FAILED,
        ->
            search.message?.let { message ->
                Text(
                    text = message,
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        MediaSearchStatusUi.LOADED ->
            if (search.results.isEmpty()) {
                Text(
                    text = "No Fal models match your search.",
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
    }
}
