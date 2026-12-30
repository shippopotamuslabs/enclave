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

private enum class EnabledModelsActiveSheet {
    PROVIDER,
    SORT,
}

// Cloud/Media refresh failures must not render on BYOK or Local surfaces; only toggle blocks show there.
internal fun EnabledModelsBlockedReason?.toggleBlockedMessage(): String? =
    (this as? EnabledModelsBlockedReason.ToggleBlocked)?.message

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
                EnabledModelsSourceTabUi.ENCLAVE_CLOUD -> state.cloud.totalCount
                EnabledModelsSourceTabUi.BYOK -> state.byok.totalCount
                EnabledModelsSourceTabUi.LOCAL -> state.local.totalCount
                EnabledModelsSourceTabUi.MEDIA -> state.media.totalCount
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
    mediaSearchHandlers: MediaSearchHandlers = MediaSearchHandlers(),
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
                    enabledModels = state.byok.enabledModels,
                    models = state.byok.models,
                    enabledCount = state.byok.enabledCount,
                    totalCount = state.byok.totalCount,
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
                    mediaSearchHandlers = mediaSearchHandlers,
                    onToggle = onToggleProvidedMediaModelEnabled,
                    modifier = Modifier.weight(1f),
                )
            EnabledModelsSourceTabUi.LOCAL ->
                SourceModelsTab(
                    state = state,
                    enabledModels = state.local.enabledModels,
                    models = state.local.models,
                    enabledCount = state.local.enabledCount,
                    totalCount = state.local.totalCount,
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
                blockedMessage = state.blockedMessage?.displayText,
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
    modelSection(
        keyPrefix = "cloud-enabled-",
        title = "Enabled",
        count = state.cloud.enabledCount,
        caption = ENABLED_MODELS_PINNED_CAPTION,
        models = state.cloud.enabledModels,
        onToggle = onToggleEnabledModel,
        onOpenModel = onOpenProvidedModel,
        emptyText = "No enabled models yet.",
    )
    if (state.cloud.trendingModels.isNotEmpty()) {
        modelSection(
            keyPrefix = "cloud-trending-",
            title = "Trending",
            caption = ENABLED_MODELS_TRENDING_CLOUD_CAPTION,
            models = state.cloud.trendingModels,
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
    mediaSearchHandlers: MediaSearchHandlers,
    onToggle: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.media.catalogStatus != EnabledModelsCatalogStatusUi.LOADED) {
        EnabledModelsCatalogStatusContent(
            status = state.media.catalogStatus,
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
                blockedMessage = state.blockedMessage?.displayText,
                onRefreshClick = onRetryProvidedMediaCatalog,
            )
        }
        mediaModelsBody(
            state = state,
            onSortChipClick = onSortChipClick,
            mediaSearchHandlers = mediaSearchHandlers,
            onToggle = onToggle,
        )
    }
}

// Hoisted Media tab LazyListScope section builder.
private fun LazyListScope.mediaModelsBody(
    state: EnabledModelsUiState,
    onSortChipClick: () -> Unit,
    mediaSearchHandlers: MediaSearchHandlers,
    onToggle: (String, Boolean) -> Unit,
) {
    modelSection(
        keyPrefix = "media-enabled-",
        title = "Enabled",
        caption = ENABLED_MODELS_PINNED_CAPTION,
        models = state.media.enabledModels,
        onToggle = onToggle,
        emptyText = "No enabled models yet.",
    )
    if (state.media.trendingModels.isNotEmpty()) {
        modelSection(
            keyPrefix = "media-trending-",
            title = "Trending",
            caption = ENABLED_MODELS_TRENDING_MEDIA_CAPTION,
            models = state.media.trendingModels,
            onToggle = onToggle,
        )
    }
    item(key = "media-search-header") {
        EnabledModelsCountSectionHeader(
            title = "Search",
            count = state.media.search.results.size.takeIf { state.media.search.status == MediaSearchStatusUi.LOADED },
        )
    }
    item(key = "media-search-controls") {
        MediaExplicitSearchControls(
            search = state.media.search,
            sortOption = state.sortOption,
            handlers = mediaSearchHandlers,
            onSortClick = onSortChipClick,
        )
    }
    if (state.media.search.status == MediaSearchStatusUi.LOADED && state.media.search.results.isNotEmpty()) {
        items(items = state.media.search.results, key = { model -> "media-search-${model.id}" }) { model ->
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
        state.blockedMessage.toggleBlockedMessage()?.let { message ->
            item(key = "${keyPrefix}blocked") {
                EnabledModelsCatalogHeaderBlock(
                    headerLabel = null,
                    partnerLine = null,
                    blockedMessage = message,
                    onRefreshClick = null,
                )
            }
        }
        modelSection(
            keyPrefix = "${keyPrefix}pinned-", title = "Enabled", count = enabledCount,
            caption = ENABLED_MODELS_PINNED_CAPTION, models = enabledModels, onToggle = onToggle,
            emptyText = "No enabled models yet.",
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

// ENC-943 (LongParameterList, 8 params): Pinned and trending sections share this one header-and-rows surface.
@Suppress("LongParameterList")
private fun LazyListScope.modelSection(
    keyPrefix: String,
    title: String,
    count: Int? = null,
    caption: String? = null,
    models: List<EnabledModelUi>,
    onToggle: (String, Boolean) -> Unit,
    onOpenModel: ((String) -> Unit)? = null,
    emptyText: String? = null,
) {
    if (models.isEmpty() && emptyText == null) return
    item(key = "${keyPrefix}header") {
        EnabledModelsCountSectionHeader(
            title = title,
            count = count ?: models.size,
            caption = caption,
        )
    }
    if (models.isEmpty()) {
        item(key = "${keyPrefix}empty") {
            Text(
                text = emptyText.orEmpty(),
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
        EnabledModelsCountSectionHeader(title = "All models", count = state.cloud.totalCount)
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
        modelSection(
            keyPrefix = "local-only-enabled-",
            title = "Enabled",
            count = state.local.enabledCount,
            caption = ENABLED_MODELS_PINNED_CAPTION,
            models = state.local.enabledModels,
            onToggle = onToggleLocalModelEnabled,
            emptyText = "No enabled models yet.",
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
                        if (state.local.totalCount == 0) {
                            "No local models configured."
                        } else {
                            enabledModelsEmptyText(state)
                        },
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            }
        } else {
            items(items = state.local.models, key = { model -> "local-${model.id}" }) { model ->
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
