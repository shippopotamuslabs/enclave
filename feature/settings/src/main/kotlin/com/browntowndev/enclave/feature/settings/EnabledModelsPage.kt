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

    val handlers = viewModel.enabledModelsHandlers
    val toggleHandlers = viewModel.enabledModelToggleHandlers
    val mediaSearchHandlers = viewModel.enabledMediaSearchHandlers
    val actions =
        EnabledModelsActions(
            onSourceTabChange = handlers::onEnabledModelsSourceTabChange,
            onSearchQueryChange = handlers::onEnabledModelsSearchQueryChange,
            onLabToggle = { lab -> handlers.onEnabledModelsLabToggle(uiState.enabledModels.labs, lab) },
            onSelectAllLabs = { selectAll ->
                handlers.onEnabledModelsSelectAllLabs(uiState.enabledModels.labs, selectAll)
            },
            onSortSelection = handlers::onEnabledModelsSortSelection,
            onAvailableOnlyChange = handlers::onEnabledModelsAvailableOnlyChange,
            onEnabledOnlyChange = handlers::onEnabledModelsEnabledOnlyChange,
            onToggleEnabledModel = toggleHandlers::onToggleEnabledModel,
            onToggleByokModelEnabled = toggleHandlers::onToggleByokModelEnabled,
            onToggleLocalModelEnabled = toggleHandlers::onToggleLocalModelEnabled,
            onToggleProvidedMediaModelEnabled = toggleHandlers::onToggleProvidedMediaModelEnabled,
            onRetryProvidedMediaCatalog = mediaSearchHandlers::onRetryProvidedMediaCatalog,
            mediaSearch =
                MediaSearchHandlers(
                    onQueryChange = mediaSearchHandlers::onMediaSearchQueryChange,
                    onCategoryChange = mediaSearchHandlers::onMediaSearchCategoryChange,
                    onStatusFilterChange = mediaSearchHandlers::onMediaSearchStatusFilterChange,
                    onSubmit = mediaSearchHandlers::onMediaSearchSubmit,
                ),
            onRetryCatalog = handlers::onRetryEnabledModelsCatalog,
            onRefreshCatalog = handlers::onRefreshEnabledModelsCatalog,
            onOpenProvidedModel = onOpenProvidedModel,
        )
    EnabledModelsScreen(
        state = uiState.enabledModels,
        onNavigateBack = onNavigateBack,
        actions = actions,
    )
}

// Hoisted Enabled Models screen state and callback surface.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnabledModelsScreen(
    state: EnabledModelsUiState,
    onNavigateBack: () -> Unit,
    actions: EnabledModelsActions = EnabledModelsActions(),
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
            actions = actions,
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
        state.media.catalogStatus == EnabledModelsCatalogStatusUi.LOADED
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
