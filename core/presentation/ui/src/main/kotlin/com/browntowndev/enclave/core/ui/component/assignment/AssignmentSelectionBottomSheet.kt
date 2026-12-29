package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetTabRow

// ENC-943 (LongParameterList, 14 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssignmentSelectionBottomSheet(
    slotLabel: String,
    localAssets: List<LocalModelAssetUi>,
    apiAssets: List<ApiModelAssetUi>,
    ttsAssets: List<TtsProviderAssetUi>,
    liveVoiceAssets: List<LiveVoiceProviderAssetUi>,
    mediaAssets: List<MediaProviderAssetUi>,
    onDismiss: () -> Unit,
    onSelect: (AssignmentSelection) -> Unit,
    providedAssets: List<ProvidedModelAssetUi> = emptyList(),
    selectedProvidedModelId: String? = null,
    initialSelection: AssignmentSelection? = null,
    initialTab: AssignmentSelectionTab? = null,
    chrome: AssignmentPickerChrome? = null,
    headerTitle: String? = null,
    errorMessage: String? = null,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
    ) {
        AssignmentSelectionContent(
            modifier = Modifier.fillMaxWidth(),
            slotLabel = slotLabel,
            localAssets = localAssets,
            apiAssets = apiAssets,
            ttsAssets = ttsAssets,
            liveVoiceAssets = liveVoiceAssets,
            mediaAssets = mediaAssets,
            providedAssets = providedAssets,
            selectedProvidedModelId = selectedProvidedModelId,
            initialSelection = initialSelection,
            initialTab = initialTab,
            chrome = chrome,
            headerTitle = headerTitle,
            errorMessage = errorMessage,
            onDismiss = onDismiss,
            onSelect = onSelect,
        )
    }
}

/**
 * Tabs of the assignment picker, in display order. Each entry carries its
 * display title so a rename touches this declaration only, and content
 * dispatch switches on the entry — never on the title string.
 */
enum class AssignmentSelectionTab(
    val title: String,
) {
    Local("Local Models"),
    Api("BYOK"),
    Provided("Enclave Cloud"),
    Tts("TTS Providers"),
    LiveVoice("Live Voice Providers"),
    Media("Media Providers"),
    ;
}

internal sealed interface AssignmentSelectionView {
    data object AssetList : AssignmentSelectionView

    data class LocalConfigList(
        val asset: LocalModelAssetUi,
    ) : AssignmentSelectionView

    data class ApiConfigList(
        val asset: ApiModelAssetUi,
    ) : AssignmentSelectionView

    // ENC-1311: provider rows for the preset-bearing provider tabs open a
    // preset list (that provider's assets); selection happens on a preset.
    data class TtsConfigList(
        val provider: ApiProviderUi,
        val assets: List<TtsProviderAssetUi>,
    ) : AssignmentSelectionView

    data class LiveVoiceConfigList(
        val provider: ApiProviderUi,
        val assets: List<LiveVoiceProviderAssetUi>,
    ) : AssignmentSelectionView

    data class MediaConfigList(
        val provider: ApiProviderUi,
        val assets: List<MediaProviderAssetUi>,
    ) : AssignmentSelectionView
}

