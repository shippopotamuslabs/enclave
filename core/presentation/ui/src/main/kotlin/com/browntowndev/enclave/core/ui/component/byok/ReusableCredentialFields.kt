package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.browntowndev.enclave.core.ui.component.assignment.ReusableApiCredentialUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveApiKeyField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

// ENC-943 (LongParameterList, 9 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun ApiKeyWithReuseSection(
    reusableCredentials: List<ReusableApiCredentialUi>,
    selectedReusableCredential: ReusableApiCredentialUi?,
    canUseStoredCredential: Boolean,
    apiKey: String,
    keyPresent: Boolean,
    onApiKeyChange: (String) -> Unit,
    onSelectReusableCredential: (String?) -> Unit,
    modifier: Modifier = Modifier,
    apiKeyLabel: String = "API Key",
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s16)) {
        if (canUseStoredCredential) {
            ReusableCredentialDropdown(
                reusableCredentials = reusableCredentials,
                selectedReusableCredential = selectedReusableCredential,
                onSelectReusableCredential = onSelectReusableCredential,
            )
        }
        EnclaveApiKeyField(
            label = apiKeyLabel,
            value = apiKey,
            onValueChange = onApiKeyChange,
            keyPresent = keyPresent,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun ReusableCredentialDropdown(
    reusableCredentials: List<ReusableApiCredentialUi>,
    selectedReusableCredential: ReusableApiCredentialUi?,
    onSelectReusableCredential: (String?) -> Unit,
) {
    var reusableCredentialDropdownExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        EnclaveTextButton(
            text =
                if (selectedReusableCredential == null) {
                    "Use Existing"
                } else {
                    "Using ${selectedReusableCredential.displayName}"
                },
            onClick = { reusableCredentialDropdownExpanded = true },
        )
        DropdownMenu(
            expanded = reusableCredentialDropdownExpanded,
            onDismissRequest = { reusableCredentialDropdownExpanded = false },
            modifier = Modifier.enclaveMenuSurface(),
        ) {
            if (selectedReusableCredential != null) {
                DropdownMenuItem(
                    text = { Text("Don't reuse a saved key") },
                    onClick = {
                        onSelectReusableCredential(null)
                        reusableCredentialDropdownExpanded = false
                    },
                )
            }
            reusableCredentials.forEach { credential ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(credential.displayName)
                            Text(
                                text = credential.providerLabel,
                                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                                color = EnclaveThemeAccessor.colors.textMuted,
                            )
                        }
                    },
                    onClick = {
                        onSelectReusableCredential(credential.credentialAlias)
                        reusableCredentialDropdownExpanded = false
                    },
                )
            }
        }
    }
}
