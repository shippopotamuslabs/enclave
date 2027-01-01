// ENC-1438 (TooManyFunctions): Enabled Models section file holds the tab lists, the shared section builder, the sheets host, and status views over EnabledModelsUiState; splitting was rejected as it would scatter one LazyColumn surface reached through EnabledModelsList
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

private enum class EnabledModelsActiveSheet {
    PROVIDER,
    SORT,
}

// Toggle blocks render above the scrolling list on every tab (ENC-1459):
// a block set while tapped deep in Browse must stay visible without
// scrolling back to the top. Refresh failures keep their Cloud/Media
// header placement and never render on BYOK or Local surfaces.
internal fun EnabledModelsBlockedReason?.toggleBlockedMessage(): String? = (this as? EnabledModelsBlockedReason.ToggleBlocked)?.message

internal fun EnabledModelsBlockedReason?.refreshFailedMessage(): String? =
    (this as? EnabledModelsBlockedReason.RefreshFailed)?.displayText

internal fun enabledModelsEmptyText(
    state: EnabledModelsUiState,
    totalCount: Int? = null,
    noModelsText: String? = null,
    includeCloudFilters: Boolean = true,
): String {
    if (totalCount == 0 && noModelsText != null) return noModelsText
    val hasSearch = state.searchQuery.isNotBlank()
    val hasAvailableOnly = hasAvailableOnlyFilter(state, includeCloudFilters)
    val hasEnabledOnly = state.enabledOnly
    val hasLab = hasLabFilter(state, includeCloudFilters)
    val activeFilterCount = listOf(hasSearch, hasAvailableOnly, hasEnabledOnly, hasLab).count { it }
    return when {
        includeCloudFilters && activeFilterCount >= 2 -> "No models match your filters."
        hasSearch -> "No models match your search."
        hasAvailableOnly -> "No available models. Turn off Available only to see every model."
        hasEnabledOnly -> "No enabled models. Turn off Enabled only to see every model."
        hasLab && state.selectedLabs.isEmpty() -> "No providers selected."
        hasLab && state.selectedLabs.size == 1 -> "No models from ${state.selectedLabs.single()}."
        hasLab -> "No models from selected providers."
        else -> "No models available."
    }
}

private fun hasAvailableOnlyFilter(
    state: EnabledModelsUiState,
    includeCloudFilters: Boolean,
): Boolean = includeCloudFilters && state.availableOnly

private fun hasLabFilter(
    state: EnabledModelsUiState,
    includeCloudFilters: Boolean,
): Boolean =
    includeCloudFilters &&
        if (state.labs.isEmpty()) {
            state.selectedLabs.isNotEmpty()
        } else {
            state.selectedLabs.size != state.labs.size
        }

