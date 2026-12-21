package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDropdownField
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
    EnclaveDropdownField(
        label = "API Provider",
        selectedLabel = asset.provider.displayName,
        options = ApiProviderUi.entries.filter(ApiProviderUi::supportsChat),
        onOptionSelected = { provider ->
            val nextBaseUrl = nextBaseUrlForProviderSwitch(asset.provider, asset.baseUrl, provider)
            onAssetChange(
                asset.copy(
                    provider = provider,
                    baseUrl = nextBaseUrl,
                ),
            )
        },
        optionLabel = { it.displayName },
        fieldModifier = Modifier.padding(top = 16.dp),
    )
}
