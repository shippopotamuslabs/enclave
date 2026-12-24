// ENC-943 (TooManyFunctions, 14 functions): Enabled Models section surface; grouping rejected: extracting would scatter this cohesive section across files callers must reach through.
@file:Suppress("TooManyFunctions")

package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.ProvidersDownChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwitch
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

internal const val ENABLED_MODELS_PARTNER_LINE = "Runs on partner infrastructure via OpenRouter"
internal const val ENABLED_MODELS_FAILED_TITLE = "Failed to load models"
internal const val ENABLED_MODELS_FAILED_BODY =
    "Couldn't load the live model catalog. Your saved selections and local or BYOK models " +
        "aren't affected. Check your connection and try again."
internal const val ENABLED_MODELS_SIGNED_OUT_TITLE = "Sign in to view models"
internal const val ENABLED_MODELS_SIGNED_OUT_BODY =
    "Enclave Cloud models appear once you sign in."

private val sortChipLabels =
    listOf(
        EnabledModelsSortUi.NAME to "Name",
        EnabledModelsSortUi.PRICE to "Price",
        EnabledModelsSortUi.CONTEXT to "Context",
    )

// ENC-943 (LongParameterList, 12 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-943 (LongMethod, 63 lines): Compose screen body: declarative layout in reading order.; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongParameterList", "LongMethod")
@Composable
internal fun EnabledModelsList(
    state: EnabledModelsUiState,
    onSearchQueryChange: (String) -> Unit,
    onLabChange: (String?) -> Unit,
    onSortChange: (EnabledModelsSortUi) -> Unit,
    onToggleEnabledModel: (String, Boolean) -> Unit,
    onToggleByokModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onToggleLocalModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onOpenProvidedModel: (String) -> Unit = {},
    onRetryCatalog: () -> Unit = {},
    onAvailableOnlyChange: (Boolean) -> Unit = { _ -> },
    onRefreshCatalog: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showProviderPicker by remember { mutableStateOf(false) }
    EnabledProviderPickerIfVisible(
        show = showProviderPicker,
        labs = state.labs,
        selectedLab = state.selectedLab,
        onSelect = { lab ->
            onLabChange(lab)
            showProviderPicker = false
        },
        onDismiss = { showProviderPicker = false },
    )
    val hasIndependentSubsections = state.byokTotalCount > 0 || state.localTotalCount > 0
    if (state.catalogStatus != EnabledModelsCatalogStatusUi.LOADED && !hasIndependentSubsections) {
        EnabledModelsCatalogStatusContent(
            status = state.catalogStatus,
            onRetry = onRetryCatalog,
            modifier = modifier,
        )
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = ShippopotamusSpacing.s24),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        if (state.catalogStatus == EnabledModelsCatalogStatusUi.LOADED) {
            enabledModelsProvidedItems(
                state = state,
                onSearchQueryChange = onSearchQueryChange,
                onSortChange = onSortChange,
                onToggleEnabledModel = onToggleEnabledModel,
                onOpenProvidedModel = onOpenProvidedModel,
                onAvailableOnlyChange = onAvailableOnlyChange,
                onRefreshCatalog = onRefreshCatalog,
                onProviderChipClick = { showProviderPicker = true },
            )
        } else {
            item(key = "enabled-models-catalog-status") {
                EnabledModelsCatalogStatusContent(
                    status = state.catalogStatus,
                    onRetry = onRetryCatalog,
                )
            }
        }
        enabledModelsSubsectionItems(
            models = state.byokModels,
            totalCount = state.byokTotalCount,
            headerKey = "enabled-byok-header",
            keyPrefix = "byok-",
            header = { EnabledModelsSubsectionHeader("OpenRouter BYOK", state.byokEnabledCount, state.byokTotalCount) },
            onToggle = onToggleByokModelEnabled,
        )
        enabledModelsSubsectionItems(
            models = state.localModels,
            totalCount = state.localTotalCount,
            headerKey = "enabled-local-header",
            keyPrefix = "local-",
            header = { EnabledModelsSubsectionHeader("Local", state.localEnabledCount, state.localTotalCount) },
            onToggle = onToggleLocalModelEnabled,
        )
    }
}

// ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: a holder would scatter the subsection identity, counts, header, and toggle callback callers must unpack.
@Suppress("LongParameterList")
private fun LazyListScope.enabledModelsSubsectionItems(
    models: List<EnabledModelUi>,
    totalCount: Int,
    headerKey: String,
    keyPrefix: String,
    header: @Composable () -> Unit,
    onToggle: (String, Boolean) -> Unit,
) {
    if (totalCount == 0) return
    item(key = headerKey) { header() }
    items(items = models, key = { model -> "$keyPrefix${model.id}" }) { model ->
        EnabledModelRow(
            model = model,
            onCheckedChange = { enabled -> onToggle(model.id, enabled) },
        )
    }
}

@Composable
private fun EnabledModelsSubsectionHeader(
    text: String,
    enabledCount: Int,
    totalCount: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
        EnclaveSectionHeader(text = text)
        Text(
            text = "$enabledCount of $totalCount models enabled",
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
}

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: a holder would scatter the header controls the caller must unpack.
@Suppress("LongParameterList")
private fun LazyListScope.enabledModelsHeaderItems(
    state: EnabledModelsUiState,
    onSearchQueryChange: (String) -> Unit,
    onProviderChipClick: () -> Unit,
    onSortChange: (EnabledModelsSortUi) -> Unit,
    onAvailableOnlyChange: (Boolean) -> Unit,
    onRefreshCatalog: () -> Unit,
) {
    item(key = "enabled-models-search") {
        EnclaveSearchField(
            value = state.searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = "Search models",
        )
    }
    item(key = "enabled-models-partner-line") {
        Text(
            text = ENABLED_MODELS_PARTNER_LINE,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
    }
    if (state.labs.isNotEmpty()) {
        item(key = "enabled-models-provider") {
            EnclaveFilterChip(
                label = state.selectedLab ?: "All providers",
                selected = state.selectedLab != null,
                onClick = onProviderChipClick,
                trailingIcon = {
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
            )
        }
    }
    item(key = "enabled-models-sorts") {
        EnabledModelsSortRow(
            state = state,
            onSortChange = onSortChange,
            onAvailableOnlyChange = onAvailableOnlyChange,
        )
    }
    enabledModelsCountItem(state = state, onRefreshCatalog = onRefreshCatalog)
}

@Composable
private fun EnabledModelsSortRow(
    state: EnabledModelsUiState,
    onSortChange: (EnabledModelsSortUi) -> Unit,
    onAvailableOnlyChange: (Boolean) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8)) {
        items(items = sortChipLabels, key = { (sort, _) -> "sort-$sort" }) { (sort, label) ->
            val isActiveSort = state.sort == sort
            EnclaveFilterChip(
                label = label,
                selected = isActiveSort,
                onClick = { onSortChange(sort) },
                trailingIcon =
                    if (isActiveSort) {
                        {
                            Icon(
                                imageVector =
                                    if (state.sortDirection == EnabledModelsSortDirectionUi.ASCENDING) {
                                        Icons.Default.KeyboardArrowUp
                                    } else {
                                        Icons.Default.KeyboardArrowDown
                                    },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        null
                    },
            )
        }
        item(key = "available-only") {
            EnclaveFilterChip(
                label = "Available only",
                selected = state.availableOnly,
                onClick = { onAvailableOnlyChange(!state.availableOnly) },
            )
        }
    }
}

private fun LazyListScope.enabledModelsCountItem(
    state: EnabledModelsUiState,
    onRefreshCatalog: () -> Unit,
) {
    item(key = "enabled-models-count") {
        Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
            Text(
                text = "${state.enabledCount} of ${state.totalCount} models enabled",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            state.builtAtMillis?.let { builtAtMillis ->
                Text(
                    text = formatEnabledModelsLastFetched(builtAtMillis),
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
            state.blockedMessage?.let { message ->
                Text(
                    text = message,
                    style = EnclaveThemeAccessor.spec.typography.bodySmall,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
            EnclaveTextButton(text = "Refresh", onClick = onRefreshCatalog)
        }
    }
}

@Composable
private fun EnabledModelRow(
    model: EnabledModelUi,
    onCheckedChange: (Boolean) -> Unit,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = false,
                ).padding(horizontal = ShippopotamusSpacing.s16, vertical = ShippopotamusSpacing.s12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4),
        ) {
            Text(
                text = model.displayName,
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            val detailLines =
                listOfNotNull(
                    model.lab.takeIf { it.isNotEmpty() },
                    model.priceLabel.takeIf { it.isNotEmpty() },
                    model.contextLabel.takeIf { it.isNotEmpty() },
                    model.capabilityLabel.takeIf { it.isNotEmpty() },
                    model.assignedSlotLabels.takeIf { it.isNotEmpty() }?.let { slots ->
                        "Assigned to ${slots.joinToString()}"
                    },
                )
            ModelDetailLines(detailLines)
            if (model.allProvidersDown) {
                ProvidersDownChip()
            }
        }
        EnclaveSwitch(
            checked = model.isEnabled,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun EnabledModelsStatusBox(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier = modifier.fillMaxWidth().padding(ShippopotamusSpacing.s24),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
            content = content,
        )
    }
}

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
private fun LazyListScope.enabledModelsProvidedItems(
    state: EnabledModelsUiState,
    onSearchQueryChange: (String) -> Unit,
    onSortChange: (EnabledModelsSortUi) -> Unit,
    onToggleEnabledModel: (String, Boolean) -> Unit,
    onOpenProvidedModel: (String) -> Unit = {},
    onAvailableOnlyChange: (Boolean) -> Unit = { _ -> },
    onRefreshCatalog: () -> Unit = {},
    onProviderChipClick: () -> Unit = {},
) {
    enabledModelsHeaderItems(
        state = state,
        onSearchQueryChange = onSearchQueryChange,
        onProviderChipClick = onProviderChipClick,
        onSortChange = onSortChange,
        onAvailableOnlyChange = onAvailableOnlyChange,
        onRefreshCatalog = onRefreshCatalog,
    )
    if (state.models.isEmpty() && state.byokModels.isEmpty() && state.localModels.isEmpty()) {
        item(key = "enabled-models-empty") {
            Text(
                text = "No models match your search.",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    } else {
        items(items = state.models, key = { model -> model.id }) { model ->
            EnabledModelRow(
                model = model,
                onCheckedChange = { enabled -> onToggleEnabledModel(model.id, enabled) },
                onClick = { onOpenProvidedModel(model.id) },
            )
        }
    }
}

@Composable
private fun EnabledModelsCatalogStatusContent(
    status: EnabledModelsCatalogStatusUi,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (status) {
        EnabledModelsCatalogStatusUi.LOADING -> {
            EnabledModelsStatusBox(modifier = modifier) {
                EnclaveCircularProgressIndicator()
                Text(
                    text = "Loading models…",
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        }
        EnabledModelsCatalogStatusUi.SIGNED_OUT -> {
            EnabledModelsStatusBox(modifier = modifier) {
                Text(
                    text = ENABLED_MODELS_SIGNED_OUT_TITLE,
                    style = EnclaveThemeAccessor.spec.typography.titleMedium,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = ENABLED_MODELS_SIGNED_OUT_BODY,
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                    textAlign = TextAlign.Center,
                )
            }
        }
        EnabledModelsCatalogStatusUi.FAILED ->
            EnabledModelsFailedCard(onRetry = onRetry, modifier = modifier)
        EnabledModelsCatalogStatusUi.LOADED -> Unit
    }
}

@Composable
private fun EnabledModelsFailedCard(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = EnclaveThemeAccessor.shapes.panel
    EnabledModelsStatusBox(modifier = modifier) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(EnclaveThemeAccessor.colors.surfaceRaised, shape)
                    .border(1.dp, enclaveBorderColor(), shape)
                    .padding(ShippopotamusSpacing.s24),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
        ) {
            Text(
                text = ENABLED_MODELS_FAILED_TITLE,
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = ENABLED_MODELS_FAILED_BODY,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s4))
            EnclavePrimaryButton(text = "Retry", onClick = onRetry)
        }
    }
}

/** "Last fetched" line for the Enabled Models header (ENC-1075); Locale.US like the other labels here. */
internal fun formatEnabledModelsLastFetched(
    builtAtMillis: Long,
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
): String {
    val dateTime = java.time.Instant.ofEpochMilli(builtAtMillis).atZone(zone)
    val formatted =
        java.time.format.DateTimeFormatter
            .ofPattern("MMM dd, yyyy, h:mm a", java.util.Locale.US)
            .format(dateTime)
    return "Last fetched $formatted"
}

@Composable
private fun EnabledProviderPickerIfVisible(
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