internal fun enabledModelsSourceSegmentLabels(state: EnabledModelsUiState): List<String> =
    EnabledModelsSourceTabUi.entries.map { tab ->
        val count =
            when (tab) {
                EnabledModelsSourceTabUi.ENCLAVE_CLOUD -> state.cloud.totalCount
                EnabledModelsSourceTabUi.BYOK -> state.byok.totalCount
                EnabledModelsSourceTabUi.LOCAL -> state.local.totalCount
                EnabledModelsSourceTabUi.MEDIA -> state.media.rows.totalCount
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

// ENC-943 (LongMethod): Compose hoisting surface for Enabled Models tabs and actions.
@Suppress("LongMethod")
@Composable
internal fun EnabledModelsList(
    state: EnabledModelsUiState,
    actions: EnabledModelsActions = EnabledModelsActions(),
    lastFetchedZone: ZoneId = ZoneId.systemDefault(),
    modifier: Modifier = Modifier,
) {
    if (state.accountPresence == AccountPresenceUi.NO_ACCOUNT) {
        EnabledModelsLocalOnlyList(
            state = state,
            onToggleLocalModelEnabled = actions.onToggleLocalModelEnabled,
            onEnabledOnlyChange = actions.onEnabledOnlyChange,
            modifier = modifier,
        )
        return
    }
    var activeSheet by remember { mutableStateOf<EnabledModelsActiveSheet?>(null) }
    EnabledModelsSheets(
        state = state,
        activeSheet = activeSheet,
        actions =
            EnabledModelsSheetActions(
                onLabToggle = actions.onLabToggle,
                onSelectAllLabs = actions.onSelectAllLabs,
                onSortSelection = actions.onSortSelection,
                onDismiss = { activeSheet = null },
            ),
    )
    val sourceTabs = EnabledModelsSourceTabUi.entries
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        EnclaveSegmentedControl(
            options = enabledModelsSourceSegmentLabels(state),
            selectedIndex = state.sourceTab.ordinal,
            onOptionSelected = { index -> actions.onSourceTabChange(sourceTabs[index]) },
            modifier = Modifier.fillMaxWidth(),
        )
        state.blockedMessage.toggleBlockedMessage()?.let { blockedMessage ->
            EnabledModelsCatalogHeaderBlock(
                headerLabel = null,
                partnerLine = null,
                blockedMessage = blockedMessage,
                onRefreshClick = null,
            )
        }
        when (state.sourceTab) {
            EnabledModelsSourceTabUi.ENCLAVE_CLOUD ->
                EnclaveCloudModelsTab(
                    state = state,
                    actions = actions,
                    onSheetRequest = { activeSheet = it },
                    lastFetchedZone = lastFetchedZone,
                    modifier = Modifier.weight(1f),
                )
            EnabledModelsSourceTabUi.BYOK ->
                SourceModelsTab(
                    state = state,
                    actions = actions,
                    sourceTab = EnabledModelsSourceTabUi.BYOK,
                    onSortChipClick = { activeSheet = EnabledModelsActiveSheet.SORT },
                    modifier = Modifier.weight(1f),
                )
            EnabledModelsSourceTabUi.MEDIA ->
                MediaModelsTab(
                    state = state,
                    actions = actions,
                    onSortChipClick = { activeSheet = EnabledModelsActiveSheet.SORT },
                    modifier = Modifier.weight(1f),
                )
            EnabledModelsSourceTabUi.LOCAL ->
                SourceModelsTab(
                    state = state,
                    actions = actions,
                    sourceTab = EnabledModelsSourceTabUi.LOCAL,
                    onSortChipClick = { activeSheet = EnabledModelsActiveSheet.SORT },
                    modifier = Modifier.weight(1f),
                )
        }
    }
}

// Hoisted Cloud tab state and callbacks matching EnabledModelsList.
@Composable
private fun EnclaveCloudModelsTab(
    state: EnabledModelsUiState,
    actions: EnabledModelsActions,
    onSheetRequest: (EnabledModelsActiveSheet) -> Unit,
    lastFetchedZone: ZoneId,
    modifier: Modifier = Modifier,
) {
    if (state.catalogStatus != EnabledModelsCatalogStatusUi.LOADED) {
        EnabledModelsCatalogStatusContent(
            status = state.catalogStatus,
            onRetry = actions.onRetryCatalog,
            modifier = modifier,
        )
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = ShippopotamusSpacing.s24),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        cloudTabItems(
            state = state,
            actions = actions,
            onSheetRequest = onSheetRequest,
            lastFetchedZone = lastFetchedZone,
        )
    }
}

private fun LazyListScope.cloudTabItems(
    state: EnabledModelsUiState,
    actions: EnabledModelsActions,
    onSheetRequest: (EnabledModelsActiveSheet) -> Unit,
    lastFetchedZone: ZoneId,
) {
    item(key = "cloud-header") {
        EnabledModelsCatalogHeaderBlock(
            headerLabel = state.builtAtMillis?.let { formatEnabledModelsLastFetched(it, lastFetchedZone) },
            partnerLine = ENABLED_MODELS_PARTNER_LINE,
            blockedMessage = state.blockedMessage.refreshFailedMessage(),
            onRefreshClick = actions.onRefreshCatalog,
        )
    }
    modelSection(
        header =
            EnabledModelsSectionHeader(
                keyPrefix = "cloud-enabled-",
                title = "Enabled",
                count = state.cloud.enabledCount,
                caption = ENABLED_MODELS_PINNED_CAPTION,
                emptyText = "No enabled models yet.",
            ),
        models = state.cloud.enabledModels,
        onToggle = actions.onToggleEnabledModel,
        onOpenModel = actions.onOpenProvidedModel,
    )
    modelSection(
        header =
            EnabledModelsSectionHeader(
                keyPrefix = "cloud-trending-",
                title = "Trending",
                caption = ENABLED_MODELS_TRENDING_CLOUD_CAPTION,
            ),
        models = state.cloud.trendingModels,
        onToggle = actions.onToggleEnabledModel,
        onOpenModel = actions.onOpenProvidedModel,
    )
    item(key = "cloud-browse-header") {
        EnabledModelsCountSectionHeader(title = "All models", count = state.cloud.totalCount)
    }
    cloudBrowseControlsItems(state = state, actions = actions, onSheetRequest = onSheetRequest)
    if (state.cloud.models.isEmpty()) {
        item(key = "enabled-models-empty") {
            Text(
                text = enabledModelsEmptyText(state),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    } else {
        items(items = state.cloud.models, key = { model -> model.id }) { model ->
            EnabledModelRow(
                model = model,
                onCheckedChange = { enabled -> actions.onToggleEnabledModel(model.id, enabled) },
                onClick = { actions.onOpenProvidedModel(model.id) },
            )
        }
    }
}

// Hoisted Media tab callbacks passed through to the explicit search section.
@Composable
private fun MediaModelsTab(
    state: EnabledModelsUiState,
    actions: EnabledModelsActions,
    onSortChipClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.media.catalogStatus != EnabledModelsCatalogStatusUi.LOADED) {
        EnabledModelsCatalogStatusContent(
            status = state.media.catalogStatus,
            onRetry = actions.onRetryProvidedMediaCatalog,
            modifier = modifier,
        )
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = ShippopotamusSpacing.s24),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        mediaTabItems(state = state, actions = actions, onSortChipClick = onSortChipClick)
    }
}

