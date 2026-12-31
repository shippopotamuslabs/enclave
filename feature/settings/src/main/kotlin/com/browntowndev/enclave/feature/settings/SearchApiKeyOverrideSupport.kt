package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveApiKeyField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBadge
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

internal fun webSearchOverrideActive(state: SearchSkillEditorUiState): Boolean =
    when (state.selectedProvider) {
        SearchProviderUi.TAVILY -> state.tavilyKeyPresent
        SearchProviderUi.EXA -> state.exaKeyPresent
    }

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
