// ENC-1413 (MagicNumber): retained from the Part files; dp dimensions are idiomatic Compose layout values in this step ui.
@file:Suppress("MagicNumber")

package com.browntowndev.enclave.feature.onboarding.steps

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiProviderUi
import com.browntowndev.enclave.core.ui.component.enclave.EnclavePanel
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.onboarding.ModelChoice

internal data class ApiProviderConfigurationSectionArgs(
    val selectedModelChoice: ModelChoice,
    val selectedProvider: ApiProviderUi?,
    val isConfigured: Boolean,
    val borderColor: androidx.compose.ui.graphics.Color,
    val onProviderSelected: (ApiProviderUi) -> Unit,
    val onConfigureSelected: () -> Unit,
)

@Composable
internal fun ApiProviderConfigurationSection(args: ApiProviderConfigurationSectionArgs) {
    if (args.selectedModelChoice == ModelChoice.API) {
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "API PROVIDER CONFIGURATION",
            style =
                EnclaveThemeAccessor.spec.typography.titleSmall.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = EnclaveThemeAccessor.spec.typography.onboardingSubheadingLetterSpacing,
                ),
            color = EnclaveThemeAccessor.colors.accent,
        )
        Spacer(modifier = Modifier.height(12.dp))

        // Provider selection panel
        EnclavePanel(
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ApiProviderUi.entries.filter(ApiProviderUi::supportsChat).forEach { provider ->
                    ApiProviderChoiceRow(
                        ApiProviderChoiceRowArgs(
                            provider = provider,
                            isSelected = args.selectedProvider == provider,
                            isConfigured = args.isConfigured,
                            borderColor = args.borderColor,
                            onProviderSelected = args.onProviderSelected,
                            onConfigureSelected = args.onConfigureSelected,
                        ),
                    )
                }
            }
        }
    }
}

private fun apiProviderChoiceLabel(provider: ApiProviderUi): String =
    if (provider == ApiProviderUi.OPENROUTER) {
        "${provider.displayName} (Recommended)"
    } else {
        provider.displayName
    }

@Composable
private fun apiProviderRowBackground(
    isSelected: Boolean,
    bgSelected: androidx.compose.ui.graphics.Color,
): androidx.compose.ui.graphics.Color =
    if (isSelected) bgSelected else EnclaveThemeAccessor.colors.surfaceRaised

@Composable
private fun apiProviderRowBorderColor(
    isSelected: Boolean,
    borderColor: androidx.compose.ui.graphics.Color,
): androidx.compose.ui.graphics.Color =
    if (isSelected) EnclaveThemeAccessor.colors.accent else borderColor

internal data class ApiProviderChoiceRowArgs(
    val provider: ApiProviderUi,
    val isSelected: Boolean,
    val isConfigured: Boolean,
    val borderColor: androidx.compose.ui.graphics.Color,
    val onProviderSelected: (ApiProviderUi) -> Unit,
    val onConfigureSelected: () -> Unit,
)

@Composable
private fun ApiProviderChoiceRow(args: ApiProviderChoiceRowArgs) {
    val provider = args.provider
    val isSelected = args.isSelected
    val onConfigureSelected = args.onConfigureSelected
    val label = apiProviderChoiceLabel(provider)
    val bgSelected = EnclaveThemeAccessor.colors.accent.copy(alpha = 0.12f)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = apiProviderRowBackground(isSelected, bgSelected),
                    borderColor = apiProviderRowBorderColor(isSelected, args.borderColor),
                ).clickable {
                    args.onProviderSelected(provider)
                    if (isSelected) {
                        onConfigureSelected()
                    }
                }.semantics { contentDescription = label }
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        ApiProviderRowLabel(label = label, isSelected = isSelected)
        if (isSelected) {
            ApiProviderConfigureAction(
                provider = provider,
                isConfigured = args.isConfigured,
                onConfigureSelected = onConfigureSelected,
            )
        }
    }
}

@Composable
internal fun ApiProviderRowLabel(
    label: String,
    isSelected: Boolean,
) {
    Text(
        text = label,
        style =
            EnclaveThemeAccessor.spec.typography.bodyLarge.copy(
                fontWeight = apiProviderLabelWeight(isSelected),
            ),
        color = apiProviderLabelColor(isSelected),
    )
}

private fun apiProviderLabelWeight(isSelected: Boolean): FontWeight =
    if (isSelected) FontWeight.Bold else FontWeight.Medium

@Composable
private fun apiProviderLabelColor(
    isSelected: Boolean,
): androidx.compose.ui.graphics.Color =
    if (isSelected) EnclaveThemeAccessor.colors.accent else EnclaveThemeAccessor.colors.textPrimary

private fun apiProviderConfigureText(isConfigured: Boolean): String =
    if (isConfigured) "Configured" else "Configure"

@Composable
internal fun ApiProviderConfigureAction(
    provider: ApiProviderUi,
    isConfigured: Boolean,
    onConfigureSelected: () -> Unit,
) {
    Text(
        text = apiProviderConfigureText(isConfigured),
        modifier =
            Modifier
                .clickable { onConfigureSelected() }
                .semantics { contentDescription = "Configure ${provider.displayName}" }
                .padding(horizontal = 8.dp, vertical = 4.dp),
        style = EnclaveThemeAccessor.spec.typography.labelSmall,
        color = EnclaveThemeAccessor.colors.accent,
    )
}
