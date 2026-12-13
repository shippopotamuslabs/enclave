package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveApiKeyField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSheetHeader
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.feature.onboarding.TtsProviderDraftUi
import com.browntowndev.enclave.feature.onboarding.ttsVoicesForProvider

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsConfigureBottomSheet(
    onDismiss: () -> Unit,
    onSave: (TtsProviderDraftUi) -> Unit,
) {
    EnclaveModalBottomSheet(onDismissRequest = onDismiss) {
        TtsConfigureSheetContent(
            onDismiss = onDismiss,
            onSave = onSave,
        )
    }
}

/**
 * Sheet body without the live modal wrapper (ENC-440): extracted so the
 * screenshot suite can stage it on the shared ENC-444 staged-sheet harness
 * (a live sheet records blank in the preview harness). Dropdown menus ride
 * the canonical ENC-444 `enclaveMenuSurface` chrome. Rendering and state
 * are identical to the pre-extraction body.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TtsConfigureSheetContent(
    onDismiss: () -> Unit,
    onSave: (TtsProviderDraftUi) -> Unit,
) {
    var provider by remember { mutableStateOf(ApiProviderUi.XAI) }
    var apiKey by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var voiceName by remember { mutableStateOf("") }
    var providerExpanded by remember { mutableStateOf(false) }
    var voiceExpanded by remember { mutableStateOf(false) }

    val voices = ttsVoicesForProvider(provider)
    val isSaveEnabled = displayName.isNotBlank() && voiceName.isNotBlank() && apiKey.isNotBlank()

    EnclaveSheetHeader(
        title = "Configure Text-to-Speech",
        subtitle = "Set up a TTS voice for your assistant.",
        onDismiss = onDismiss,
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16),
        modifier = Modifier.fillMaxWidth(),
    ) {
        ExposedDropdownMenuBox(
            expanded = providerExpanded,
            onExpandedChange = { providerExpanded = it },
            modifier = Modifier.fillMaxWidth(),
        ) {
            EnclaveOutlinedTextField(
                value = provider.displayName,
                onValueChange = {},
                readOnly = true,
                label = { Text("API Provider") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = providerExpanded) },
                modifier =
                    Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
            )
            ExposedDropdownMenu(
                expanded = providerExpanded,
                onDismissRequest = { providerExpanded = false },
                modifier = Modifier.enclaveMenuSurface(),
            ) {
                listOf(ApiProviderUi.OPENAI, ApiProviderUi.XAI, ApiProviderUi.GOOGLE, ApiProviderUi.FAL).forEach { p ->
                    DropdownMenuItem(
                        text = { Text(p.displayName) },
                        onClick = {
                            provider = p
                            voiceName = ""
                            providerExpanded = false
                        },
                    )
                }
            }
        }

        EnclaveApiKeyField(
            label = "API Key",
            value = apiKey,
            onValueChange = { apiKey = it },
            keyPresent = false,
            modifier = Modifier.fillMaxWidth(),
        )

        EnclaveOutlinedTextField(
            value = displayName,
            onValueChange = { displayName = it },
            label = { Text("Display Name (e.g. My xAI TTS)") },
            modifier = Modifier.fillMaxWidth(),
        )

        ExposedDropdownMenuBox(
            expanded = voiceExpanded,
            onExpandedChange = { voiceExpanded = it },
            modifier = Modifier.fillMaxWidth(),
        ) {
            EnclaveOutlinedTextField(
                value = voices.find { it.id == voiceName }?.displayName ?: "Select a voice",
                onValueChange = {},
                readOnly = true,
                label = { Text("Voice") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = voiceExpanded) },
                modifier =
                    Modifier
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
            )
            ExposedDropdownMenu(
                expanded = voiceExpanded,
                onDismissRequest = { voiceExpanded = false },
                modifier = Modifier.enclaveMenuSurface(),
            ) {
                voices.forEach { voice ->
                    DropdownMenuItem(
                        text = { Text(voice.displayName) },
                        onClick = {
                            voiceName = voice.id
                            voiceExpanded = false
                        },
                    )
                }
            }
        }

        EnclavePrimaryButton(
            text = "Save TTS Provider",
            onClick = {
                onSave(
                    TtsProviderDraftUi(
                        id = "",
                        displayName = displayName,
                        provider = provider,
                        voiceName = voiceName,
                        credentialAlias = provider.name.lowercase(),
                        apiKey = apiKey,
                    ),
                )
                onDismiss()
            },
            enabled = isSaveEnabled,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(8.dp))
    }
}
