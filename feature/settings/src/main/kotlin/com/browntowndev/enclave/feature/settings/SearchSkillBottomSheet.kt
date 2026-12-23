package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.XIcon
import com.browntowndev.enclave.core.ui.component.dialog.EnclaveAlertDialog
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveApiKeyField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCheckbox
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetTabRow
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveThemeChip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList")
@Composable
fun SearchSkillBottomSheet(
    uiState: SettingsUiState,
    onDismiss: () -> Unit,
    onTabChange: (Int) -> Unit,
    onSearchEnabledChange: (Boolean) -> Unit,
    onSearchProviderChange: (SearchProviderUi) -> Unit,
    onTavilyApiKeyChange: (String) -> Unit,
    onClearTavilyApiKey: () -> Unit,
    onExaApiKeyChange: (String) -> Unit,
    onClearExaApiKey: () -> Unit,
    onUpdateShowSearchProviderSwitchAlert: (Boolean) -> Unit,
    onSaveWebSearch: () -> Unit,
    onXSearchEnabledChange: (Boolean) -> Unit,
    onXApiKeyChange: (String) -> Unit,
    onClearXApiKey: () -> Unit,
    onSaveXSearch: (onSuccess: () -> Unit) -> Unit,
) {
    val searchState = uiState.searchSkillEditor
    val xSearchState = uiState.xSearchEditor
    val selectedTab = uiState.home.searchSkillTabIndex
    var showSwitchConfirm by remember { mutableStateOf<SearchProviderUi?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    EnclaveModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
        ) {
            SearchSkillHeaderSection(
                selectedTab = selectedTab,
                onDismiss = onDismiss,
                onTabChange = onTabChange,
            )

            SearchSkillTabContent(
                selectedTab = selectedTab,
                searchState = searchState,
                xSearchState = xSearchState,
                actions =
                    SearchSkillTabActions(
                        onSearchEnabledChange = onSearchEnabledChange,
                        onSearchProviderChange = { targetProvider ->
                            if (shouldShowProviderSwitchAlert(searchState)) {
                                showSwitchConfirm = targetProvider
                            } else {
                                onSearchProviderChange(targetProvider)
                            }
                        },
                        onTavilyApiKeyChange = onTavilyApiKeyChange,
                        onClearTavilyApiKey = onClearTavilyApiKey,
                        onExaApiKeyChange = onExaApiKeyChange,
                        onClearExaApiKey = onClearExaApiKey,
                        onSaveWebSearch = onSaveWebSearch,
                        onXSearchEnabledChange = onXSearchEnabledChange,
                        onXApiKeyChange = onXApiKeyChange,
                        onClearXApiKey = onClearXApiKey,
                        onSaveXSearch = onSaveXSearch,
                    ),
                onDismiss = onDismiss,
            )
        }
    }

    SearchProviderSwitchHost(
        showSwitchConfirm = showSwitchConfirm,
        onUpdateShowSearchProviderSwitchAlert = onUpdateShowSearchProviderSwitchAlert,
        onSearchProviderChange = onSearchProviderChange,
        onDismissConfirm = { showSwitchConfirm = null },
    )
}

@Composable
private fun SearchSkillHeaderSection(
    selectedTab: Int,
    onDismiss: () -> Unit,
    onTabChange: (Int) -> Unit,
) {
    EnclaveSheetHeader(
        title = "Search Skills",
        subtitle = "Configure web and X search for the assistant.",
        onDismiss = onDismiss,
    )
    EnclaveSheetTabRow(
        selectedTabIndex = selectedTab,
        tabs = listOf("Web", "X"),
        onTabSelected = onTabChange,
        modifier = Modifier.padding(bottom = 16.dp),
    )
}

@Composable
private fun SearchProviderSwitchHost(
    showSwitchConfirm: SearchProviderUi?,
    onUpdateShowSearchProviderSwitchAlert: (Boolean) -> Unit,
    onSearchProviderChange: (SearchProviderUi) -> Unit,
    onDismissConfirm: () -> Unit,
) {
    if (showSwitchConfirm != null) {
        val targetProvider =
            requireNotNull(showSwitchConfirm) { "Switch confirmation requires a target provider" }
        ProviderSwitchConfirmDialog(
            targetProvider = targetProvider,
            onDismiss = onDismissConfirm,
            onConfirmSwitch = { dontShowAgain ->
                if (dontShowAgain) {
                    onUpdateShowSearchProviderSwitchAlert(false)
                }
                onSearchProviderChange(targetProvider)
                onDismissConfirm()
            },
        )
    }
}

private fun otherProvider(target: SearchProviderUi): SearchProviderUi =
    if (target == SearchProviderUi.TAVILY) SearchProviderUi.EXA else SearchProviderUi.TAVILY

