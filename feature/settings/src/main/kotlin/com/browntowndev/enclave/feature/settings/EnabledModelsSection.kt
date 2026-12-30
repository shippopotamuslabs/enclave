// ENC-943 (TooManyFunctions, 11 functions): Enabled Models section surface; grouping rejected: extracting would scatter this cohesive section surface across files callers must reach through.
@file:Suppress("TooManyFunctions")

package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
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
internal const val ENABLED_MODELS_REFRESH_FAILED_MESSAGE =
    "Could not refresh models. Check your connection and try again."

private enum class EnabledModelsActiveSheet {
    PROVIDER,
    SORT,
}

// Cloud/Media refresh failures must not render on BYOK or Local surfaces.
// Toggle-block messages keep their own surface, so they pass through unchanged.
internal fun sourceTabBlockedMessage(blockedMessage: String?): String? =
    blockedMessage?.takeIf { it != ENABLED_MODELS_REFRESH_FAILED_MESSAGE }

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

internal fun providerChipLabel(state: EnabledModelsUiState): String {
    val effective = state.selectedLabs
    return when {
        effective.size == state.labs.size -> "All providers"
        effective.isEmpty() -> "No providers"
        effective.size == 1 -> effective.single()
        else -> "${effective.size} providers"
    }
}

// ENC-943 (LongParameterList, LongMethod): Compose hoisting surface for Enabled Models tabs and actions.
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
    onMediaSearchQueryChange: (String) -> Unit = {},
    onMediaSearchCategoryChange: (String?) -> Unit = {},
    onMediaSearchStatusFilterChange: (String) -> Unit = {},
    onMediaSearchSubmit: () -> Unit = {},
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
                    enabledModels = state.byokEnabledModels,
                    models = state.byokModels,
                    enabledCount = state.byokEnabledCount,
                    totalCount = state.byokTotalCount,
                    keyPrefix = "byok-",
                    noModelsText = "No BYOK models configured.",
                    onSearchQueryChange = onSearchQueryChange,
                    onSortChipClick = { activeSheet = EnabledModelsActiveSheet.SORT },
                    onEnabledOnlyChange = onEnabledOnlyChange,
                    onToggle = onToggleByokModelEnabled,
                    modifier = Modifier.weight(1f),
                )
            EnabledModelsSourceTabUi.MEDIA ->
                MediaModelsTab(
                    state = state,
                    onRetryProvidedMediaCatalog = onRetryProvidedMediaCatalog,
                    onSortChipClick = { activeSheet = EnabledModelsActiveSheet.SORT },
                    onMediaSearchQueryChange = onMediaSearchQueryChange,
                    onMediaSearchCategoryChange = onMediaSearchCategoryChange,
                    onMediaSearchStatusFilterChange = onMediaSearchStatusFilterChange,
                    onMediaSearchSubmit = onMediaSearchSubmit,
                    onToggle = onToggleProvidedMediaModelEnabled,
                    modifier = Modifier.weight(1f),
                )
            EnabledModelsSourceTabUi.LOCAL ->
                SourceModelsTab(
                    state = state,
                    enabledModels = state.localEnabledModels,
                    models = state.localModels,
                    enabledCount = state.localEnabledCount,
                    totalCount = state.localTotalCount,
                    keyPrefix = "local-",
                    noModelsText = "No local models configured.",
                    onSearchQueryChange = onSearchQueryChange,
                    onSortChipClick = { activeSheet = EnabledModelsActiveSheet.SORT },
                    onEnabledOnlyChange = onEnabledOnlyChange,
                    onToggle = onToggleLocalModelEnabled,
                    modifier = Modifier.weight(1f),
                )
        }
    }
}

// Hoisted Cloud tab state and callbacks matching EnabledModelsList.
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
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        item(key = "cloud-header") {
            EnabledModelsCatalogHeaderBlock(
                headerLabel = state.builtAtMillis?.let { formatEnabledModelsLastFetched(it, lastFetchedZone) },
                partnerLine = ENABLED_MODELS_PARTNER_LINE,
                blockedMessage = state.blockedMessage,
                onRefreshClick = onRefreshCatalog,
            )
        }
        cloudModelsBody(
            state = state,
            onSearchQueryChange = onSearchQueryChange,
            onProviderChipClick = onProviderChipClick,
            onSortChipClick = onSortChipClick,
            onAvailableOnlyChange = onAvailableOnlyChange,
            onEnabledOnlyChange = onEnabledOnlyChange,
            onToggleEnabledModel = onToggleEnabledModel,
            onOpenProvidedModel = onOpenProvidedModel,
        )
    }
}

