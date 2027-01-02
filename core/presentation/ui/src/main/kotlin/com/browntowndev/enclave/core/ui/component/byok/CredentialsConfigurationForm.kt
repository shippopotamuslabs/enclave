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
// ENC-1435 (LongParameterList): hoisted BYOK form state/callback surface shared by settings configure screens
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
) {
    val isKeySaved = selectedReusableCredential != null || asset.credentialsId.isNotEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ProviderSelectionField(
            asset = asset,
            onAssetChange = onAssetChange,
        )

        CredentialsBaseUrlField(
            asset = asset,
            onAssetChange = onAssetChange,
        )

        ApiKeyWithReuseSection(
            reusableCredentials = reusableCredentials,
            selectedReusableCredential = selectedReusableCredential,
            canUseStoredCredential = asset.credentialsId.isEmpty() && reusableCredentials.isNotEmpty(),
            apiKey = apiKey,
            keyPresent = isKeySaved,
            onApiKeyChange = onApiKeyChange,
            onSelectReusableCredential = onSelectReusableCredential,
        )

        CredentialsTestConnectionRow(
            asset = asset,
            apiKey = apiKey,
            selectedReusableCredential = selectedReusableCredential,
            connectionTestStatus = connectionTestStatus,
            onTestConnection = onTestConnection,
        )

        EnclaveOutlinedTextField(
            value = asset.displayName,
            onValueChange = { onAssetChange(asset.copy(displayName = it)) },
            label = { Text("Display Name (e.g. My OpenAI)") },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CredentialsBaseUrlField(
    asset: ApiModelAssetUi,
    onAssetChange: (ApiModelAssetUi) -> Unit,
) {
    when (asset.provider) {
        ApiProviderUi.ZAI ->
            ZaiEndpointSelectionField(
                asset = asset,
                onAssetChange = onAssetChange,
            )
        ApiProviderUi.DEEPSEEK -> DeepSeekBaseUrlField()
        else ->
            // ENC-1496: always editable. A custom URL for a
            // vault-stored credential is refused at save (the vault
            // proxy drives canonical endpoints only).
            EnclaveOutlinedTextField(
                value = asset.baseUrl ?: "",
                onValueChange = { onAssetChange(asset.copy(baseUrl = it)) },
                label = { Text("Base URL (Optional)") },
                modifier = Modifier.fillMaxWidth(),
            )
    }
}

@Composable
private fun CredentialsTestConnectionRow(
    asset: ApiModelAssetUi,
    apiKey: String,
    selectedReusableCredential: ReusableApiCredentialUi?,
    connectionTestStatus: ApiConnectionTestStatus,
    onTestConnection: () -> Unit,
) {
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
            ConnectionTestButtonContent(connectionTestStatus = connectionTestStatus)
        }
    }
}

@Composable
private fun ConnectionTestButtonContent(connectionTestStatus: ApiConnectionTestStatus) {
    when (connectionTestStatus) {
        ApiConnectionTestStatus.TESTING -> {
            EnclaveCircularProgressIndicator(
                modifier = Modifier.padding(end = 8.dp).size(16.dp),
            )
            Text("Testing\u2026")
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