@Composable
private fun ProviderSwitchConfirmDialog(
    targetProvider: SearchProviderUi,
    onDismiss: () -> Unit,
    onConfirmSwitch: (Boolean) -> Unit,
) {
    val currentProvider = otherProvider(targetProvider)
    var dontShowAgain by remember { mutableStateOf(false) }

    EnclaveAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Switch Provider") },
        text = {
            Column {
                Text("Enabling ${targetProvider.displayName} will disable ${currentProvider.displayName} for web searches.")
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    EnclaveCheckbox(
                        checked = dontShowAgain,
                        onCheckedChange = { dontShowAgain = it },
                    )
                    Text(
                        text = "Don't show again",
                        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            EnclaveTextButton(text = "Switch", onClick = { onConfirmSwitch(dontShowAgain) })
        },
        dismissButton = {
            EnclaveTextButton(text = "Cancel", onClick = onDismiss)
        },
    )
}

private data class SearchSkillTabActions(
    val onSearchEnabledChange: (Boolean) -> Unit,
    val onSearchProviderChange: (SearchProviderUi) -> Unit,
    val onTavilyApiKeyChange: (String) -> Unit,
    val onClearTavilyApiKey: () -> Unit,
    val onExaApiKeyChange: (String) -> Unit,
    val onClearExaApiKey: () -> Unit,
    val onSaveWebSearch: () -> Unit,
    val onXSearchEnabledChange: (Boolean) -> Unit,
    val onXApiKeyChange: (String) -> Unit,
    val onClearXApiKey: () -> Unit,
    val onSaveXSearch: (onSuccess: () -> Unit) -> Unit,
)

@Composable
private fun SearchSkillTabContent(
    selectedTab: Int,
    searchState: SearchSkillEditorUiState,
    xSearchState: XSearchEditorUiState,
    actions: SearchSkillTabActions,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
    ) {
        if (selectedTab == 0) {
            WebSearchTabContent(
                webSearchTabContentArgs = WebSearchTabContentArgs(
                    searchState = searchState,
                    onSearchEnabledChange = actions.onSearchEnabledChange,
                    onSearchProviderChange = actions.onSearchProviderChange,
                    onTavilyApiKeyChange = actions.onTavilyApiKeyChange,
                    onClearTavilyApiKey = actions.onClearTavilyApiKey,
                    onExaApiKeyChange = actions.onExaApiKeyChange,
                    onClearExaApiKey = actions.onClearExaApiKey,
                    onSave = actions.onSaveWebSearch,
                    onDismiss = onDismiss,
                ),
            )
        } else {
            XSearchTabContent(
                xSearchTabContentArgs = XSearchTabContentArgs(
                    xSearchState = xSearchState,
                    onEnabledChange = actions.onXSearchEnabledChange,
                    onApiKeyChange = actions.onXApiKeyChange,
                    onClearApiKey = actions.onClearXApiKey,
                    onSave = actions.onSaveXSearch,
                    onDismiss = onDismiss,
                ),
            )
        }
    }
}

internal fun shouldShowProviderSwitchAlert(state: SearchSkillEditorUiState): Boolean {
    val currentHasKey =
        when (state.selectedProvider) {
            SearchProviderUi.TAVILY -> state.tavilyKeyPresent
            SearchProviderUi.EXA -> state.exaKeyPresent
        }
    return currentHasKey
}

private data class WebSearchTabContentArgs(
    val searchState: SearchSkillEditorUiState,
    val onSearchEnabledChange: (Boolean) -> Unit,
    val onSearchProviderChange: (SearchProviderUi) -> Unit,
    val onTavilyApiKeyChange: (String) -> Unit,
    val onClearTavilyApiKey: () -> Unit,
    val onExaApiKeyChange: (String) -> Unit,
    val onClearExaApiKey: () -> Unit,
    val onSave: () -> Unit,
    val onDismiss: () -> Unit,
)

