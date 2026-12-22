package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.ReusableApiCredentialUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList")
@Composable
fun CredentialsConfigurationForm(
    asset: ApiModelAssetUi,
    reusableCredentials: List<ReusableApiCredentialUi>,
    selectedReusableCredential: ReusableApiCredentialUi?,
    apiKey: String,
    connectionTestStatus: ApiConnectionTestStatus,
    onAssetChange: (ApiModelAssetUi) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onSelectReusableCredential: (String?) -> Unit,
    onTestConnection: () -> Unit,
    baseUrlEnabled: Boolean = true,
) {
    val isKeySaved = selectedReusableCredential != null || asset.credentialsId.isNotEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ProviderSelectionField(
            asset = asset,
            onAssetChange = onAssetChange,
        )

        when (asset.provider) {
            ApiProviderUi.ZAI ->
                ZaiEndpointSelectionField(
                    asset = asset,
                    onAssetChange = onAssetChange,
                )
            ApiProviderUi.DEEPSEEK -> DeepSeekBaseUrlField()
            else ->
                EnclaveOutlinedTextField(
                    value = asset.baseUrl ?: "",
                    onValueChange = { onAssetChange(asset.copy(baseUrl = it)) },
                    enabled = baseUrlEnabled,
                    label = { Text("Base URL (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
        }

        ApiKeyWithReuseSection(
            reusableCredentials = reusableCredentials,
            selectedReusableCredential = selectedReusableCredential,
            canUseStoredCredential = asset.credentialsId.isEmpty() && reusableCredentials.isNotEmpty(),
            apiKey = apiKey,
            keyPresent = isKeySaved,
            onApiKeyChange = onApiKeyChange,
            onSelectReusableCredential = onSelectReusableCredential,
        )

        val isVaultedSavedAsset =
            asset.byokVaultCredentialId != null && apiKey.isBlank() && selectedReusableCredential == null
        val canTestConnection =
            !isVaultedSavedAsset &&
                (
                    apiKey.isNotBlank() ||
                        selectedReusableCredential != null ||
                        asset.credentialsId.isNotEmpty()
                    )
        if (isVaultedSavedAsset) {
            Text(
                text = "Vault credentials are used through your vault and can't be tested here.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EnclaveTextButton(
                onClick = onTestConnection,
                enabled = canTestConnection && connectionTestStatus != ApiConnectionTestStatus.TESTING,
            ) {
                when (connectionTestStatus) {
                    ApiConnectionTestStatus.TESTING -> {
                        EnclaveCircularProgressIndicator(
                            modifier = Modifier.padding(end = 8.dp).size(16.dp),
                        )
                        Text("Testing…")
                    }
                    ApiConnectionTestStatus.SUCCESS -> {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier =
                                Modifier
                                    .padding(end = 4.dp)
                                    .size(16.dp),
                        )
                        Text("Success")
                    }
                    ApiConnectionTestStatus.IDLE -> Text("Test")
                }
            }
        }

        EnclaveOutlinedTextField(
            value = asset.displayName,
            onValueChange = { onAssetChange(asset.copy(displayName = it)) },
            label = { Text("Display Name (e.g. My OpenAI)") },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
