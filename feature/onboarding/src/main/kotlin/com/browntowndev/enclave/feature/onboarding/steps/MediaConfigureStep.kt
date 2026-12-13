package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.MediaProviderAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.toDomain
import com.browntowndev.enclave.core.ui.component.byok.ApiModelDiscoveryUiState
import com.browntowndev.enclave.core.ui.component.byok.MediaConfigurationForm
import com.browntowndev.enclave.core.ui.component.byok.ModelDiscoveryFieldCallbacks
import com.browntowndev.enclave.core.ui.component.byok.isMediaProviderSaveEnabled
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import androidx.compose.material3.Text

/**
 * Full-screen media configure step (ENC-725): hosts the exact shared Settings
 * media form (`MediaConfigurationForm`) with a pinned save footer. Confirming
 * returns to the media step without advancing the pager; persistence stays
 * deferred to onboarding completion.
 */
@Composable
fun MediaConfigureStep(
    draft: MediaProviderAssetUi,
    discovery: ApiModelDiscoveryUiState,
    apiKey: String,
    discoveryError: String?,
    discoveryCallbacks: ModelDiscoveryFieldCallbacks,
    onAssetChange: (MediaProviderAssetUi) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        ConfigureStepHeader(
            title = "Media Generation Models",
            onBack = onBack,
        )

        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding),
        ) {
            discoveryError?.let { error ->
                Text(
                    text = error,
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.error,
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
            MediaConfigurationForm(
                draft = draft,
                discovery = discovery,
                reusableCredentials = emptyList(),
                selectedReusableCredential = null,
                apiKey = apiKey,
                onAssetChange = onAssetChange,
                onApiKeyChange = onApiKeyChange,
                onSelectReusableApiCredential = {},
                discoveryCallbacks = discoveryCallbacks,
                showUseAsDefault = false,
            )
            Spacer(modifier = Modifier.height(32.dp))
        }

        EnclavePrimaryButton(
            text = "Save Media Provider",
            onClick = onConfirm,
            enabled =
                isMediaProviderSaveEnabled(
                    displayName = draft.displayName,
                    modelName = draft.modelName,
                    capability = draft.capability.toDomain(),
                    tasks = draft.tasks.map { it.toDomain() }.toSet(),
                    apiKeyPresent = apiKey.isNotBlank(),
                ),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = EnclaveThemeAccessor.screenHorizontalPadding)
                    .padding(bottom = 20.dp),
        )
    }
}