// Hoisted Cloud tab LazyListScope section builder.
@Suppress("LongParameterList")
private fun LazyListScope.cloudModelsBody(
    state: EnabledModelsUiState,
    onSearchQueryChange: (String) -> Unit,
    onProviderChipClick: () -> Unit,
    onSortChipClick: () -> Unit,
    onAvailableOnlyChange: (Boolean) -> Unit,
    onEnabledOnlyChange: (Boolean) -> Unit,
    onToggleEnabledModel: (String, Boolean) -> Unit,
    onOpenProvidedModel: (String) -> Unit,
) {
    pinnedEnabledSection(
        keyPrefix = "cloud-enabled-",
        models = state.enabledModels,
        enabledCount = state.providedEnabledCount,
        onToggle = onToggleEnabledModel,
        onOpenModel = onOpenProvidedModel,
    )
    if (state.trendingModels.isNotEmpty()) {
        trendingSection(
            keyPrefix = "cloud-trending-",
            models = state.trendingModels,
            caption = ENABLED_MODELS_TRENDING_CLOUD_CAPTION,
            onToggle = onToggleEnabledModel,
            onOpenModel = onOpenProvidedModel,
        )
    }
    cloudBrowseHeaderItems(
        state = state,
        onSearchQueryChange = onSearchQueryChange,
        onProviderChipClick = onProviderChipClick,
        onSortChipClick = onSortChipClick,
        onAvailableOnlyChange = onAvailableOnlyChange,
        onEnabledOnlyChange = onEnabledOnlyChange,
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
                onCheckedChange = { onToggleEnabledModel(model.id, it) },
                onClick = { onOpenProvidedModel(model.id) },
            )
        }
    }
}

// Hoisted Media tab callbacks passed through to the explicit search section.
@Suppress("LongParameterList")
@Composable
private fun MediaModelsTab(
    state: EnabledModelsUiState,
    onRetryProvidedMediaCatalog: () -> Unit,
    onSortChipClick: () -> Unit,
    onMediaSearchQueryChange: (String) -> Unit,
    onMediaSearchCategoryChange: (String?) -> Unit,
    onMediaSearchStatusFilterChange: (String) -> Unit,
    onMediaSearchSubmit: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.mediaCatalogStatus != EnabledModelsCatalogStatusUi.LOADED) {
        EnabledModelsCatalogStatusContent(
            status = state.mediaCatalogStatus,
            onRetry = onRetryProvidedMediaCatalog,
            modifier = modifier,
        )
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = ShippopotamusSpacing.s24),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        item(key = "media-header") {
            EnabledModelsCatalogHeaderBlock(
                headerLabel = "Model catalog",
                partnerLine = ENABLED_MODELS_MEDIA_PARTNER_LINE,
                blockedMessage = state.blockedMessage,
                onRefreshClick = onRetryProvidedMediaCatalog,
            )
        }
        mediaModelsBody(
            state = state,
            onSortChipClick = onSortChipClick,
            onMediaSearchQueryChange = onMediaSearchQueryChange,
            onMediaSearchCategoryChange = onMediaSearchCategoryChange,
            onMediaSearchStatusFilterChange = onMediaSearchStatusFilterChange,
            onMediaSearchSubmit = onMediaSearchSubmit,
            onToggle = onToggle,
        )
    }
}

// Hoisted Media tab LazyListScope section builder.
@Suppress("LongParameterList")
private fun LazyListScope.mediaModelsBody(
    state: EnabledModelsUiState,
    onSortChipClick: () -> Unit,
    onMediaSearchQueryChange: (String) -> Unit,
    onMediaSearchCategoryChange: (String?) -> Unit,
    onMediaSearchStatusFilterChange: (String) -> Unit,
    onMediaSearchSubmit: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
) {
    pinnedEnabledSection("media-enabled-", state.mediaEnabledModels, state.mediaEnabledCount, onToggle)
    if (state.mediaTrendingModels.isNotEmpty()) {
        trendingSection("media-trending-", state.mediaTrendingModels, ENABLED_MODELS_TRENDING_MEDIA_CAPTION, onToggle)
    }
    item(key = "media-search-header") {
        EnabledModelsCountSectionHeader(
            title = "Search",
            count = state.mediaSearch.results.size.takeIf { state.mediaSearch.status == MediaSearchStatusUi.LOADED },
        )
    }
    item(key = "media-search-controls") {
        MediaExplicitSearchControls(
            search = state.mediaSearch,
            sortOption = state.sortOption,
            onQueryChange = onMediaSearchQueryChange,
            onCategoryChange = onMediaSearchCategoryChange,
            onStatusChange = onMediaSearchStatusFilterChange,
            onSortClick = onSortChipClick,
            onSearchSubmit = onMediaSearchSubmit,
        )
    }
    if (state.mediaSearch.status == MediaSearchStatusUi.LOADED && state.mediaSearch.results.isNotEmpty()) {
        items(items = state.mediaSearch.results, key = { model -> "media-search-${model.id}" }) { model ->
            EnabledModelRow(model = model, onCheckedChange = { onToggle(model.id, it) })
        }
    }
}

