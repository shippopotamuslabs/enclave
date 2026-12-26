package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.runtime.MutableState

internal fun assignmentTabCounts(lists: AssignmentAssetLists): AssignmentTabCounts =
    AssignmentTabCounts(
        localCount = lists.localAssets.size,
        apiCount = lists.apiAssets.size,
        providedCount = lists.providedAssets.size,
        ttsCount = lists.ttsAssets.size,
        liveVoiceCount = lists.liveVoiceAssets.size,
        mediaCount = lists.mediaAssets.size,
    )

/**
 * Applies chat-picker search and sort (ENC-639 items 5 and 7). A null chrome
 * returns the incoming lists untouched so legacy Settings behaviour is unchanged.
 * Only the three chat surfaces (Provided, BYOK, Local) are filtered and sorted;
 * TTS, Live Voice, and Media lists pass through.
 */
internal fun visibleAssignmentLists(
    input: AssignmentAssetLists,
    chrome: AssignmentPickerChrome?,
    query: String,
    sort: AssignmentPickerSort,
): AssignmentAssetLists {
    if (chrome == null) return input
    return AssignmentAssetLists(
        localAssets =
            input.localAssets
                .filter { it.matchesLocalPickerQuery(query) }
                .sortedLocalForPicker(sort),
        apiAssets =
            input.apiAssets
                .filter { it.matchesApiPickerQuery(query) }
                .sortedApiForPicker(sort),
        providedAssets =
            input.providedAssets
                .filter { it.matchesProvidedPickerQuery(query) }
                .sortedProvidedForPicker(sort),
        ttsAssets = input.ttsAssets,
        liveVoiceAssets = input.liveVoiceAssets,
        mediaAssets = input.mediaAssets,
    )
}

/** Chat tab order (ENC-639 item 2): Enclave Cloud, BYOK, Local, then any remaining surfaces. */
internal fun chatOrderedTabs(tabs: List<AssignmentSelectionTab>): List<AssignmentSelectionTab> {
    val chatOrder =
        listOf(
            AssignmentSelectionTab.Provided,
            AssignmentSelectionTab.Api,
            AssignmentSelectionTab.Local,
        )
    return chatOrder.filter { it in tabs } + tabs.filterNot { it in chatOrder }
}

/** Display title per tab, with the enabled count appended when badges are on (ENC-639 item 2). */
internal fun assignmentTabTitle(
    tab: AssignmentSelectionTab,
    chrome: AssignmentPickerChrome?,
    counts: AssignmentTabCounts,
): String {
    val baseTitle =
        when {
            chrome?.chatTabOrder == true && tab == AssignmentSelectionTab.Local -> "Local"
            else -> tab.title
        }
    if (chrome?.showTabBadges != true) return baseTitle
    val count =
        when (tab) {
            AssignmentSelectionTab.Local -> counts.localCount
            AssignmentSelectionTab.Api -> counts.apiCount
            AssignmentSelectionTab.Provided -> counts.providedCount
            AssignmentSelectionTab.Tts -> counts.ttsCount
            AssignmentSelectionTab.LiveVoice -> counts.liveVoiceCount
            AssignmentSelectionTab.Media -> counts.mediaCount
        }
    return "$baseTitle ($count)"
}

internal fun AssignmentAssetLists.isEmptyForTab(tab: AssignmentSelectionTab?): Boolean =
    when (tab) {
        AssignmentSelectionTab.Local -> localAssets.isEmpty()
        AssignmentSelectionTab.Api -> apiAssets.isEmpty()
        AssignmentSelectionTab.Provided -> providedAssets.isEmpty()
        AssignmentSelectionTab.Tts -> ttsAssets.isEmpty()
        AssignmentSelectionTab.LiveVoice -> liveVoiceAssets.isEmpty()
        AssignmentSelectionTab.Media -> mediaAssets.isEmpty()
        null -> true
    }

internal fun assignmentPickerChromeState(
    chrome: AssignmentPickerChrome?,
    lists: AssignmentAssetLists,
    queryState: MutableState<String>,
    sortState: MutableState<AssignmentPickerSort>,
): AssignmentPickerChromeState =
    AssignmentPickerChromeState(
        chrome = chrome,
        query = queryState.value,
        sort = sortState.value,
        onQueryChange = { queryState.value = it },
        onSortChange = { sortState.value = it },
        tabCounts = assignmentTabCounts(lists),
    )

internal fun assignmentTabAvailability(lists: AssignmentAssetLists): AssignmentTabAvailability =
    AssignmentTabAvailability(
        hasLocalTab = lists.localAssets.isNotEmpty(),
        hasApiTab = lists.apiAssets.isNotEmpty(),
        hasProvidedTab = lists.providedAssets.isNotEmpty(),
        hasTtsTab = lists.ttsAssets.isNotEmpty(),
        hasLiveVoiceTab = lists.liveVoiceAssets.isNotEmpty(),
        hasMediaTab = lists.mediaAssets.isNotEmpty(),
    )

internal fun AssignmentSelection.isPresentIn(lists: AssignmentAssetLists): Boolean =
    when (this) {
        is AssignmentSelection.Local ->
            lists.localAssets.any { asset -> asset.configurations.any { it.id == id } }
        is AssignmentSelection.Api ->
            lists.apiAssets.any { asset -> asset.configurations.any { it.id == id } }
        is AssignmentSelection.Provided ->
            lists.providedAssets.any { it.modelId == modelId }
        is AssignmentSelection.Tts ->
            lists.ttsAssets.any { it.id == id }
        is AssignmentSelection.LiveVoice ->
            lists.liveVoiceAssets.any { it.id == id }
        is AssignmentSelection.Media ->
            lists.mediaAssets.any { it.id == id }
    }
