package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveApiKeyField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveToggleRow

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun SearchSkillConfigurationForm(
    state: SearchSkillEditorUiState,
    apiKey: String,
    onEnabledChange: (Boolean) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onClearSavedKey: () -> Unit,
    isSignedIn: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // ENC-1165: signed-in users can enable search on the Provided
        // branch without a key; a typed/saved key enrolls in the vault.
        val isToggleActionable = isSignedIn || apiKey.isNotBlank() || state.tavilyKeyPresent
        EnclaveToggleRow(
            title = "Enable Web Search",
            subtitle = "Supported models can call the Tavily-backed search skill when this is on.",
            checked = state.enabled && isToggleActionable,
            onCheckedChange = onEnabledChange,
            enabled = isToggleActionable,
            modifier = Modifier.padding(top = 16.dp),
        )

        EnclaveApiKeyField(
            label = "Tavily API Key",
            value = apiKey,
            onValueChange = onApiKeyChange,
            keyPresent = state.tavilyKeyPresent,
            onClearKey = onClearSavedKey,
            hintWhenEmpty = "Sign in to enable web search, or save a Tavily key to use your own.",
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
