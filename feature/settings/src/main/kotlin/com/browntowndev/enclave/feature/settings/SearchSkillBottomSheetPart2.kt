package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.XIcon
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveApiKeyField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBadge
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

internal fun webSearchOverrideActive(state: SearchSkillEditorUiState): Boolean =
    when (state.selectedProvider) {
        SearchProviderUi.TAVILY -> state.tavilyKeyPresent
        SearchProviderUi.EXA -> state.exaKeyPresent
    }

internal fun xSearchOverrideActive(state: XSearchEditorUiState): Boolean = state.apiKeyPresent

@Composable
internal fun SearchKeyOverrideNote(
    overrideActive: Boolean,
    overrideCopy: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8)) {
        if (overrideActive) {
            EnclaveBadge(
                label = "Your override is active",
                containerColor = EnclaveThemeAccessor.colors.accent,
                contentColor = EnclaveThemeAccessor.colors.onAccent,
            )
        }
        Text(
            text = overrideCopy,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun SearchProviderApiKeyField(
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

@Composable
internal fun XSearchTabContent(xSearchTabContentArgs: XSearchTabContentArgs) {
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

            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))

            SearchKeyOverrideNote(
                overrideActive = xSearchOverrideActive(xSearchTabContentArgs.xSearchState),
                overrideCopy = "Save your own X key to override the provided one.",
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
