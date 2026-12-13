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

/**
 * Base-URL outcome of a provider switch: DeepSeek/Z.ai force their official endpoints;
 * leaving Z.ai (or a blank/previous-provider-default URL) adopts the new provider
 * default; a custom URL is kept. Single owner shared by the settings provider field
 * and onboarding's provider-change handling.
 */
fun nextBaseUrlForProviderSwitch(
    previousProvider: ApiProviderUi,
    currentBaseUrl: String?,
    newProvider: ApiProviderUi,
): String? =
    when {
        newProvider == ApiProviderUi.DEEPSEEK -> DeepSeekEndpoint.OFFICIAL.baseUrl
        newProvider == ApiProviderUi.ZAI -> ZaiEndpoint.PUBLIC.baseUrl
        previousProvider == ApiProviderUi.ZAI -> newProvider.defaultBaseUrl
        currentBaseUrl.isNullOrBlank() || currentBaseUrl == previousProvider.defaultBaseUrl ->
            newProvider.defaultBaseUrl
        else -> currentBaseUrl
    }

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
                        val nextBaseUrl = nextBaseUrlForProviderSwitch(asset.provider, asset.baseUrl, provider)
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
