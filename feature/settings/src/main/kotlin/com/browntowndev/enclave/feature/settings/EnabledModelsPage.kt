package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBackScreenHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTabScaffold
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import java.time.ZoneId

@Composable
internal fun EnabledModelsRoute(
    onNavigateBack: () -> Unit,
    onOpenProvidedModel: (String) -> Unit = {},
    viewModel: ModelConfigurationViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // Page entry clears any stale blocked message (ENC-1162).
    LaunchedEffect(Unit) { viewModel.enabledModelsHandlers.onEnabledModelsEntered() }

    EnabledModelsScreen(
        state = uiState.enabledModels,
        onNavigateBack = onNavigateBack,
        onEnabledModelsSourceTabChange = viewModel.enabledModelsHandlers::onEnabledModelsSourceTabChange,
        onEnabledModelsSearchQueryChange = viewModel.enabledModelsHandlers::onEnabledModelsSearchQueryChange,
        onEnabledModelsLabToggle = { lab ->
            viewModel.enabledModelsHandlers.onEnabledModelsLabToggle(uiState.enabledModels.labs, lab)
        },
        onEnabledModelsSelectAllLabs = { selectAll ->
            viewModel.enabledModelsHandlers.onEnabledModelsSelectAllLabs(uiState.enabledModels.labs, selectAll)
        },
        onEnabledModelsSortSelection = viewModel.enabledModelsHandlers::onEnabledModelsSortSelection,
        onEnabledModelsAvailableOnlyChange = viewModel.enabledModelsHandlers::onEnabledModelsAvailableOnlyChange,
        onEnabledModelsEnabledOnlyChange = viewModel.enabledModelsHandlers::onEnabledModelsEnabledOnlyChange,
        onToggleEnabledModel = viewModel.enabledModelsHandlers::onToggleEnabledModel,
        onToggleByokModelEnabled = viewModel.enabledModelsHandlers::onToggleByokModelEnabled,
        onToggleLocalModelEnabled = viewModel.enabledModelsHandlers::onToggleLocalModelEnabled,
        onToggleProvidedMediaModelEnabled = viewModel.enabledModelsHandlers::onToggleProvidedMediaModelEnabled,
        onRetryProvidedMediaCatalog = viewModel.enabledModelsHandlers::onRetryProvidedMediaCatalog,
        onMediaSearchQueryChange = viewModel.enabledModelsHandlers::onMediaSearchQueryChange,
        onMediaSearchCategoryChange = viewModel.enabledModelsHandlers::onMediaSearchCategoryChange,
        onMediaSearchStatusFilterChange = viewModel.enabledModelsHandlers::onMediaSearchStatusFilterChange,
        onMediaSearchSubmit = viewModel.enabledModelsHandlers::onMediaSearchSubmit,
        onRetryEnabledModelsCatalog = viewModel.enabledModelsHandlers::onRetryEnabledModelsCatalog,
        onRefreshEnabledModelsCatalog = viewModel.enabledModelsHandlers::onRefreshEnabledModelsCatalog,
        onOpenProvidedModel = onOpenProvidedModel,
    )
}