// ENC-943 (LongParameterList, 16 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssignmentSelectionContent(
    slotLabel: String,
    localAssets: List<LocalModelAssetUi>,
    apiAssets: List<ApiModelAssetUi>,
    ttsAssets: List<TtsProviderAssetUi>,
    liveVoiceAssets: List<LiveVoiceProviderAssetUi>,
    mediaAssets: List<MediaProviderAssetUi>,
    onDismiss: () -> Unit,
    onBack: (() -> Unit)? = null,
    onSelect: (AssignmentSelection) -> Unit,
    providedAssets: List<ProvidedModelAssetUi> = emptyList(),
    selectedProvidedModelId: String? = null,
    initialSelection: AssignmentSelection? = null,
    initialTab: AssignmentSelectionTab? = null,
    chrome: AssignmentPickerChrome? = null,
    headerTitle: String? = null,
    errorMessage: String? = null,
    modifier: Modifier = Modifier,
) {
    val allLists =
        AssignmentAssetLists(
            localAssets = localAssets,
            apiAssets = apiAssets,
            providedAssets = providedAssets,
            ttsAssets = ttsAssets,
            liveVoiceAssets = liveVoiceAssets,
            mediaAssets = mediaAssets,
        )
    // Single sealed selection (F5). Preselection is gated on visible
    // membership (F2) for every selection kind so stale/hidden ids never
    // enable Confirm with an invisible selection.
    val effectiveInitialSelection =
        initialSelection ?: selectedProvidedModelId?.let(AssignmentSelection::Provided)
    val selectionState = rememberAssignmentSelectionState(allLists, effectiveInitialSelection)
    var selection by selectionState
    val availableTabs = rememberAssignmentTabs(assignmentTabAvailability(allLists), chrome = chrome)
    val selectedTabState = rememberSelectedAssignmentTab(availableTabs, initialTab)
    var viewState by remember { mutableStateOf<AssignmentSelectionView>(AssignmentSelectionView.AssetList) }
    val pickerQueryState = remember { mutableStateOf("") }
    val pickerSortState = remember { mutableStateOf(AssignmentPickerSort.Name) }
    val visibleLists =
        visibleAssignmentLists(allLists, chrome, pickerQueryState.value, pickerSortState.value)

    val title = headerTitle ?: "Assign Model to $slotLabel"

    Column(modifier = modifier.fillMaxWidth()) {
        AssignmentSelectionHeader(
            viewState = viewState,
            title = title,
            onDismiss = onDismiss,
            onBack = onBack,
            onViewStateChange = { viewState = it },
        )

        AssignmentSelectionAnimatedContent(
            viewState = viewState,
            pickerContent =
                AssignmentPickerContentState(
                    lists = visibleLists,
                    chromeState = assignmentPickerChromeState(chrome, allLists, pickerQueryState, pickerSortState),
                ),
            tabState = AssignmentTabState(tabs = availableTabs, selectedTabState = selectedTabState),
            selectionState = selectionState,
            callbacks =
                AssignmentSelectionCallbacks(
                    onTabSelected = { selectedTabState.value = it },
                    onSelectionChange = { selection = it },
                    onOpenLocalConfig = { viewState = AssignmentSelectionView.LocalConfigList(it) },
                    onOpenApiConfig = { viewState = AssignmentSelectionView.ApiConfigList(it) },
                    onOpenTtsConfig = { p, a -> viewState = AssignmentSelectionView.TtsConfigList(p, a) },
                    onOpenLiveVoiceConfig = { p, a -> viewState = AssignmentSelectionView.LiveVoiceConfigList(p, a) },
                    onOpenMediaConfig = { p, a -> viewState = AssignmentSelectionView.MediaConfigList(p, a) },
                ),
        )

        // ENC-1311: a sheet-action failure renders inside the sheet, where
        // the user can see it; the app snackbar sits under the sheet window.
        AssignmentSelectionErrorMessage(errorMessage)

        AssignmentSelectionFooterRow(
            selection = selection,
            onDismiss = onDismiss,
            onSelect = onSelect,
        )
    }
}

internal class AssignmentAssetLists(
    val localAssets: List<LocalModelAssetUi>,
    val apiAssets: List<ApiModelAssetUi>,
    val providedAssets: List<ProvidedModelAssetUi>,
    val ttsAssets: List<TtsProviderAssetUi>,
    val liveVoiceAssets: List<LiveVoiceProviderAssetUi>,
    val mediaAssets: List<MediaProviderAssetUi>,
)

internal class AssignmentPickerContentState(
    val lists: AssignmentAssetLists,
    val chromeState: AssignmentPickerChromeState,
)

internal data class AssignmentTabAvailability(
    val hasLocalTab: Boolean,
    val hasApiTab: Boolean,
    val hasProvidedTab: Boolean,
    val hasTtsTab: Boolean,
    val hasLiveVoiceTab: Boolean,
    val hasMediaTab: Boolean,
)

@Composable
private fun rememberAssignmentTabs(
    availability: AssignmentTabAvailability,
    chrome: AssignmentPickerChrome?,
): List<AssignmentSelectionTab> =
    remember(availability, chrome) {
        val legacyTabs =
            AssignmentSelectionTab.entries.filter { tab ->
                when (tab) {
                    AssignmentSelectionTab.Local -> availability.hasLocalTab
                    AssignmentSelectionTab.Api -> availability.hasApiTab
                    AssignmentSelectionTab.Provided -> availability.hasProvidedTab
                    AssignmentSelectionTab.Tts -> availability.hasTtsTab
                    AssignmentSelectionTab.LiveVoice -> availability.hasLiveVoiceTab
                    AssignmentSelectionTab.Media -> availability.hasMediaTab
                }
            }
        if (chrome?.chatTabOrder == true) chatOrderedTabs(legacyTabs) else legacyTabs
    }

// A null initial tab (the production default) selects the first available
// tab. A requested tab that is not available falls back to that first tab
// instead of indexing past the available list.
@Composable
private fun rememberSelectedAssignmentTab(
    availableTabs: List<AssignmentSelectionTab>,
    initialTab: AssignmentSelectionTab?,
): androidx.compose.runtime.MutableState<AssignmentSelectionTab?> =
    remember(availableTabs, initialTab) {
        mutableStateOf(initialTab?.takeIf { it in availableTabs } ?: availableTabs.firstOrNull())
    }