private fun LazyListScope.mediaTabItems(
    state: EnabledModelsUiState,
    actions: EnabledModelsActions,
    onSortChipClick: () -> Unit,
) {
    item(key = "media-header") {
        EnabledModelsCatalogHeaderBlock(
            headerLabel = "Model catalog",
            partnerLine = ENABLED_MODELS_MEDIA_PARTNER_LINE,
            blockedMessage = state.blockedMessage.refreshFailedMessage(),
            onRefreshClick = actions.onRetryProvidedMediaCatalog,
        )
    }
    modelSection(
        header =
            EnabledModelsSectionHeader(
                keyPrefix = "media-enabled-",
                title = "Enabled",
                caption = ENABLED_MODELS_PINNED_CAPTION,
                emptyText = "No enabled models yet.",
            ),
        models = state.media.rows.enabledModels,
        onToggle = actions.onToggleProvidedMediaModelEnabled,
    )
    modelSection(
        header =
            EnabledModelsSectionHeader(
                keyPrefix = "media-trending-",
                title = "Trending",
                caption = ENABLED_MODELS_TRENDING_MEDIA_CAPTION,
            ),
        models = state.media.rows.trendingModels,
        onToggle = actions.onToggleProvidedMediaModelEnabled,
    )
    item(key = "media-search-header") {
        EnabledModelsCountSectionHeader(
            title = "Search",
            count =
                state.media.search.results.size
                    .takeIf { state.media.search.status == MediaSearchStatusUi.LOADED },
        )
    }
    item(key = "media-search-controls") {
        MediaExplicitSearchControls(
            search = state.media.search,
            sortOption = state.sortOption,
            handlers = actions.mediaSearch,
            onSortClick = onSortChipClick,
        )
    }
    if (state.media.search.status == MediaSearchStatusUi.LOADED) {
        items(items = state.media.search.results, key = { model -> "media-search-${model.id}" }) { model ->
            EnabledModelRow(
                model = model,
                onCheckedChange = { enabled -> actions.onToggleProvidedMediaModelEnabled(model.id, enabled) },
                onClick = null,
            )
        }
    }
}

// Cohesive BYOK/Local source tab list surface.
@Composable
private fun SourceModelsTab(
    state: EnabledModelsUiState,
    actions: EnabledModelsActions,
    sourceTab: EnabledModelsSourceTabUi,
    onSortChipClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = ShippopotamusSpacing.s24),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
    ) {
        sourceTabItems(
            state = state,
            actions = actions,
            sourceTab = sourceTab,
            onSortChipClick = onSortChipClick,
        )
    }
}

