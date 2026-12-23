package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

// ENC-943 (LongParameterList, 11 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelSelectionBottomSheet(
    availableModels: List<DiscoveredApiModelUi>,
    filteredModels: List<DiscoveredApiModelUi>,
    searchQuery: String,
    providerFilters: Set<String>,
    sortOption: ModelSortOption,
    onUpdateSearchQuery: (String) -> Unit,
    onToggleProviderFilter: (String) -> Unit,
    onClearProviderFilters: () -> Unit,
    onUpdateSortOption: (ModelSortOption) -> Unit,
    onModelSelected: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    EnclaveModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
    ) {
        ModelSelectionContent(
            availableModels = availableModels,
            filteredModels = filteredModels,
            searchQuery = searchQuery,
            providerFilters = providerFilters,
            sortOption = sortOption,
            onUpdateSearchQuery = onUpdateSearchQuery,
            onToggleProviderFilter = onToggleProviderFilter,
            onClearProviderFilters = onClearProviderFilters,
            onUpdateSortOption = onUpdateSortOption,
            onModelSelected = onModelSelected,
            onDismissRequest = onDismissRequest,
        )
    }
}

// ENC-943 (LongParameterList, 11 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-943 (LongMethod, 60 lines): Compose screen body: declarative layout in reading order.; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongParameterList", "LongMethod")
@Composable
fun ModelSelectionContent(
    availableModels: List<DiscoveredApiModelUi>,
    filteredModels: List<DiscoveredApiModelUi>,
    searchQuery: String,
    providerFilters: Set<String>,
    sortOption: ModelSortOption,
    onUpdateSearchQuery: (String) -> Unit,
    onToggleProviderFilter: (String) -> Unit,
    onClearProviderFilters: () -> Unit,
    onUpdateSortOption: (ModelSortOption) -> Unit,
    onModelSelected: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    var isProviderFiltering by remember { mutableStateOf(false) }

    @Suppress("MagicNumber")
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f),
    ) {
        EnclaveSheetHeader(
            title = "Select Model",
            onDismiss = onDismissRequest,
        )

        val providers = rememberModelProviders(availableModels)
        val filteredProviders =
            rememberFilteredModelProviders(
                providers = providers,
                searchQuery = searchQuery,
                isProviderFiltering = isProviderFiltering,
            )

        ModelSelectionSearchRow(
            isProviderFiltering = isProviderFiltering,
            searchQuery = searchQuery,
            onToggleFiltering = {
                onUpdateSearchQuery("")
                isProviderFiltering = !isProviderFiltering
            },
            onUpdateSearchQuery = onUpdateSearchQuery,
        )

        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))

        ModelSelectionFilterHeader(
            modelSelectionFilterHeaderArgs = ModelSelectionFilterHeaderArgs(
                isProviderFiltering = isProviderFiltering,
                availableModels = availableModels,
                sortOption = sortOption,
                providerFilters = providerFilters,
                onUpdateSortOption = onUpdateSortOption,
                onToggleProviderFilter = onToggleProviderFilter,
                onClearProviderFilters = onClearProviderFilters,
            ),
        )

        val showCustomModel = !isProviderFiltering && searchQuery.isNotBlank() && filteredModels.none { it.modelId == searchQuery }

        ModelSelectionList(
            modelSelectionListArgs = ModelSelectionListArgs(
                filterState = ModelFilterState(
                    isProviderFiltering = isProviderFiltering,
                    filteredProviders = filteredProviders,
                    providerFilters = providerFilters,
                    showCustomModel = showCustomModel,
                    searchQuery = searchQuery,
                ),
                filteredModels = filteredModels,
                onToggleProviderFilter = onToggleProviderFilter,
                onModelSelected = onModelSelected,
                onDismissRequest = onDismissRequest,
            ),
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

@Composable
private fun rememberModelProviders(availableModels: List<DiscoveredApiModelUi>): List<String> =
    remember(availableModels) {
        availableModels.mapNotNull { it.providerName }.distinct().sorted()
    }

@Composable
private fun rememberFilteredModelProviders(
    providers: List<String>,
    searchQuery: String,
    isProviderFiltering: Boolean,
): List<String> =
    remember(providers, searchQuery, isProviderFiltering) {
        if (isProviderFiltering) {
            providers.filter { it.contains(searchQuery, ignoreCase = true) }
        } else {
            emptyList()
        }
    }

private class ModelFilterState(
    val isProviderFiltering: Boolean,
    val filteredProviders: List<String>,
    val providerFilters: Set<String>,
    val showCustomModel: Boolean,
    val searchQuery: String,
)

private data class ModelSelectionListArgs(
    val filterState: ModelFilterState,
    val filteredModels: List<DiscoveredApiModelUi>,
    val onToggleProviderFilter: (String) -> Unit,
    val onModelSelected: (String) -> Unit,
    val onDismissRequest: () -> Unit,
)

@Composable
private fun ModelSelectionList(
    modelSelectionListArgs: ModelSelectionListArgs,
    modifier: Modifier,
) {
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
    ) {
        modelSelectionListContent(
            filterState = modelSelectionListArgs.filterState,
            filteredModels = modelSelectionListArgs.filteredModels,
            onToggleProviderFilter = modelSelectionListArgs.onToggleProviderFilter,
            onModelSelected = modelSelectionListArgs.onModelSelected,
            onDismissRequest = modelSelectionListArgs.onDismissRequest,
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.modelSelectionListContent(
    filterState: ModelFilterState,
    filteredModels: List<DiscoveredApiModelUi>,
    onToggleProviderFilter: (String) -> Unit,
    onModelSelected: (String) -> Unit,
    onDismissRequest: () -> Unit,
) {
    if (filterState.isProviderFiltering) {
        modelProviderFilterItems(filterState.filteredProviders, filterState.providerFilters, onToggleProviderFilter)
    } else {
        if (filterState.showCustomModel) {
            item(key = "custom:${filterState.searchQuery}") {
                EnclaveSelectionCard(
                    title = "Use custom model: ${filterState.searchQuery}",
                    onClick = {
                        onModelSelected(filterState.searchQuery)
                        onDismissRequest()
                    },
                )
            }
        }
        modelListItems(filteredModels, onModelSelected, onDismissRequest)
    }
}

@Composable
private fun ModelSelectionSearchRow(
    isProviderFiltering: Boolean,
    searchQuery: String,
    onToggleFiltering: () -> Unit,
    onUpdateSearchQuery: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
    ) {
        EnclaveIconButton(
            onClick = onToggleFiltering,
            icon =
                if (isProviderFiltering) {
                    Icons.AutoMirrored.Filled.ArrowBack
                } else {
                    Icons.Default.FilterList
                },
            contentDescription =
                if (isProviderFiltering) {
                    "Back to models"
                } else {
                    "Filter by provider"
                },
            size = 48.dp,
            withShadow = true,
        )

        EnclaveSearchField(
            value = searchQuery,
            onValueChange = onUpdateSearchQuery,
            placeholder =
                if (isProviderFiltering) {
                    "Search providers"
                } else {
                    "Search models"
                },
            modifier = Modifier.weight(1f),
        )
    }
}

private data class ModelSelectionFilterHeaderArgs(
    val isProviderFiltering: Boolean,
    val availableModels: List<DiscoveredApiModelUi>,
    val sortOption: ModelSortOption,
    val providerFilters: Set<String>,
    val onUpdateSortOption: (ModelSortOption) -> Unit,
    val onToggleProviderFilter: (String) -> Unit,
    val onClearProviderFilters: () -> Unit,
)

@Composable
private fun ModelSelectionFilterHeader(
    modelSelectionFilterHeaderArgs: ModelSelectionFilterHeaderArgs,
) {
    if (!modelSelectionFilterHeaderArgs.isProviderFiltering) {
        ModelSelectionSortRow(
            availableModels = modelSelectionFilterHeaderArgs.availableModels,
            sortOption = modelSelectionFilterHeaderArgs.sortOption,
            onUpdateSortOption = modelSelectionFilterHeaderArgs.onUpdateSortOption,
        )
        ModelSelectionActiveFilters(
            providerFilters = modelSelectionFilterHeaderArgs.providerFilters,
            onToggleProviderFilter = modelSelectionFilterHeaderArgs.onToggleProviderFilter,
            onClearProviderFilters = modelSelectionFilterHeaderArgs.onClearProviderFilters,
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
    } else {
        EnclaveSectionHeader(text = "Select Providers")
    }
}

@Composable
private fun ModelSelectionSortRow(
    availableModels: List<DiscoveredApiModelUi>,
    sortOption: ModelSortOption,
    onUpdateSortOption: (ModelSortOption) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hasCreated = availableModels.any { it.created != null }
        val hasPrice = availableModels.any { it.promptPrice != null || it.completionPrice != null }

        if (hasCreated || hasPrice) {
            EnclaveFilterChip(
                label = "A-Z",
                selected = sortOption == ModelSortOption.A_TO_Z,
                onClick = { onUpdateSortOption(ModelSortOption.A_TO_Z) },
            )
            if (hasCreated) {
                EnclaveFilterChip(
                    label = "Newest",
                    selected = sortOption == ModelSortOption.NEWEST,
                    onClick = { onUpdateSortOption(ModelSortOption.NEWEST) },
                )
            }
            if (hasPrice) {
                EnclaveFilterChip(
                    label = "Price",
                    selected = sortOption == ModelSortOption.PRICE_LOW_TO_HIGH,
                    onClick = { onUpdateSortOption(ModelSortOption.PRICE_LOW_TO_HIGH) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelSelectionActiveFilters(
    providerFilters: Set<String>,
    onToggleProviderFilter: (String) -> Unit,
    onClearProviderFilters: () -> Unit,
) {
    if (providerFilters.isNotEmpty()) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = ShippopotamusSpacing.s8),
            horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
        ) {
            providerFilters.forEach { provider ->
                EnclaveFilterChip(
                    label = provider,
                    selected = true,
                    onClick = { onToggleProviderFilter(provider) },
                    showClearIconWhenSelected = true,
                )
            }
            if (providerFilters.size > 1) {
                Text(
                    text = "Clear All",
                    color = EnclaveThemeAccessor.colors.accent,
                    style =
                        EnclaveThemeAccessor.spec.typography.labelLarge
                            .copy(fontWeight = FontWeight.Bold),
                    modifier =
                        Modifier
                            .align(Alignment.CenterVertically)
                            .clickable { onClearProviderFilters() }
                            .padding(horizontal = ShippopotamusSpacing.s8, vertical = 6.dp),
                )
            }
        }
    }
}