@Composable
private fun WebSearchTabContent(
    webSearchTabContentArgs: WebSearchTabContentArgs,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16)) {
        EnclaveToggleRow(
            title = "Enable Web Search",
            icon = Icons.Default.Public,
            checked = webSearchTabContentArgs.searchState.enabled,
            onCheckedChange = webSearchTabContentArgs.onSearchEnabledChange,
            subtitle = "Allow AI to search the web for real-time information",
        )

        if (webSearchTabContentArgs.searchState.enabled) {
            SearchProviderSection(
                searchProviderSectionArgs = SearchProviderSectionArgs(
                    searchState = webSearchTabContentArgs.searchState,
                    onSearchProviderChange = webSearchTabContentArgs.onSearchProviderChange,
                    onTavilyApiKeyChange = webSearchTabContentArgs.onTavilyApiKeyChange,
                    onClearTavilyApiKey = webSearchTabContentArgs.onClearTavilyApiKey,
                    onExaApiKeyChange = webSearchTabContentArgs.onExaApiKeyChange,
                    onClearExaApiKey = webSearchTabContentArgs.onClearExaApiKey,
                ),
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        EnclavePrimaryButton(
            text = "Save Web Settings",
            icon = Icons.Default.Check,
            onClick = {
                webSearchTabContentArgs.onSave()
                webSearchTabContentArgs.onDismiss()
            },
        )
    }
}

private data class SearchProviderSectionArgs(
    val searchState: SearchSkillEditorUiState,
    val onSearchProviderChange: (SearchProviderUi) -> Unit,
    val onTavilyApiKeyChange: (String) -> Unit,
    val onClearTavilyApiKey: () -> Unit,
    val onExaApiKeyChange: (String) -> Unit,
    val onClearExaApiKey: () -> Unit,
)

@Composable
private fun SearchProviderSection(
    searchProviderSectionArgs: SearchProviderSectionArgs,
) {
    EnclaveSectionHeader(text = "Search Provider")

    SearchProviderChipsRow(
        selectedProvider = searchProviderSectionArgs.searchState.selectedProvider,
        onSearchProviderChange = searchProviderSectionArgs.onSearchProviderChange,
    )

    Spacer(modifier = Modifier.height(8.dp))

    SearchProviderApiKeyField(
        searchState = searchProviderSectionArgs.searchState,
        onTavilyApiKeyChange = searchProviderSectionArgs.onTavilyApiKeyChange,
        onClearTavilyApiKey = searchProviderSectionArgs.onClearTavilyApiKey,
        onExaApiKeyChange = searchProviderSectionArgs.onExaApiKeyChange,
        onClearExaApiKey = searchProviderSectionArgs.onClearExaApiKey,
    )
}

@Composable
private fun SearchProviderChipsRow(
    selectedProvider: SearchProviderUi,
    onSearchProviderChange: (SearchProviderUi) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EnclaveThemeChip(
            text = "Tavily",
            selected = selectedProvider == SearchProviderUi.TAVILY,
            onClick = {
                if (selectedProvider != SearchProviderUi.TAVILY) {
                    onSearchProviderChange(SearchProviderUi.TAVILY)
                }
            },
            modifier = Modifier.weight(1f),
        )
        EnclaveThemeChip(
            text = "Exa",
            selected = selectedProvider == SearchProviderUi.EXA,
            onClick = {
                if (selectedProvider != SearchProviderUi.EXA) {
                    onSearchProviderChange(SearchProviderUi.EXA)
                }
            },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SearchProviderApiKeyField(
    searchState: SearchSkillEditorUiState,
    onTavilyApiKeyChange: (String) -> Unit,
    onClearTavilyApiKey: () -> Unit,
    onExaApiKeyChange: (String) -> Unit,
    onClearExaApiKey: () -> Unit,
) {
    when (searchState.selectedProvider) {
        SearchProviderUi.TAVILY -> {
            EnclaveApiKeyField(
                label = "Tavily API Key",
                value = searchState.currentTavilyApiKey,
                onValueChange = onTavilyApiKeyChange,
                keyPresent = searchState.tavilyKeyPresent,
                onClearKey = onClearTavilyApiKey,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        SearchProviderUi.EXA -> {
            EnclaveApiKeyField(
                label = "Exa API Key",
                value = searchState.currentExaApiKey,
                onValueChange = onExaApiKeyChange,
                keyPresent = searchState.exaKeyPresent,
                onClearKey = onClearExaApiKey,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private data class XSearchTabContentArgs(
    val xSearchState: XSearchEditorUiState,
    val onEnabledChange: (Boolean) -> Unit,
    val onApiKeyChange: (String) -> Unit,
    val onClearApiKey: () -> Unit,
    val onSave: (onSuccess: () -> Unit) -> Unit,
    val onDismiss: () -> Unit,
)

@Composable
private fun XSearchTabContent(
    xSearchTabContentArgs: XSearchTabContentArgs,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16)) {
        EnclaveToggleRow(
            title = "Enable X Search",
            icon = XIcon,
            checked = xSearchTabContentArgs.xSearchState.enabled,
            onCheckedChange = xSearchTabContentArgs.onEnabledChange,
            subtitle = "Allow AI to search for recent posts on X (Twitter)",
        )

        if (xSearchTabContentArgs.xSearchState.enabled) {
            EnclaveApiKeyField(
                label = "X API Key",
                value = xSearchTabContentArgs.xSearchState.currentApiKey,
                onValueChange = xSearchTabContentArgs.onApiKeyChange,
                keyPresent = xSearchTabContentArgs.xSearchState.apiKeyPresent,
                onClearKey = xSearchTabContentArgs.onClearApiKey,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        EnclavePrimaryButton(
            text = "Save X Settings",
            icon = Icons.Default.Check,
            onClick = {
                xSearchTabContentArgs.onSave {
                    xSearchTabContentArgs.onDismiss()
                }
            },
        )
    }
}