@Composable
private fun rememberAssignmentSelectionState(
    lists: AssignmentAssetLists,
    initialSelection: AssignmentSelection?,
): androidx.compose.runtime.MutableState<AssignmentSelection?> =
    remember(
        lists.localAssets,
        lists.apiAssets,
        lists.providedAssets,
        lists.ttsAssets,
        lists.liveVoiceAssets,
        lists.mediaAssets,
        initialSelection,
    ) {
        mutableStateOf(initialSelection?.takeIf { it.isPresentIn(lists) })
    }

// ENC-1311 (LongParameterList, 7 params): one callback bundle for the
// animated-content dispatch; splitting would thread open-config callbacks
// through every dispatch layer instead.
@Suppress("LongParameterList")
private class AssignmentSelectionCallbacks(
    val onTabSelected: (AssignmentSelectionTab) -> Unit,
    val onSelectionChange: (AssignmentSelection?) -> Unit,
    val onOpenLocalConfig: (LocalModelAssetUi) -> Unit,
    val onOpenApiConfig: (ApiModelAssetUi) -> Unit,
    val onOpenTtsConfig: (ApiProviderUi, List<TtsProviderAssetUi>) -> Unit,
    val onOpenLiveVoiceConfig: (ApiProviderUi, List<LiveVoiceProviderAssetUi>) -> Unit,
    val onOpenMediaConfig: (ApiProviderUi, List<MediaProviderAssetUi>) -> Unit,
)