private fun LazyListScope.sourceTabItems(
    state: EnabledModelsUiState,
    actions: EnabledModelsActions,
    sourceTab: EnabledModelsSourceTabUi,
    onSortChipClick: () -> Unit,
) {
    val section: EnabledModelsSectionRowsUi
    val keyPrefix: String
    val noModelsText: String
    val onToggle: (String, Boolean) -> Unit
    when (sourceTab) {
        EnabledModelsSourceTabUi.BYOK -> {
            section = state.byok
            keyPrefix = "byok-"
            noModelsText = "No BYOK models configured."
            onToggle = actions.onToggleByokModelEnabled
        }
        EnabledModelsSourceTabUi.LOCAL -> {
            section = state.local
            keyPrefix = "local-"
            noModelsText = "No local models configured."
            onToggle = actions.onToggleLocalModelEnabled
        }
        EnabledModelsSourceTabUi.ENCLAVE_CLOUD -> error("Enclave Cloud does not use the source tab items.")
        EnabledModelsSourceTabUi.MEDIA -> error("Media does not use the source tab items.")
    }
    sourcePinnedItems(section = section, keyPrefix = keyPrefix, onToggle = onToggle)
    item(key = "${keyPrefix}browse-header") {
        EnabledModelsCountSectionHeader(title = "All models", count = section.totalCount)
    }
    sourceTabSearchAndSortItems(
        state = state,
        actions = actions,
        keyPrefix = keyPrefix,
        onSortChipClick = onSortChipClick,
    )
    if (section.models.isEmpty()) {
        item(key = "${keyPrefix}empty") {
            Text(
                text =
                    enabledModelsEmptyText(
                        state = state,
                        totalCount = section.totalCount,
                        noModelsText = noModelsText,
                        includeCloudFilters = false,
                    ),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    } else {
        items(items = section.models, key = { model -> "${keyPrefix}${model.id}" }) { model ->
            EnabledModelRow(
                model = model,
                onCheckedChange = { enabled -> onToggle(model.id, enabled) },
                onClick = null,
            )
        }
    }
}

private fun LazyListScope.sourcePinnedItems(
    section: EnabledModelsSectionRowsUi,
    keyPrefix: String,
    onToggle: (String, Boolean) -> Unit,
) {
    modelSection(
        header =
            EnabledModelsSectionHeader(
                keyPrefix = "${keyPrefix}pinned-",
                title = "Enabled",
                count = section.enabledCount,
                caption = ENABLED_MODELS_PINNED_CAPTION,
                emptyText = "No enabled models yet.",
            ),
        models = section.enabledModels,
        onToggle = onToggle,
    )
}

@Composable
private fun EnabledModelsLocalOnlyList(
    state: EnabledModelsUiState,
    onToggleLocalModelEnabled: (String, Boolean) -> Unit,
    onEnabledOnlyChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        state.blockedMessage.toggleBlockedMessage()?.let { blockedMessage ->
            EnabledModelsCatalogHeaderBlock(
                headerLabel = null,
                partnerLine = null,
                blockedMessage = blockedMessage,
                onRefreshClick = null,
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = ShippopotamusSpacing.s24),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s12),
        ) {
            localOnlyTabItems(
                state = state,
                onToggleLocalModelEnabled = onToggleLocalModelEnabled,
                onEnabledOnlyChange = onEnabledOnlyChange,
            )
        }
    }
}

