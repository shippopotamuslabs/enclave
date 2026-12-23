package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetTabRow
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

// ENC-943 (LongParameterList, 11 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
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
    Api("API Models"),
    Provided("Enclave Cloud"),
    Tts("TTS Providers"),
    LiveVoice("Live Voice Providers"),
    Media("Media Providers"),
    ;
}

private sealed interface AssignmentSelectionView {
    data object AssetList : AssignmentSelectionView

    data class LocalConfigList(
        val asset: LocalModelAssetUi,
    ) : AssignmentSelectionView

    data class ApiConfigList(
        val asset: ApiModelAssetUi,
    ) : AssignmentSelectionView
}

// ENC-943 (LongParameterList, 12 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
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
    initialTab: AssignmentSelectionTab? = null,
    modifier: Modifier = Modifier,
) {
    // Single sealed selection (F5). Preselection is gated on visible
    // membership (F2): a stale/signed-out Provided id never enables Confirm
    // with an invisible selection.
    val selectionState = rememberAssignmentSelectionState(providedAssets, selectedProvidedModelId)
    var selection by selectionState
    val hasLocalTab = localAssets.isNotEmpty()
    val hasApiTab = apiAssets.isNotEmpty()
    val hasTtsTab = ttsAssets.isNotEmpty()
    val hasLiveVoiceTab = liveVoiceAssets.isNotEmpty()
    val hasMediaTab = mediaAssets.isNotEmpty()
    val hasProvidedTab = providedAssets.isNotEmpty()
    val availableTabs =
        rememberAssignmentTabs(
            AssignmentTabAvailability(
                hasLocalTab = hasLocalTab,
                hasApiTab = hasApiTab,
                hasProvidedTab = hasProvidedTab,
                hasTtsTab = hasTtsTab,
                hasLiveVoiceTab = hasLiveVoiceTab,
                hasMediaTab = hasMediaTab,
            ),
        )
    val selectedTabState = rememberSelectedAssignmentTab(availableTabs, initialTab)
    var viewState by remember { mutableStateOf<AssignmentSelectionView>(AssignmentSelectionView.AssetList) }

    Column(modifier = modifier.fillMaxWidth()) {
        AssignmentSelectionHeader(
            viewState = viewState,
            slotLabel = slotLabel,
            onDismiss = onDismiss,
            onBack = onBack,
            onViewStateChange = { viewState = it },
        )

        AssignmentSelectionAnimatedContent(
            viewState = viewState,
            lists =
                AssignmentAssetLists(
                    localAssets = localAssets,
                    apiAssets = apiAssets,
                    providedAssets = providedAssets,
                    ttsAssets = ttsAssets,
                    liveVoiceAssets = liveVoiceAssets,
                    mediaAssets = mediaAssets,
                ),
            tabState = AssignmentTabState(tabs = availableTabs, selectedTabState = selectedTabState),
            selectionState = selectionState,
            callbacks =
                AssignmentSelectionCallbacks(
                    onTabSelected = { selectedTabState.value = it },
                    onSelectionChange = { selection = it },
                    onOpenLocalConfig = { viewState = AssignmentSelectionView.LocalConfigList(it) },
                    onOpenApiConfig = { viewState = AssignmentSelectionView.ApiConfigList(it) },
                ),
        )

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

private data class AssignmentTabAvailability(
    val hasLocalTab: Boolean,
    val hasApiTab: Boolean,
    val hasProvidedTab: Boolean,
    val hasTtsTab: Boolean,
    val hasLiveVoiceTab: Boolean,
    val hasMediaTab: Boolean,
)

@Composable
private fun rememberAssignmentTabs(availability: AssignmentTabAvailability): List<AssignmentSelectionTab> =
    remember(availability) {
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
    providedAssets: List<ProvidedModelAssetUi>,
    selectedProvidedModelId: String?,
): androidx.compose.runtime.MutableState<AssignmentSelection?> =
    remember(providedAssets, selectedProvidedModelId) {
        mutableStateOf<AssignmentSelection?>(
            selectedProvidedModelId
                ?.takeIf { id -> providedAssets.any { it.modelId == id } }
                ?.let { AssignmentSelection.Provided(it) },
        )
    }

private class AssignmentSelectionCallbacks(
    val onTabSelected: (AssignmentSelectionTab) -> Unit,
    val onSelectionChange: (AssignmentSelection?) -> Unit,
    val onOpenLocalConfig: (LocalModelAssetUi) -> Unit,
    val onOpenApiConfig: (ApiModelAssetUi) -> Unit,
)

private class AssignmentTabState(
    val tabs: List<AssignmentSelectionTab>,
    val selectedTabState: androidx.compose.runtime.MutableState<AssignmentSelectionTab?>,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.AssignmentSelectionAnimatedContent(
    viewState: AssignmentSelectionView,
    lists: AssignmentAssetLists,
    tabState: AssignmentTabState,
    selectionState: androidx.compose.runtime.MutableState<AssignmentSelection?>,
    callbacks: AssignmentSelectionCallbacks,
) {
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
                        onTabSelected = callbacks.onTabSelected,
                        onSelectionChange = callbacks.onSelectionChange,
                        onOpenLocalConfig = callbacks.onOpenLocalConfig,
                        onOpenApiConfig = callbacks.onOpenApiConfig,
                    ),
                )
            }
            is AssignmentSelectionView.LocalConfigList -> {
                AssignmentLocalConfigList(
                    asset = state.asset,
                    selection = selectionState.value,
                    onSelectionChange = callbacks.onSelectionChange,
                )
            }
            is AssignmentSelectionView.ApiConfigList -> {
                AssignmentApiConfigList(
                    asset = state.asset,
                    selection = selectionState.value,
                    onSelectionChange = callbacks.onSelectionChange,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssignmentSelectionHeader(
    viewState: AssignmentSelectionView,
    slotLabel: String,
    onDismiss: () -> Unit,
    onBack: (() -> Unit)?,
    onViewStateChange: (AssignmentSelectionView) -> Unit,
) {
    when (val state = viewState) {
        is AssignmentSelectionView.AssetList -> {
            EnclaveSheetHeader(
                title = "Assign Model to $slotLabel",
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
    }
}

private data class AssignmentAssetListContentArgs(
    val lists: AssignmentAssetLists,
    val tabs: List<AssignmentSelectionTab>,
    val selectedTab: AssignmentSelectionTab?,
    val selection: AssignmentSelection?,
    val onTabSelected: (AssignmentSelectionTab) -> Unit,
    val onSelectionChange: (AssignmentSelection?) -> Unit,
    val onOpenLocalConfig: (LocalModelAssetUi) -> Unit,
    val onOpenApiConfig: (ApiModelAssetUi) -> Unit,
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
                tabs = args.tabs.map { it.title },
                onTabSelected = { index -> args.tabs.getOrNull(index)?.let(args.onTabSelected) },
            )
        }

        AnimatedContent(
            targetState = args.selectedTab,
            label = "AssignmentSelectionTabTransition",
            modifier = Modifier.fillMaxWidth(),
        ) { tab ->
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    AssignmentSelectionTab.Local ->
                        assignmentLocalItems(args.lists, args.selection, args.onOpenLocalConfig)
                    AssignmentSelectionTab.Api ->
                        assignmentApiItems(args.lists, args.selection, args.onOpenApiConfig)
                    AssignmentSelectionTab.Provided ->
                        assignmentProvidedItems(args.lists, args.selection, args.onSelectionChange)
                    AssignmentSelectionTab.Tts ->
                        assignmentTtsItems(args.lists, args.selection, args.onSelectionChange)
                    AssignmentSelectionTab.LiveVoice ->
                        assignmentLiveVoiceItems(args.lists, args.selection, args.onSelectionChange)
                    AssignmentSelectionTab.Media ->
                        assignmentMediaItems(args.lists, args.selection, args.onSelectionChange)
                    null -> {
                        item {
                            Text(
                                text = "No options available.",
                                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                                color = EnclaveThemeAccessor.colors.textMuted,
                                modifier = Modifier.padding(vertical = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.assignmentLocalItems(
    lists: AssignmentAssetLists,
    selection: AssignmentSelection?,
    onOpenLocalConfig: (LocalModelAssetUi) -> Unit,
) {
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
            isSelected =
                asset.configurations.any { (selection as? AssignmentSelection.Local)?.id == it.id },
            onClick = { onOpenLocalConfig(asset) },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.assignmentApiItems(
    lists: AssignmentAssetLists,
    selection: AssignmentSelection?,
    onOpenApiConfig: (ApiModelAssetUi) -> Unit,
) {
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
            isSelected =
                asset.configurations.any { (selection as? AssignmentSelection.Api)?.id == it.id },
            onClick = { onOpenApiConfig(asset) },
        )
    }
}
