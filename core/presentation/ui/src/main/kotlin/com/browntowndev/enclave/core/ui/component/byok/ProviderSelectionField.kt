package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDropdownField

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
        // Closed-set providers force their endpoint on switch; the URL comes
        // from the provider policy (ApiProvider.defaultBaseUrl), not a
        // presentation-side endpoint constant.
        newProvider == ApiProviderUi.DEEPSEEK || newProvider == ApiProviderUi.ZAI ->
            newProvider.defaultBaseUrl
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
        selectedOption = asset.provider,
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
        modifier = Modifier.padding(top = 16.dp),
    )
}
