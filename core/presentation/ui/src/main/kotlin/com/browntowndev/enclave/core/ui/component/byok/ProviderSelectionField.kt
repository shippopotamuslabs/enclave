package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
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
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.enclaveMenuSurface
import com.browntowndev.enclave.domain.model.inference.DeepSeekEndpoint
import com.browntowndev.enclave.domain.model.inference.ZaiEndpoint

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderSelectionField(
    asset: ApiModelAssetUi,
    onAssetChange: (ApiModelAssetUi) -> Unit,
) {
    var providerDropdownExpanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = providerDropdownExpanded,
        onExpandedChange = { providerDropdownExpanded = it },
        modifier = Modifier.fillMaxWidth(),
    ) {
        EnclaveOutlinedTextField(
            value = asset.provider.displayName,
            onValueChange = {},
            readOnly = true,
            label = { Text("API Provider") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = providerDropdownExpanded) },
            modifier =
                Modifier
                    .padding(top = 16.dp)
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = providerDropdownExpanded,
            onDismissRequest = { providerDropdownExpanded = false },
            modifier = Modifier.enclaveMenuSurface(),
        ) {
            ApiProviderUi.entries.filter(ApiProviderUi::supportsChat).forEach { provider ->
                DropdownMenuItem(
                    text = { Text(provider.displayName) },
                    onClick = {
                        val nextBaseUrl =
                            when {
                                provider == ApiProviderUi.DEEPSEEK -> DeepSeekEndpoint.OFFICIAL.baseUrl
                                provider == ApiProviderUi.ZAI -> ZaiEndpoint.PUBLIC.baseUrl
                                asset.provider == ApiProviderUi.ZAI -> provider.defaultBaseUrl
                                asset.baseUrl.isNullOrBlank() ||
                                    asset.baseUrl == asset.provider.defaultBaseUrl ->
                                    provider.defaultBaseUrl
                                else -> asset.baseUrl
                            }
                        onAssetChange(
                            asset.copy(
                                provider = provider,
                                baseUrl = nextBaseUrl,
                            ),
                        )
                        providerDropdownExpanded = false
                    },
                )
            }
        }
    }
}
