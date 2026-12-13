package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.layout.Arrangement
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
import com.browntowndev.enclave.core.ui.component.byok.TtsConfigurationForm
import com.browntowndev.enclave.core.ui.component.byok.isTtsProviderSaveEnabled
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePrimaryButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.onboarding.TtsConfigureUiState
import androidx.compose.material3.Text

/**
 * Full-screen TTS configure step (ENC-727): hosts the exact shared Settings
 * TTS form (`TtsConfigurationForm`) with a pinned save footer. Voices/models
 * come from the shared domain catalog and provider discovery. Confirming
 * returns to the media step without advancing the pager; persistence stays
 * deferred to onboarding completion.
 */
@Composable
fun TtsConfigureStep(
    ttsState: TtsConfigureUiState,
    onConfirm: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val draft = ttsState.draft
    Column(modifier = modifier.fillMaxSize()) {
        ConfigureStepHeader(
            title = "TTS Provider",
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
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ttsState.discoveryError?.let { error ->
                Text(
                    text = error,
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.error,
                )
            }
            TtsConfigurationForm(
                draft = draft,
                discovery = ttsState.discovery,
                reusableCredentials = emptyList(),
                selectedReusableCredential = null,
                apiKey = ttsState.apiKey,
                onAssetChange = ttsState.callbacks.onAssetChange,
                onApiKeyChange = ttsState.callbacks.onApiKeyChange,
                onSelectReusableApiCredential = {},
                discoveryCallbacks = ttsState.callbacks.discoveryCallbacks,
            )
            Spacer(modifier = Modifier.height(32.dp))
        }

        EnclavePrimaryButton(
            text = "Save TTS Provider",
            onClick = onConfirm,
            enabled =
                isTtsProviderSaveEnabled(
                    displayName = draft.displayName,
                    voiceName = draft.voiceName,
                    apiKeyPresent = ttsState.apiKey.isNotBlank(),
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