// Cohesive BYOK/Local source tab list surface.
@OptIn(ExperimentalLayoutApi::class)
@Suppress("LongParameterList")
@Composable
private fun SourceModelsTab(
    state: EnabledModelsUiState,
    enabledModels: List<EnabledModelUi>,
    models: List<EnabledModelUi>,
    enabledCount: Int,
    totalCount: Int,
    keyPrefix: String,
    noModelsText: String,
    onSearchQueryChange: (String) -> Unit,
    onSortChipClick: () -> Unit,
    onEnabledOnlyChange: (Boolean) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = ShippopotamusSpacing.s24),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        sourceTabBlockedMessage(state.blockedMessage)?.let { message ->
            item(key = "${keyPrefix}blocked") {
                EnabledModelsCatalogHeaderBlock(
                    headerLabel = null,
                    partnerLine = null,
                    blockedMessage = message,
                    onRefreshClick = null,
                )
            }
        }
        pinnedEnabledSection(
            keyPrefix = "${keyPrefix}pinned-",
            models = enabledModels,
            enabledCount = enabledCount,
            onToggle = onToggle,
        )
        item(key = "${keyPrefix}browse-header") {
            EnabledModelsCountSectionHeader(title = "All models", count = totalCount)
        }
        item(key = "${keyPrefix}search") {
            EnclaveSearchField(
                value = state.searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = "Search models",
            )
        }
        item(key = "${keyPrefix}sort") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
                verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
            ) {
                EnabledModelsSortChip(sortOption = state.sortOption, onClick = onSortChipClick)
                EnabledOnlyChip(enabledOnly = state.enabledOnly, onEnabledOnlyChange = onEnabledOnlyChange)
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

private fun LazyListScope.pinnedEnabledSection(
    keyPrefix: String,
    models: List<EnabledModelUi>,
    enabledCount: Int,
    onToggle: (String, Boolean) -> Unit,
    onOpenModel: ((String) -> Unit)? = null,
) {
    item(key = "${keyPrefix}header") {
        EnabledModelsCountSectionHeader(
            title = "Enabled",
            count = enabledCount,
            caption = ENABLED_MODELS_PINNED_CAPTION,
        )
    }
    if (models.isEmpty()) {
        item(key = "${keyPrefix}empty") {
            Text(
                text = "No enabled models yet.",
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    } else {
        items(items = models, key = { model -> "$keyPrefix${model.id}" }) { model ->
            EnabledModelRow(
                model = model,
                onCheckedChange = { enabled -> onToggle(model.id, enabled) },
                onClick = onOpenModel?.let { open -> { open(model.id) } },
            )
        }
    }
}

private fun LazyListScope.trendingSection(
    keyPrefix: String,
    models: List<EnabledModelUi>,
    caption: String,
    onToggle: (String, Boolean) -> Unit,
    onOpenModel: ((String) -> Unit)? = null,
) {
    item(key = "${keyPrefix}header") {
        EnabledModelsCountSectionHeader(
            title = "Trending",
            count = models.size,
            caption = caption,
        )
    }
    items(items = models, key = { model -> "$keyPrefix${model.id}" }) { model ->
        EnabledModelRow(
            model = model,
            onCheckedChange = { enabled -> onToggle(model.id, enabled) },
            onClick = onOpenModel?.let { open -> { open(model.id) } },
        )
    }
}

// Hoisted Cloud tab header controls inside LazyColumn.
@Suppress("LongParameterList")
@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.cloudBrowseHeaderItems(
    state: EnabledModelsUiState,
    onSearchQueryChange: (String) -> Unit,
    onProviderChipClick: () -> Unit,
    onSortChipClick: () -> Unit,
    onAvailableOnlyChange: (Boolean) -> Unit,
    onEnabledOnlyChange: (Boolean) -> Unit,
) {
    item(key = "cloud-browse-header") {
        EnabledModelsCountSectionHeader(title = "All models", count = state.providedTotalCount)
    }
    item(key = "enabled-models-search") {
        EnclaveSearchField(
            value = state.searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = "Search models",
        )
    }
    item(key = "enabled-models-sorts") {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
        ) {
            if (state.labs.isNotEmpty()) {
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
private fun EnabledModelsLocalOnlyList(
    state: EnabledModelsUiState,
    onToggleLocalModelEnabled: (String, Boolean) -> Unit,
    onEnabledOnlyChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = ShippopotamusSpacing.s24),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        pinnedEnabledSection(
            keyPrefix = "local-only-enabled-",
            models = state.localEnabledModels,
            enabledCount = state.localEnabledCount,
            onToggle = onToggleLocalModelEnabled,
        )
        item(key = "enabled-models-local-header") {
            EnabledModelsCountSectionHeader(title = "Local", count = state.localTotalCount)
        }
        item(key = "enabled-models-enabled-only") {
            EnabledOnlyChip(enabledOnly = state.enabledOnly, onEnabledOnlyChange = onEnabledOnlyChange)
        }
        if (state.localModels.isEmpty()) {
            item(key = "enabled-models-empty") {
                Text(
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
        } else {
            items(items = state.localModels, key = { model -> "local-${model.id}" }) { model ->
                EnabledModelRow(
                    model = model,
                    onCheckedChange = { enabled -> onToggleLocalModelEnabled(model.id, enabled) },
                )
            }
        }
    }
}

// ENC-943: Compose hoisting surface for the modal provider picker and sort sheets.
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
        sourceTab = state.sourceTab,
        onSelect = { option ->
            onSortSelection(option)
            onDismiss()
        },
        onFlipDirection = { option -> onSortSelection(option) },
        onDismiss = onDismiss,
    )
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
