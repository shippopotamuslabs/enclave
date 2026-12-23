package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSecondaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetTabRow
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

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

private sealed interface AssignmentSelectionView {
    data object AssetList : AssignmentSelectionView

    data class LocalConfigList(
        val asset: LocalModelAssetUi,
    ) : AssignmentSelectionView

    data class ApiConfigList(
        val asset: ApiModelAssetUi,
    ) : AssignmentSelectionView
}

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("CyclomaticComplexMethod")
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
    val selectedTabIndexState =
        remember(hasLocalTab, hasApiTab, hasTtsTab, hasLiveVoiceTab, hasMediaTab, hasProvidedTab) {
            mutableIntStateOf(0)
        }
    var viewState by remember { mutableStateOf<AssignmentSelectionView>(AssignmentSelectionView.AssetList) }

    Column(
        modifier =
            modifier
                .fillMaxWidth(),
    ) {
        AssignmentSelectionHeader(
            viewState = viewState,
            slotLabel = slotLabel,
            onDismiss = onDismiss,
            onBack = onBack,
            onViewStateChange = { viewState = it },
        )

        AssignmentSelectionAnimatedContent(
            viewState = viewState,
            lists = assignmentAssetLists(
                assignmentAssetListsArgs = AssignmentAssetListsArgs(
                    localAssets = localAssets,
                    apiAssets = apiAssets,
                    providedAssets = providedAssets,
                    ttsAssets = ttsAssets,
                    liveVoiceAssets = liveVoiceAssets,
                    mediaAssets = mediaAssets,
                ),
            ),
            selectedTabIndexState = selectedTabIndexState,
            selectionState = selectionState,
            callbacks =
                AssignmentSelectionCallbacks(
                    onTabSelected = { selectedTabIndexState.intValue = it },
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

private class AssignmentAssetLists(
    val localAssets: List<LocalModelAssetUi>,
    val apiAssets: List<ApiModelAssetUi>,
    val providedAssets: List<ProvidedModelAssetUi>,
    val ttsAssets: List<TtsProviderAssetUi>,
    val liveVoiceAssets: List<LiveVoiceProviderAssetUi>,
    val mediaAssets: List<MediaProviderAssetUi>,
)

private data class AssignmentAssetListsArgs(
    val localAssets: List<LocalModelAssetUi>,
    val apiAssets: List<ApiModelAssetUi>,
    val providedAssets: List<ProvidedModelAssetUi>,
    val ttsAssets: List<TtsProviderAssetUi>,
    val liveVoiceAssets: List<LiveVoiceProviderAssetUi>,
    val mediaAssets: List<MediaProviderAssetUi>,
)

private fun assignmentAssetLists(
    assignmentAssetListsArgs: AssignmentAssetListsArgs,
): AssignmentAssetLists {
    return AssignmentAssetLists(
        localAssets = assignmentAssetListsArgs.localAssets,
        apiAssets = assignmentAssetListsArgs.apiAssets,
        providedAssets = assignmentAssetListsArgs.providedAssets,
        ttsAssets = assignmentAssetListsArgs.ttsAssets,
        liveVoiceAssets = assignmentAssetListsArgs.liveVoiceAssets,
        mediaAssets = assignmentAssetListsArgs.mediaAssets,
    )
}

private data class AssignmentTabTitlesArgs(
    val hasLocalTab: Boolean,
    val hasApiTab: Boolean,
    val hasProvidedTab: Boolean,
    val hasTtsTab: Boolean,
    val hasLiveVoiceTab: Boolean,
    val hasMediaTab: Boolean,
)

private fun assignmentTabTitles(
    assignmentTabTitlesArgs: AssignmentTabTitlesArgs,
): List<String> {
    return buildList {
        if (assignmentTabTitlesArgs.hasLocalTab) add("Local Models")
        if (assignmentTabTitlesArgs.hasApiTab) add("API Models")
        if (assignmentTabTitlesArgs.hasProvidedTab) add("Provided Models")
        if (assignmentTabTitlesArgs.hasTtsTab) add("TTS Providers")
        if (assignmentTabTitlesArgs.hasLiveVoiceTab) add("Live Voice Providers")
        if (assignmentTabTitlesArgs.hasMediaTab) add("Media Providers")
    }
}

private fun assignmentTabTargetIndex(
    hasLocalTab: Boolean,
    hasOtherTabs: Boolean,
    selectedTabIndex: Int,
): Int =
    when {
        hasLocalTab && hasOtherTabs -> selectedTabIndex
        hasLocalTab -> 0
        hasOtherTabs -> selectedTabIndex
        else -> 0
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
    val onTabSelected: (Int) -> Unit,
    val onSelectionChange: (AssignmentSelection?) -> Unit,
    val onOpenLocalConfig: (LocalModelAssetUi) -> Unit,
    val onOpenApiConfig: (ApiModelAssetUi) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.AssignmentSelectionAnimatedContent(
    viewState: AssignmentSelectionView,
    lists: AssignmentAssetLists,
    selectedTabIndexState: androidx.compose.runtime.MutableIntState,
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
                        tabs = assignmentTabTitles(
                            assignmentTabTitlesArgs = AssignmentTabTitlesArgs(
                                hasLocalTab = lists.localAssets.isNotEmpty(),
                                hasApiTab = lists.apiAssets.isNotEmpty(),
                                hasProvidedTab = lists.providedAssets.isNotEmpty(),
                                hasTtsTab = lists.ttsAssets.isNotEmpty(),
                                hasLiveVoiceTab = lists.liveVoiceAssets.isNotEmpty(),
                                hasMediaTab = lists.mediaAssets.isNotEmpty(),
                            ),
                        ),
                        selectedTabIndex = selectedTabIndexState.intValue,
                        hasLocalTab = lists.localAssets.isNotEmpty(),
                        hasOtherTabs = lists.apiAssets.isNotEmpty() || lists.providedAssets.isNotEmpty() ||
                            lists.ttsAssets.isNotEmpty() || lists.liveVoiceAssets.isNotEmpty() ||
                            lists.mediaAssets.isNotEmpty(),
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
    val tabs: List<String>,
    val selectedTabIndex: Int,
    val hasLocalTab: Boolean,
    val hasOtherTabs: Boolean,
    val selection: AssignmentSelection?,
    val onTabSelected: (Int) -> Unit,
    val onSelectionChange: (AssignmentSelection?) -> Unit,
    val onOpenLocalConfig: (LocalModelAssetUi) -> Unit,
    val onOpenApiConfig: (ApiModelAssetUi) -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssignmentAssetListContent(
    assignmentAssetListContentArgs: AssignmentAssetListContentArgs,
) {
    Column {
        if (assignmentAssetListContentArgs.tabs.size > 1) {
            EnclaveSheetTabRow(
                selectedTabIndex = assignmentAssetListContentArgs.selectedTabIndex,
                tabs = assignmentAssetListContentArgs.tabs,
                onTabSelected = assignmentAssetListContentArgs.onTabSelected,
            )
        }

        AnimatedContent(
            targetState =
                assignmentTabTargetIndex(assignmentAssetListContentArgs
                    
                    
                    
                    
                    
                    .hasLocalTab, assignmentAssetListContentArgs
                    
                    .hasOtherTabs, assignmentAssetListContentArgs.selectedTabIndex),
            label = "AssignmentSelectionTabTransition",
            modifier = Modifier.fillMaxWidth(),
        ) { tabIndex ->
            val currentTabTitle = assignmentAssetListContentArgs.tabs.getOrNull(tabIndex)
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (currentTabTitle) {
                    "Local Models" -> assignmentLocalItems(assignmentAssetListContentArgs.lists, assignmentAssetListContentArgs
                        .selection, assignmentAssetListContentArgs.onOpenLocalConfig)
                    "API Models" -> assignmentApiItems(assignmentAssetListContentArgs.lists, assignmentAssetListContentArgs
                        .selection, assignmentAssetListContentArgs.onOpenApiConfig)
                    "Provided Models" -> assignmentProvidedItems(assignmentAssetListContentArgs.lists, assignmentAssetListContentArgs
                        .selection, assignmentAssetListContentArgs.onSelectionChange)
                    "TTS Providers" -> assignmentTtsItems(assignmentAssetListContentArgs.lists, assignmentAssetListContentArgs
                        .selection, assignmentAssetListContentArgs.onSelectionChange)
                    "Live Voice Providers" -> assignmentLiveVoiceItems(assignmentAssetListContentArgs.lists, assignmentAssetListContentArgs
                        .selection, assignmentAssetListContentArgs.onSelectionChange)
                    "Media Providers" -> assignmentMediaItems(assignmentAssetListContentArgs.lists, assignmentAssetListContentArgs
                        .selection, assignmentAssetListContentArgs.onSelectionChange)
                    else -> {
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

private fun androidx.compose.foundation.lazy.LazyListScope.assignmentProvidedItems(
    lists: AssignmentAssetLists,
    selection: AssignmentSelection?,
    onSelectionChange: (AssignmentSelection?) -> Unit,
) {
    items(
        items = lists.providedAssets,
        key = { "provided_${it.modelId}" },
        contentType = { "assignment_provided_asset" },
    ) { asset ->
        EnclaveChevronCard(
            title = asset.displayName,
            subtitle = asset.modelId,
            footer = "Provided",
            isMultimodal = asset.isMultimodal,
            isSelected = (selection as? AssignmentSelection.Provided)?.modelId == asset.modelId,
            onClick = { onSelectionChange(AssignmentSelection.Provided(asset.modelId)) },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.assignmentTtsItems(
    lists: AssignmentAssetLists,
    selection: AssignmentSelection?,
    onSelectionChange: (AssignmentSelection?) -> Unit,
) {
    items(lists.ttsAssets, key = { "tts_${it.id}" }, contentType = { "assignment_tts_asset" }) { asset ->
        EnclaveChevronCard(
            title = asset.displayName,
            subtitle = "${asset.provider.displayName} • ${asset.voiceName}",
            footer = "1 Preset(s) available",
            isSelected = (selection as? AssignmentSelection.Tts)?.id == asset.id,
            onClick = { onSelectionChange(AssignmentSelection.Tts(asset.id)) },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.assignmentLiveVoiceItems(
    lists: AssignmentAssetLists,
    selection: AssignmentSelection?,
    onSelectionChange: (AssignmentSelection?) -> Unit,
) {
    items(
        items = lists.liveVoiceAssets,
        key = { "live_voice_${it.id}" },
        contentType = { "assignment_live_voice_asset" },
    ) { asset ->
        EnclaveChevronCard(
            title = asset.displayName,
            subtitle = "${asset.provider.displayName} • ${asset.voiceName}",
            footer = "1 Preset(s) available",
            isSelected = (selection as? AssignmentSelection.LiveVoice)?.id == asset.id,
            onClick = { onSelectionChange(AssignmentSelection.LiveVoice(asset.id)) },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.assignmentMediaItems(
    lists: AssignmentAssetLists,
    selection: AssignmentSelection?,
    onSelectionChange: (AssignmentSelection?) -> Unit,
) {
    items(
        items = lists.mediaAssets,
        key = { "media_${it.id}" },
        contentType = { "assignment_media_asset" },
    ) { asset ->
        EnclaveChevronCard(
            title = asset.displayName,
            subtitle = "${asset.provider.displayName} • ${asset.modelName}",
            footer = "1 Preset(s) available",
            isSelected = (selection as? AssignmentSelection.Media)?.id == asset.id,
            onClick = { onSelectionChange(AssignmentSelection.Media(asset.id)) },
        )
    }
}

@Composable
private fun AssignmentLocalConfigList(
    asset: LocalModelAssetUi,
    selection: AssignmentSelection?,
    onSelectionChange: (AssignmentSelection?) -> Unit,
) {
    LazyColumn(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(asset.configurations, key = { it.id }, contentType = { "assignment_local_config" }) { config ->
            ConfigSelectionCard(
                label = config.displayName,
                isSelected = (selection as? AssignmentSelection.Local)?.id == config.id,
                onClick = { onSelectionChange(AssignmentSelection.Local(config.id)) },
            )
        }
    }
}

@Composable
private fun AssignmentApiConfigList(
    asset: ApiModelAssetUi,
    selection: AssignmentSelection?,
    onSelectionChange: (AssignmentSelection?) -> Unit,
) {
    LazyColumn(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(asset.configurations, key = { it.id }, contentType = { "assignment_api_config" }) { config ->
            ConfigSelectionCard(
                label = config.displayName,
                subtitle = config.modelId.takeIf { it.isNotBlank() },
                isSelected = (selection as? AssignmentSelection.Api)?.id == config.id,
                onClick = { onSelectionChange(AssignmentSelection.Api(config.id)) },
            )
        }
    }
}

@Composable
private fun AssignmentSelectionFooterRow(
    selection: AssignmentSelection?,
    onDismiss: () -> Unit,
    onSelect: (AssignmentSelection) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EnclaveSecondaryButton(
            text = "Cancel",
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
        )
        EnclavePrimaryButton(
            text = "Confirm",
            onClick = { selection?.let(onSelect) },
            enabled = selection != null,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ConfigSelectionCard(
    label: String,
    subtitle: String? = null,
    isSelected: Boolean = false,
    onClick: () -> Unit,
) {
    EnclaveSelectionCard(
        title = label,
        subtitle = subtitle,
        isSelected = isSelected,
        onClick = onClick,
    )
}

@Preview(showBackground = true, name = "Assignment Selection Content")
@Composable
private fun PreviewAssignmentSelectionContent() {
    EnclaveTheme {
        AssignmentSelectionContent(
            modifier = Modifier.padding(bottom = 32.dp),
            slotLabel = "Main",
            localAssets = emptyList(),
            apiAssets = emptyList(),
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            onDismiss = {},
            onSelect = {},
        )
    }
}

@Preview(showBackground = true, name = "Assignment Selection Provided")
@Composable
private fun PreviewAssignmentSelectionProvided() {
    EnclaveTheme {
        AssignmentSelectionContent(
            modifier = Modifier.padding(bottom = 32.dp),
            slotLabel = "Main",
            localAssets = emptyList(),
            apiAssets = emptyList(),
            ttsAssets = emptyList(),
            liveVoiceAssets = emptyList(),
            mediaAssets = emptyList(),
            providedAssets =
                listOf(
                    ProvidedModelAssetUi(
                        modelId = "openai/gpt-5",
                        displayName = "OpenAI: GPT-5",
                        isMultimodal = true,
                    ),
                    ProvidedModelAssetUi(
                        modelId = "deepseek/deepseek-chat-v3.1",
                        displayName = "DeepSeek: DeepSeek V3.1",
                    ),
                ),
            selectedProvidedModelId = "openai/gpt-5",
            onDismiss = {},
            onSelect = {},
        )
    }
}