// ENC-943 (LongParameterList, 15 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnabledModelsScreen(
    state: EnabledModelsUiState,
    onNavigateBack: () -> Unit,
    onEnabledModelsSourceTabChange: (EnabledModelsSourceTabUi) -> Unit = {},
    onEnabledModelsSearchQueryChange: (String) -> Unit = {},
    onEnabledModelsLabToggle: (String) -> Unit = {},
    onEnabledModelsSelectAllLabs: (Boolean) -> Unit = {},
    onEnabledModelsSortSelection: (EnabledModelsSortOptionUi) -> Unit = {},
    onEnabledModelsAvailableOnlyChange: (Boolean) -> Unit = { _ -> },
    onEnabledModelsEnabledOnlyChange: (Boolean) -> Unit = { _ -> },
    onToggleEnabledModel: (String, Boolean) -> Unit = { _, _ -> },
    onToggleByokModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onToggleLocalModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onToggleProvidedMediaModelEnabled: (String, Boolean) -> Unit = { _, _ -> },
    onRetryProvidedMediaCatalog: () -> Unit = {},
    onMediaSearchQueryChange: (String) -> Unit = {},
    onMediaSearchCategoryChange: (String?) -> Unit = {},
    onMediaSearchStatusFilterChange: (String) -> Unit = {},
    onMediaSearchSubmit: () -> Unit = {},
    onRetryEnabledModelsCatalog: () -> Unit = {},
    onRefreshEnabledModelsCatalog: () -> Unit = {},
    onOpenProvidedModel: (String) -> Unit = {},
    lastFetchedZone: ZoneId = ZoneId.systemDefault(),
) {
    EnclaveTabScaffold(
        horizontalPadding = EnclaveThemeAccessor.screenHorizontalPadding,
        overlayTopBar = true,
        topBar = {
            EnclaveBackScreenHeader(
                title = "Enabled Models",
                onBackClick = onNavigateBack,
            )
        },
    ) { chrome ->
        Spacer(modifier = Modifier.height(chrome.top + ShippopotamusSpacing.s8))

        EnabledModelsList(
            state = state,
            onSourceTabChange = onEnabledModelsSourceTabChange,
            onSearchQueryChange = onEnabledModelsSearchQueryChange,
            onLabToggle = onEnabledModelsLabToggle,
            onSelectAllLabs = onEnabledModelsSelectAllLabs,
            onSortSelection = onEnabledModelsSortSelection,
            onAvailableOnlyChange = onEnabledModelsAvailableOnlyChange,
            onEnabledOnlyChange = onEnabledModelsEnabledOnlyChange,
            onToggleEnabledModel = onToggleEnabledModel,
            onToggleByokModelEnabled = onToggleByokModelEnabled,
            onToggleLocalModelEnabled = onToggleLocalModelEnabled,
            onToggleProvidedMediaModelEnabled = onToggleProvidedMediaModelEnabled,
            onRetryProvidedMediaCatalog = onRetryProvidedMediaCatalog,
            onMediaSearchQueryChange = onMediaSearchQueryChange,
            onMediaSearchCategoryChange = onMediaSearchCategoryChange,
            onMediaSearchStatusFilterChange = onMediaSearchStatusFilterChange,
            onMediaSearchSubmit = onMediaSearchSubmit,
            onOpenProvidedModel = onOpenProvidedModel,
            onRetryCatalog = onRetryEnabledModelsCatalog,
            onRefreshCatalog = onRefreshEnabledModelsCatalog,
            lastFetchedZone = lastFetchedZone,
            modifier = Modifier.weight(1f),
        )
    }
}

/** Nav card subtitle (ENC-1162): null until every catalog count is complete (Provided LOADED or SIGNED_OUT, Media LOADED). */
internal fun enabledModelsNavSubtitle(state: EnabledModelsUiState): String? =
    if (
        (
            state.catalogStatus == EnabledModelsCatalogStatusUi.LOADED ||
                state.catalogStatus == EnabledModelsCatalogStatusUi.SIGNED_OUT
        ) &&
        state.mediaCatalogStatus == EnabledModelsCatalogStatusUi.LOADED
    ) {
        "${state.enabledCount} of ${state.totalCount} models enabled"
    } else {
        null
    }

@Composable
internal fun EnabledModelsNavCard(
    state: EnabledModelsUiState,
    onOpenEnabledModels: () -> Unit,
) {
    EnclaveChevronCard(
        title = "Enabled Models",
        subtitle = enabledModelsNavSubtitle(state),
        subtitleTabularNumerals = true,
        footer = "Tap to enable or disable models",
        onClick = onOpenEnabledModels,
    )
}
