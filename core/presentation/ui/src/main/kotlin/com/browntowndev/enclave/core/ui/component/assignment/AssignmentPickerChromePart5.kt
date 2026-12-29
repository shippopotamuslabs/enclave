package com.browntowndev.enclave.core.ui.component.assignment

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveFilterChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssignmentTabLazyList(args: AssignmentAssetListContentArgs) {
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
        if (args.pickerChromeState.query.isNotBlank() && args.lists.isEmptyForTab(tab)) {
            item(key = "picker_search_no_match", contentType = "assignment_search_empty") {
                Text(
                    text = "No models match your search.",
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
        }
        when (tab) {
            AssignmentSelectionTab.Local ->
                assignmentLocalItems(args.lists, args.selection, args.onOpenLocalConfig, args.pickerChromeState.showCapabilityChips)
            AssignmentSelectionTab.Api ->
                assignmentApiItems(args.lists, args.selection, args.onOpenApiConfig, args.pickerChromeState.showCapabilityChips)
            AssignmentSelectionTab.Provided ->
                assignmentProvidedItems(args.lists, args.selection, args.onSelectionChange, args.pickerChromeState.showCapabilityChips)
            AssignmentSelectionTab.Tts ->
                assignmentTtsItems(args.lists, args.selection, args.onOpenTtsConfig)
            AssignmentSelectionTab.LiveVoice ->
                assignmentLiveVoiceItems(args.lists, args.selection, args.onOpenLiveVoiceConfig)
            AssignmentSelectionTab.Media ->
                assignmentMediaItems(args.lists, args.selection, args.onOpenMediaConfig)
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

/**
 * Search field and sort chips for the chat picker (ENC-639 items 5 and 7).
 * Renders nothing when the chrome is off, so legacy Settings sheets are unchanged.
 */
@Composable
internal fun AssignmentPickerSearchSortRow(pickerChromeState: AssignmentPickerChromeState) {
    val chrome = pickerChromeState.chrome ?: return
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
    ) {
        if (chrome.showSearch) {
            EnclaveSearchField(
                value = pickerChromeState.query,
                onValueChange = pickerChromeState.onQueryChange,
                placeholder = "Search models",
                modifier = Modifier.padding(top = 16.dp),
            )
        }
        if (chrome.showSort) {
            Row(
                modifier = Modifier.padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssignmentPickerSort.entries.forEach { sort ->
                    EnclaveFilterChip(
                        label = sort.label,
                        selected = pickerChromeState.sort == sort,
                        onClick = { pickerChromeState.onSortChange(sort) },
                    )
                }
            }
        }
    }
}
