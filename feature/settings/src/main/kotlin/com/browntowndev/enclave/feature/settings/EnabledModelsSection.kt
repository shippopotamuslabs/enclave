// ENC-943 (TooManyFunctions, 11 functions): Enabled Models section surface; grouping rejected: extracting would scatter this cohesive section surface across files callers must reach through.
@file:Suppress("TooManyFunctions")

package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.DataCollectionChip
import com.browntowndev.enclave.core.ui.component.enclave.ProvidersDownChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSwitch
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import java.time.ZoneId

internal const val ENABLED_MODELS_PARTNER_LINE = "Runs on partner infrastructure via OpenRouter"
internal const val ENABLED_MODELS_FAILED_TITLE = "Failed to load models"
internal const val ENABLED_MODELS_FAILED_BODY =
    "Couldn't load the live model catalog. Your saved selections and local or BYOK models " +
        "aren't affected. Check your connection and try again."
internal const val ENABLED_MODELS_SIGNED_OUT_TITLE = "Sign in to view models"
internal const val ENABLED_MODELS_SIGNED_OUT_BODY =
    "Enclave Cloud models appear once you sign in."

/** Shown in place of the last-fetched line after a failed forced refresh (ENC-1075 R2-7). */
internal const val ENABLED_MODELS_REFRESH_FAILED_MESSAGE =
    "Could not refresh models. Check your connection and try again."

/** The one Enabled Models sheet on screen at a time (ENC-1075 R2-5). */
private enum class EnabledModelsActiveSheet {
    PROVIDER,
    SORT,
}

/**
 * Empty-list copy for the Enabled Models section (ENC-1075 R2-10): the
 * generic line with no filters, the given filter's line with exactly
 * one active filter, and a combined line with two or more.
 */
internal fun enabledModelsEmptyText(state: EnabledModelsUiState): String {
    val hasSearch = state.searchQuery.isNotBlank()
    val hasAvailableOnly = state.availableOnly
    val hasEnabledOnly = state.enabledOnly
    val hasLab =
        if (state.labs.isEmpty()) {
            state.selectedLabs.isNotEmpty()
        } else {
            state.selectedLabs.size != state.labs.size
        }
    val activeFilterCount = listOf(hasSearch, hasAvailableOnly, hasEnabledOnly, hasLab).count { it }
    return when {
        activeFilterCount >= 2 -> "No models match your filters."
        hasSearch -> "No models match your search."
        hasAvailableOnly -> "No available models. Turn off Available only to see every model."
        hasEnabledOnly -> "No enabled models. Turn off Enabled only to see every model."
        hasLab && state.selectedLabs.isEmpty() -> "No providers selected."
        hasLab && state.selectedLabs.size == 1 -> "No models from ${state.selectedLabs.single()}."
        hasLab -> "No models from selected providers."
        else -> "No models available."
    }
}

internal fun enabledModelsSourceSegmentLabels(state: EnabledModelsUiState): List<String> =
    EnabledModelsSourceTabUi.entries.map { tab ->
        val count =
            when (tab) {
                EnabledModelsSourceTabUi.ENCLAVE_CLOUD -> state.providedTotalCount
                EnabledModelsSourceTabUi.BYOK -> state.byokTotalCount
                EnabledModelsSourceTabUi.LOCAL -> state.localTotalCount
                EnabledModelsSourceTabUi.MEDIA -> state.mediaTotalCount
            }
        "${tab.label} · $count"
    }

