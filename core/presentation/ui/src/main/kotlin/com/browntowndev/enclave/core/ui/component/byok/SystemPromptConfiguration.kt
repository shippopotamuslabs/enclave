package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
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
import com.browntowndev.enclave.core.ui.component.PersistentTooltip
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.enclaveOutlinedTextFieldColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SystemPromptConfiguration(
    config: ApiModelConfigUi,
    onConfigChange: (ApiModelConfigUi) -> Unit,
) {
    var showSystemPromptSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    Box(
        modifier = Modifier.fillMaxWidth().clickable { showSystemPromptSheet = true },
    ) {
        EnclaveOutlinedTextField(
            value = config.systemPrompt.ifBlank { "Tap to edit system prompt" },
            onValueChange = {},
            label = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("System Prompt")
                    Spacer(modifier = Modifier.width(4.dp))
                    PersistentTooltip(
                        description =
                            "Certain pipeline slots (like Crew Mode or Vision) require " +
                                "specialized system prompts to function correctly. " +
                                "Use the Import button to load a template.",
                    )
                }
            },
            enabled = false,
            readOnly = true,
            modifier = Modifier.fillMaxWidth(),
            singleLine = false,
            minLines = 4,
            maxLines = 4,
            colors = enclaveOutlinedTextFieldColors(),
        )
    }

    SystemPromptEditSheet(
        visible = showSystemPromptSheet,
        prompt = config.systemPrompt,
        onPromptChange = { onConfigChange(config.copy(systemPrompt = it)) },
        onDismiss = { showSystemPromptSheet = false },
        sheetState = sheetState,
    )
}
