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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelAssetUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.assignment.OpenAiApiModeUi
import com.browntowndev.enclave.core.ui.component.assignment.ReusableApiCredentialUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveCircularProgressIndicator
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveTextButton
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.domain.model.config.isValidOptionalHttpsBaseUrl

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
    baseUrlEnabled: Boolean = true,
    testConnectionHint: String? = null,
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
            baseUrlEnabled = baseUrlEnabled,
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
            canTestConnection = apiKey.isNotBlank() || selectedReusableCredential != null || asset.credentialsId.isNotEmpty(),
            connectionTestStatus = connectionTestStatus,
            onTestConnection = onTestConnection,
            testConnectionHint = testConnectionHint,
        )

        EnclaveOutlinedTextField(
            value = asset.displayName,
            onValueChange = { onAssetChange(asset.copy(displayName = it)) },
            label = { Text("Display Name (e.g. My OpenAI)") },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

internal data class NormalizedBaseUrlInput(
    val baseUrl: String?,
    val openaiApiMode: OpenAiApiModeUi,
)

internal fun baseUrlInputTransition(
    provider: ApiProviderUi,
    raw: String,
    currentMode: OpenAiApiModeUi,
): NormalizedBaseUrlInput {
    if (!provider.supportsOpenAiApiMode) {
        return NormalizedBaseUrlInput(baseUrl = raw.takeIf { it.isNotBlank() }, openaiApiMode = currentMode)
    }
    val candidate = raw.trim().trimEnd('/')
    val lower = candidate.lowercase()
    val suffix =
        when {
            lower.endsWith("/chat/completions") -> OpenAiApiModeUi.CHAT_COMPLETIONS to "/chat/completions"
            lower.endsWith("/responses") -> OpenAiApiModeUi.RESPONSES to "/responses"
            else -> null
        } ?: return NormalizedBaseUrlInput(baseUrl = raw.takeIf { it.isNotBlank() }, openaiApiMode = currentMode)
    val stripped = candidate.dropLast(suffix.second.length).trimEnd('/')
    return NormalizedBaseUrlInput(
        baseUrl = stripped.takeIf { it.isNotBlank() },
        openaiApiMode = suffix.first,
    )
}

internal fun baseUrlErrorText(
    baseUrl: String?,
    baseUrlEnabled: Boolean,
): String? =
    if (!baseUrlEnabled || isValidOptionalHttpsBaseUrl(baseUrl)) null else "Use a URL that starts with https://."

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CredentialsBaseUrlField(
    asset: ApiModelAssetUi,
    onAssetChange: (ApiModelAssetUi) -> Unit,
    baseUrlEnabled: Boolean,
) {
    when (asset.provider) {
        ApiProviderUi.ZAI ->
            ZaiEndpointSelectionField(
                asset = asset,
                onAssetChange = onAssetChange,
            )
        ApiProviderUi.DEEPSEEK -> DeepSeekBaseUrlField()
        else -> {
            val errorText = baseUrlErrorText(asset.baseUrl, baseUrlEnabled)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EnclaveOutlinedTextField(
                    value = asset.baseUrl ?: "",
                    onValueChange = { raw ->
                        val next =
                            baseUrlInputTransition(
                                provider = asset.provider,
                                raw = raw,
                                currentMode = asset.openaiApiMode,
                            )
                        onAssetChange(
                            asset.copy(
                                baseUrl = next.baseUrl,
                                openaiApiMode = next.openaiApiMode,
                            ),
                        )
                    },
                    enabled = baseUrlEnabled,
                    isError = errorText != null,
                    supportingText = errorText?.let { { Text(it) } },
                    label = { Text("Base URL (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (asset.provider.supportsOpenAiApiMode) {
                    OpenAiEndpointModeField(
                        asset = asset,
                        onAssetChange = onAssetChange,
                    )
                }
            }
        }
    }
}

@Composable
private fun OpenAiEndpointModeField(
    asset: ApiModelAssetUi,
    onAssetChange: (ApiModelAssetUi) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Endpoint API",
            style = EnclaveThemeAccessor.spec.typography.labelLarge,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        EnclaveSegmentedControl(
            options = OpenAiApiModeUi.entries.map { it.displayName },
            selectedIndex = asset.openaiApiMode.ordinal,
            onOptionSelected = { index ->
                OpenAiApiModeUi.entries.getOrNull(index)?.let { selected ->
                    onAssetChange(asset.copy(openaiApiMode = selected))
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CredentialsTestConnectionRow(
    canTestConnection: Boolean,
    connectionTestStatus: ApiConnectionTestStatus,
    onTestConnection: () -> Unit,
    testConnectionHint: String?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (testConnectionHint != null) {
            Text(
                text = testConnectionHint,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.weight(1f),
            )
        }
        EnclaveTextButton(
            onClick = onTestConnection,
            enabled =
                canTestConnection &&
                    testConnectionHint == null &&
                    connectionTestStatus != ApiConnectionTestStatus.TESTING,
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