private fun LazyListScope.localOnlyTabItems(
    state: EnabledModelsUiState,
    onToggleLocalModelEnabled: (String, Boolean) -> Unit,
    onEnabledOnlyChange: (Boolean) -> Unit,
) {
    modelSection(
        header =
            EnabledModelsSectionHeader(
                keyPrefix = "local-only-enabled-",
                title = "Enabled",
                count = state.local.enabledCount,
                caption = ENABLED_MODELS_PINNED_CAPTION,
                emptyText = "No enabled models yet.",
            ),
        models = state.local.enabledModels,
        onToggle = onToggleLocalModelEnabled,
    )
    item(key = "enabled-models-local-header") {
        EnabledModelsCountSectionHeader(title = "Local", count = state.local.totalCount)
    }
    item(key = "enabled-models-enabled-only") {
        EnabledOnlyChip(enabledOnly = state.enabledOnly, onEnabledOnlyChange = onEnabledOnlyChange)
    }
    if (state.local.models.isEmpty()) {
        item(key = "enabled-models-empty") {
            Text(
                text =
                    enabledModelsEmptyText(
                        state = state,
                        totalCount = state.local.totalCount,
                        noModelsText = "No local models configured.",
                        includeCloudFilters = false,
                    ),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    } else {
        items(items = state.local.models, key = { model -> "local-${model.id}" }) { model ->
            EnabledModelRow(
                model = model,
                onCheckedChange = { enabled -> onToggleLocalModelEnabled(model.id, enabled) },
                onClick = null,
            )
        }
    }
}

// Hoisted BYOK/Local search and sort items inside LazyColumn.
@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.sourceTabSearchAndSortItems(
    state: EnabledModelsUiState,
    actions: EnabledModelsActions,
    keyPrefix: String,
    onSortChipClick: () -> Unit,
) {
    item(key = "${keyPrefix}search") {
        EnclaveSearchField(
            value = state.searchQuery,
            onValueChange = actions.onSearchQueryChange,
            placeholder = "Search models",
        )
    }
    item(key = "${keyPrefix}sort") {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
        ) {
            EnabledModelsSortChip(sortOption = state.sortOption, onClick = onSortChipClick)
            EnabledOnlyChip(
                enabledOnly = state.enabledOnly,
                onEnabledOnlyChange = actions.onEnabledOnlyChange,
            )
        }
    }
}

/** Header identity and copy for one Enabled Models list section (ENC-1438 grouping). */
private data class EnabledModelsSectionHeader(
    val keyPrefix: String,
    val title: String,
    val count: Int? = null,
    val caption: String? = null,
    val emptyText: String? = null,
)

private fun LazyListScope.modelSection(
    header: EnabledModelsSectionHeader,
    models: List<EnabledModelUi>,
    onToggle: (String, Boolean) -> Unit,
    onOpenModel: ((String) -> Unit)? = null,
) {
    if (models.isEmpty() && header.emptyText == null) return
    item(key = "${header.keyPrefix}header") {
        EnabledModelsCountSectionHeader(
            title = header.title,
            count = header.count ?: models.size,
            caption = header.caption,
        )
    }
    if (models.isEmpty()) {
        item(key = "${header.keyPrefix}empty") {
            Text(
                text = header.emptyText.orEmpty(),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    } else {
        items(items = models, key = { model -> "${header.keyPrefix}${model.id}" }) { model ->
            EnabledModelRow(
                model = model,
                onCheckedChange = { enabled -> onToggle(model.id, enabled) },
                onClick = onOpenModel?.let { open -> { open(model.id) } },
            )
        }
    }
}

// Hoisted Cloud tab search and chip controls inside LazyColumn.
@OptIn(ExperimentalLayoutApi::class)
private fun LazyListScope.cloudBrowseControlsItems(
    state: EnabledModelsUiState,
    actions: EnabledModelsActions,
    onSheetRequest: (EnabledModelsActiveSheet) -> Unit,
) {
    item(key = "enabled-models-search") {
        EnclaveSearchField(
            value = state.searchQuery,
            onValueChange = actions.onSearchQueryChange,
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
                    onClick = { onSheetRequest(EnabledModelsActiveSheet.PROVIDER) },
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
                onClick = { onSheetRequest(EnabledModelsActiveSheet.SORT) },
            )
            EnclaveFilterChip(
                label = "Available only",
                selected = state.availableOnly,
                onClick = { actions.onAvailableOnlyChange(!state.availableOnly) },
            )
            EnabledOnlyChip(
                enabledOnly = state.enabledOnly,
                onEnabledOnlyChange = actions.onEnabledOnlyChange,
            )
        }
    }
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

/** Lab/sort selection callbacks plus dismiss for the Enabled Models sheets (ENC-1438 grouping). */
private data class EnabledModelsSheetActions(
    val onLabToggle: (String) -> Unit,
    val onSelectAllLabs: (Boolean) -> Unit,
    val onSortSelection: (EnabledModelsSortOptionUi) -> Unit,
    val onDismiss: () -> Unit,
)

@Composable
private fun EnabledModelsSheets(
    state: EnabledModelsUiState,
    activeSheet: EnabledModelsActiveSheet?,
    actions: EnabledModelsSheetActions,
) {
    EnabledProviderPickerIfVisible(
        show = activeSheet == EnabledModelsActiveSheet.PROVIDER,
        selection =
            ProviderLabSelection(
                labs = state.labs,
                selectedLabs = state.selectedLabs,
                onToggleLab = actions.onLabToggle,
                onSelectAllLabs = actions.onSelectAllLabs,
            ),
        onDismiss = actions.onDismiss,
    )
    EnabledModelsSortIfVisible(
        show = activeSheet == EnabledModelsActiveSheet.SORT,
        sortOption = state.sortOption,
        sourceTab = state.sourceTab,
        onOptionSelected = { option ->
            actions.onSortSelection(option)
            // Picking a new field dismisses; flipping the same field stays open.
            if (option.sort != state.sortOption.sort) actions.onDismiss()
        },
        onDismiss = actions.onDismiss,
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
                    .border(width = 1.dp, color = enclaveBorderColor(), shape = shape)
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