private class AssignmentTabState(
    val tabs: List<AssignmentSelectionTab>,
    val selectedTabState: androidx.compose.runtime.MutableState<AssignmentSelectionTab?>,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.AssignmentSelectionAnimatedContent(
    viewState: AssignmentSelectionView,
    pickerContent: AssignmentPickerContentState,
    tabState: AssignmentTabState,
    selectionState: androidx.compose.runtime.MutableState<AssignmentSelection?>,
    callbacks: AssignmentSelectionCallbacks,
) {
    val lists = pickerContent.lists
    val pickerChromeState = pickerContent.chromeState
    AnimatedContent(
        targetState = viewState,
        label = "AssignmentSelectionTransition",
        modifier =
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
    ) { state ->
        when (state) {
            is AssignmentSelectionView.AssetList -> {
                AssignmentAssetListContent(
                    assignmentAssetListContentArgs = AssignmentAssetListContentArgs(
                        lists = lists,
                        tabs = tabState.tabs,
                        selectedTab = tabState.selectedTabState.value,
                        selection = selectionState.value,
                        pickerChromeState = pickerChromeState,
                        onTabSelected = callbacks.onTabSelected,
                        onSelectionChange = callbacks.onSelectionChange,
                        onOpenLocalConfig = callbacks.onOpenLocalConfig,
                        onOpenApiConfig = callbacks.onOpenApiConfig,
                        onOpenTtsConfig = callbacks.onOpenTtsConfig,
                        onOpenLiveVoiceConfig = callbacks.onOpenLiveVoiceConfig,
                        onOpenMediaConfig = callbacks.onOpenMediaConfig,
                    ),
                )
            }
            else ->
                AssignmentConfigListContent(
                    state = state,
                    selection = selectionState.value,
                    onSelectionChange = callbacks.onSelectionChange,
                    showCapabilityChips = pickerChromeState.showCapabilityChips,
                )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssignmentSelectionHeader(
    viewState: AssignmentSelectionView,
    title: String,
    onDismiss: () -> Unit,
    onBack: (() -> Unit)?,
    onViewStateChange: (AssignmentSelectionView) -> Unit,
) {
    when (val state = viewState) {
        is AssignmentSelectionView.AssetList -> {
            EnclaveSheetHeader(
                title = title,
                onDismiss = onDismiss,
                onBackClick = onBack,
            )
        }
        is AssignmentSelectionView.LocalConfigList -> {
            EnclaveSheetHeader(
                title = state.asset.friendlyName,
                subtitle = "Presets",
                onDismiss = onDismiss,
                onBackClick = { onViewStateChange(AssignmentSelectionView.AssetList) },
            )
        }
        is AssignmentSelectionView.ApiConfigList -> {
            EnclaveSheetHeader(
                title = state.asset.displayName,
                subtitle = "Presets",
                onDismiss = onDismiss,
                onBackClick = { onViewStateChange(AssignmentSelectionView.AssetList) },
            )
        }
        is AssignmentSelectionView.TtsConfigList -> {
            EnclaveSheetHeader(
                title = state.provider.displayName,
                subtitle = "Presets",
                onDismiss = onDismiss,
                onBackClick = { onViewStateChange(AssignmentSelectionView.AssetList) },
            )
        }
        is AssignmentSelectionView.LiveVoiceConfigList -> {
            EnclaveSheetHeader(
                title = state.provider.displayName,
                subtitle = "Presets",
                onDismiss = onDismiss,
                onBackClick = { onViewStateChange(AssignmentSelectionView.AssetList) },
            )
        }
        is AssignmentSelectionView.MediaConfigList -> {
            EnclaveSheetHeader(
                title = state.provider.displayName,
                subtitle = "Presets",
                onDismiss = onDismiss,
                onBackClick = { onViewStateChange(AssignmentSelectionView.AssetList) },
            )
        }
    }
}

internal data class AssignmentAssetListContentArgs(
    val lists: AssignmentAssetLists,
    val tabs: List<AssignmentSelectionTab>,
    val selectedTab: AssignmentSelectionTab?,
    val selection: AssignmentSelection?,
    val pickerChromeState: AssignmentPickerChromeState,
    val onTabSelected: (AssignmentSelectionTab) -> Unit,
    val onSelectionChange: (AssignmentSelection?) -> Unit,
    val onOpenLocalConfig: (LocalModelAssetUi) -> Unit,
    val onOpenApiConfig: (ApiModelAssetUi) -> Unit,
    val onOpenTtsConfig: (ApiProviderUi, List<TtsProviderAssetUi>) -> Unit,
    val onOpenLiveVoiceConfig: (ApiProviderUi, List<LiveVoiceProviderAssetUi>) -> Unit,
    val onOpenMediaConfig: (ApiProviderUi, List<MediaProviderAssetUi>) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssignmentAssetListContent(
    assignmentAssetListContentArgs: AssignmentAssetListContentArgs,
) {
    val args = assignmentAssetListContentArgs
    Column {
        if (args.tabs.size > 1) {
            EnclaveSheetTabRow(
                selectedTabIndex = args.tabs.indexOf(args.selectedTab).coerceAtLeast(0),
                tabs =
                    args.tabs.map { tab ->
                        assignmentTabTitle(tab, args.pickerChromeState.chrome, args.pickerChromeState.tabCounts)
                    },
                onTabSelected = { index -> args.tabs.getOrNull(index)?.let(args.onTabSelected) },
            )
        }

        AssignmentPickerSearchSortRow(pickerChromeState = args.pickerChromeState)

        AssignmentTabLazyList(args = args)
    }
}

internal fun androidx.compose.foundation.lazy.LazyListScope.assignmentLocalItems(
    lists: AssignmentAssetLists,
    selection: AssignmentSelection?,
    onOpenLocalConfig: (LocalModelAssetUi) -> Unit,
    showBadges: Boolean,
) {
    val selectedLocalId = (selection as? AssignmentSelection.Local)?.id
    items(
        items = lists.localAssets,
        key = { "local_${it.metadataId}" },
        contentType = { "assignment_local_asset" },
    ) { asset ->
        EnclaveChevronCard(
            title = asset.friendlyName,
            subtitle = "${asset.providerName} • ${asset.format}",
            footer = "${asset.configurations.size} Preset(s) available",
            isMultimodal = asset.isMultimodal,
            badges = if (showBadges) asset.localPickerBadges() else emptyList(),
            isSelected = selectedLocalId != null && asset.configurations.any { it.id == selectedLocalId },
            onClick = { onOpenLocalConfig(asset) },
        )
    }
}

internal fun androidx.compose.foundation.lazy.LazyListScope.assignmentApiItems(
    lists: AssignmentAssetLists,
    selection: AssignmentSelection?,
    onOpenApiConfig: (ApiModelAssetUi) -> Unit,
    showBadges: Boolean,
) {
    val selectedApiId = (selection as? AssignmentSelection.Api)?.id
    items(
        items = lists.apiAssets,
        key = { "api_${it.credentialsId}" },
        contentType = { "assignment_api_asset" },
    ) { asset ->
        EnclaveChevronCard(
            title = asset.displayName,
            subtitle = asset.provider.displayName,
            footer = "${asset.configurations.size} Preset(s) available",
            isMultimodal = asset.configurations.any { it.isMultimodal },
            badges = if (showBadges) asset.apiPickerBadges() else emptyList(),
            isSelected = selectedApiId != null && asset.configurations.any { it.id == selectedApiId },
            onClick = { onOpenApiConfig(asset) },
        )
    }
}