// ENC-943 (LongParameterList, 13 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
// ENC-943 (LongMethod, 76 lines): Compose screen body: declarative layout in reading order.; grouping rejected: extracting would fragment the declarative reading order.
@Suppress("LongParameterList", "LongMethod")
@Composable
internal fun EnabledModelsList(
    state: EnabledModelsUiState,
    onSourceTabChange: (EnabledModelsSourceTabUi) -> Unit = {},
    onSearchQueryChange: (String) -> Unit,
    onLabToggle: (String) -> Unit,
    onSelectAllLabs: (Boolean) -> Unit,
    onSortSelection: (EnabledModelsSortOptionUi) -> Unit,
    onToggleEnabledModel: (String, Boolean) -> Unit,
    onToggleByokModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onToggleLocalModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onToggleProvidedMediaModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onRetryProvidedMediaCatalog: () -> Unit = {},
    onOpenProvidedModel: (String) -> Unit = {},
    onRetryCatalog: () -> Unit = {},
    onAvailableOnlyChange: (Boolean) -> Unit = { _ -> },
    onEnabledOnlyChange: (Boolean) -> Unit = { _ -> },
    onRefreshCatalog: () -> Unit = {},
    lastFetchedZone: ZoneId = ZoneId.systemDefault(),
    modifier: Modifier = Modifier,
) {
    if (state.accountPresence == AccountPresenceUi.NO_ACCOUNT) {
        EnabledModelsLocalOnlyList(
            state = state,
            onToggleLocalModelEnabled = onToggleLocalModelEnabled,
            onEnabledOnlyChange = onEnabledOnlyChange,
            modifier = modifier,
        )
        return
    }
    var activeSheet by remember { mutableStateOf<EnabledModelsActiveSheet?>(null) }
    EnabledModelsSheets(
        state = state,
        activeSheet = activeSheet,
        onLabToggle = onLabToggle,
        onSelectAllLabs = onSelectAllLabs,
        onSortSelection = onSortSelection,
        onDismiss = { activeSheet = null },
    )
    val sourceTabs = EnabledModelsSourceTabUi.entries
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        EnclaveSegmentedControl(
            options = enabledModelsSourceSegmentLabels(state),
            selectedIndex = state.sourceTab.ordinal,
            onOptionSelected = { index -> onSourceTabChange(sourceTabs[index]) },
            modifier = Modifier.fillMaxWidth(),
        )
        when (state.sourceTab) {
            EnabledModelsSourceTabUi.ENCLAVE_CLOUD ->
                EnclaveCloudModelsTab(
                    state = state,
                    onSearchQueryChange = onSearchQueryChange,
                    onProviderChipClick = { activeSheet = EnabledModelsActiveSheet.PROVIDER },
                    onSortChipClick = { activeSheet = EnabledModelsActiveSheet.SORT },
                    onAvailableOnlyChange = onAvailableOnlyChange,
                    onEnabledOnlyChange = onEnabledOnlyChange,
                    onToggleEnabledModel = onToggleEnabledModel,
                    onOpenProvidedModel = onOpenProvidedModel,
                    onRetryCatalog = onRetryCatalog,
                    onRefreshCatalog = onRefreshCatalog,
                    lastFetchedZone = lastFetchedZone,
                    modifier = Modifier.weight(1f),
                )
            EnabledModelsSourceTabUi.BYOK ->
                SourceModelsTab(
                    state = state,
                    onEnabledOnlyChange = onEnabledOnlyChange,
                    models = state.byokModels,
                    enabledCount = state.byokEnabledCount,
                    totalCount = state.byokTotalCount,
                    keyPrefix = "byok-",
                    noModelsText = "No BYOK models configured.",
                    onSearchQueryChange = onSearchQueryChange,
                    onSortChipClick = { activeSheet = EnabledModelsActiveSheet.SORT },
                    onToggle = onToggleByokModelEnabled,
                    modifier = Modifier.weight(1f),
                )
            EnabledModelsSourceTabUi.MEDIA -> {
                if (state.mediaCatalogStatus != EnabledModelsCatalogStatusUi.LOADED) {
                    EnabledModelsCatalogStatusContent(
                        status = state.mediaCatalogStatus,
                        onRetry = onRetryProvidedMediaCatalog,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    SourceModelsTab(
                        state = state,
                        onEnabledOnlyChange = onEnabledOnlyChange,
                        models = state.mediaModels,
                        enabledCount = state.mediaEnabledCount,
                        totalCount = state.mediaTotalCount,
                        keyPrefix = "media-",
                        noModelsText = "No media models available.",
                        onSearchQueryChange = onSearchQueryChange,
                        onSortChipClick = { activeSheet = EnabledModelsActiveSheet.SORT },
                        onToggle = onToggleProvidedMediaModelEnabled,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            EnabledModelsSourceTabUi.LOCAL ->
                SourceModelsTab(
                    state = state,
                    onEnabledOnlyChange = onEnabledOnlyChange,
                    models = state.localModels,
                    enabledCount = state.localEnabledCount,
                    totalCount = state.localTotalCount,
                    keyPrefix = "local-",
                    noModelsText = "No local models configured.",
                    onSearchQueryChange = onSearchQueryChange,
                    onSortChipClick = { activeSheet = EnabledModelsActiveSheet.SORT },
                    onToggle = onToggleLocalModelEnabled,
                    modifier = Modifier.weight(1f),
                )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun EnclaveCloudModelsTab(
    state: EnabledModelsUiState,
    onSearchQueryChange: (String) -> Unit,
    onProviderChipClick: () -> Unit,
    onSortChipClick: () -> Unit,
    onAvailableOnlyChange: (Boolean) -> Unit,
    onEnabledOnlyChange: (Boolean) -> Unit,
    onToggleEnabledModel: (String, Boolean) -> Unit,
    onOpenProvidedModel: (String) -> Unit,
    onRetryCatalog: () -> Unit,
    onRefreshCatalog: () -> Unit,
    lastFetchedZone: ZoneId,
    modifier: Modifier = Modifier,
) {
    if (state.catalogStatus != EnabledModelsCatalogStatusUi.LOADED) {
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
        enabledModelsHeaderItems(
            state = state,
            onSearchQueryChange = onSearchQueryChange,
            onProviderChipClick = onProviderChipClick,
            onSortChipClick = onSortChipClick,
            onAvailableOnlyChange = onAvailableOnlyChange,
            onEnabledOnlyChange = onEnabledOnlyChange,
            onRefreshCatalog = onRefreshCatalog,
            lastFetchedZone = lastFetchedZone,
        )
        if (state.models.isEmpty()) {
            item(key = "enabled-models-empty") {
                Text(
                    text = enabledModelsEmptyText(state),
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
}

@Suppress("LongParameterList")
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceModelsTab(
    state: EnabledModelsUiState,
    onEnabledOnlyChange: (Boolean) -> Unit,
    models: List<EnabledModelUi>,
    enabledCount: Int,
    totalCount: Int,
    keyPrefix: String,
    noModelsText: String,
    onSearchQueryChange: (String) -> Unit,
    onSortChipClick: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = ShippopotamusSpacing.s24),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        item(key = "${keyPrefix}search") {
            EnclaveSearchField(
                value = state.searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = "Search models",
            )
        }
        item(key = "${keyPrefix}sort") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8)) {
                EnabledModelsSortChip(
                    sortOption = state.sortOption,
                    onClick = onSortChipClick,
                )
                EnabledOnlyChip(enabledOnly = state.enabledOnly, onEnabledOnlyChange = onEnabledOnlyChange)
            }
        }
        item(key = "${keyPrefix}count") {
            Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
                Text(
                    text = "$enabledCount of $totalCount models enabled",
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textPrimary,
                )
                state.blockedMessage?.let { message ->
                    Text(
                        text = message,
                        style = EnclaveThemeAccessor.spec.typography.bodySmall,
                        color = EnclaveThemeAccessor.colors.textMuted,
                    )
                }
            }
        }
        if (models.isEmpty()) {
            item(key = "${keyPrefix}empty") {
                Text(
                    text = sourceTabEmptyText(state = state, totalCount = totalCount, noModelsText = noModelsText),
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        } else {
            items(items = models, key = { model -> "$keyPrefix${model.id}" }) { model ->
                EnabledModelRow(
                    model = model,
                    onCheckedChange = { enabled -> onToggle(model.id, enabled) },
                )
            }
        }
    }
}

private fun sourceTabEmptyText(
    state: EnabledModelsUiState,
    totalCount: Int,
    noModelsText: String,
): String =
    when {
        totalCount == 0 -> noModelsText
        state.searchQuery.isNotBlank() -> "No models match your search."
        state.enabledOnly -> "No enabled models. Turn off Enabled only to see every model."
        else -> "No models available."
    }

@Composable
private fun EnabledOnlyChip(
    enabledOnly: Boolean,
    onEnabledOnlyChange: (Boolean) -> Unit,
) {
    EnclaveFilterChip(
        label = "Enabled only",
        selected = enabledOnly,
        onClick = { onEnabledOnlyChange(!enabledOnly) },
    )
}

@Composable
private fun EnabledModelsSortChip(
    sortOption: EnabledModelsSortOptionUi,
    onClick: () -> Unit,
) {
    val isAscending = sortOption.direction == EnabledModelsSortDirectionUi.ASCENDING
    val sortArrow = if (isAscending) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown
    EnclaveFilterChip(
        label = "Sort: ${sortOption.fieldLabel}",
        selected = false,
        onClick = onClick,
        trailingIcon = {
            Icon(
                imageVector = sortArrow,
                contentDescription = if (isAscending) "Ascending" else "Descending",
                modifier = Modifier.size(18.dp),
            )
        },
    )
}

@Composable
private fun EnabledModelsLocalOnlyList(
    state: EnabledModelsUiState,
    onToggleLocalModelEnabled: (String, Boolean) -> Unit,
    onEnabledOnlyChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = ShippopotamusSpacing.s24),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        item(key = "enabled-models-enabled-only") {
            EnabledOnlyChip(enabledOnly = state.enabledOnly, onEnabledOnlyChange = onEnabledOnlyChange)
        }
        if (state.localModels.isEmpty()) {
            item(key = "enabled-models-empty") {
                Text(
                    // Same total-zero guard as sourceTabEmptyText (ENC-1159):
                    // nothing configured is not a filter result.
                    text =
                        if (state.localTotalCount == 0) {
                            "No local models configured."
                        } else {
                            enabledModelsEmptyText(state)
                        },
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        }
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

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
private fun EnabledModelsSheets(
    state: EnabledModelsUiState,
    activeSheet: EnabledModelsActiveSheet?,
    onLabToggle: (String) -> Unit,
    onSelectAllLabs: (Boolean) -> Unit,
    onSortSelection: (EnabledModelsSortOptionUi) -> Unit,
    onDismiss: () -> Unit,
) {
    EnabledProviderPickerIfVisible(
        show = activeSheet == EnabledModelsActiveSheet.PROVIDER,
        labs = state.labs,
        selectedLabs = state.selectedLabs,
        onToggleLab = onLabToggle,
        onSelectAllLabs = onSelectAllLabs,
        onDismiss = onDismiss,
    )
    EnabledModelsSortIfVisible(
        show = activeSheet == EnabledModelsActiveSheet.SORT,
        sortOption = state.sortOption,
        onSelect = { option ->
            onSortSelection(option)
            onDismiss()
        },
        // A flip updates the sort but keeps the sheet open (ENC-1075).
        onFlipDirection = onSortSelection,
        onDismiss = onDismiss,
    )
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

/** Provider chip label from the effective lab set (ENC-1075). */
internal fun providerChipLabel(state: EnabledModelsUiState): String {
    val effective = state.selectedLabs
    return when {
        effective.size == state.labs.size -> "All providers"
        effective.isEmpty() -> "No providers"
        effective.size == 1 -> effective.single()
        else -> "${effective.size} providers"
    }
}

// ENC-943 (LongParameterList, 6 params): Cohesive input contract for this single operation.; grouping rejected: a holder would scatter the header controls the caller must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.enabledModelsHeaderItems(
    state: EnabledModelsUiState,
    onSearchQueryChange: (String) -> Unit,
    onProviderChipClick: () -> Unit,
    onSortChipClick: () -> Unit,
    onAvailableOnlyChange: (Boolean) -> Unit,
    onEnabledOnlyChange: (Boolean) -> Unit,
    onRefreshCatalog: () -> Unit,
    lastFetchedZone: ZoneId,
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
                label = providerChipLabel(state),
                selected = state.selectedLabs != state.labs.toSet(),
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
        // FlowRow wraps at large font scales instead of clipping chip
        // labels at their intrinsic width (ENC-1075 R2-8).
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8)) {
            EnabledModelsSortChip(
                sortOption = state.sortOption,
                onClick = onSortChipClick,
            )
            EnclaveFilterChip(
                label = "Available only",
                selected = state.availableOnly,
                onClick = { onAvailableOnlyChange(!state.availableOnly) },
            )
            EnabledOnlyChip(enabledOnly = state.enabledOnly, onEnabledOnlyChange = onEnabledOnlyChange)
        }
    }
    enabledModelsCountItem(state = state, onRefreshCatalog = onRefreshCatalog, lastFetchedZone = lastFetchedZone)
}

private fun LazyListScope.enabledModelsCountItem(
    state: EnabledModelsUiState,
    onRefreshCatalog: () -> Unit,
    lastFetchedZone: ZoneId,
) {
    item(key = "enabled-models-count") {
        Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
            Text(
                text = "${state.providedEnabledCount} of ${state.providedTotalCount} models enabled",
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
            )
            state.builtAtMillis?.let { builtAtMillis ->
                Text(
                    text = formatEnabledModelsLastFetched(builtAtMillis, lastFetchedZone),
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
            if (model.requiresDataCollection) {
                DataCollectionChip()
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
