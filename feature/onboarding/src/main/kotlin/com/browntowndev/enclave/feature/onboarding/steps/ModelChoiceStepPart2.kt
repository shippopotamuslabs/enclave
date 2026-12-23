@file:Suppress("LongParameterList", "MagicNumber")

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

@Composable
internal fun ModelChoiceCardsColumn(
    selectedModelChoice: ModelChoice,
    onModelChoiceSelected: (ModelChoice) -> Unit,
) {
    Spacer(modifier = Modifier.height(16.dp))
    Text(
        text = "CHOOSE YOUR MODEL SOURCE",
        style =
            EnclaveThemeAccessor.spec.typography.headlineSmall.copy(
                fontWeight = FontWeight.Black,
                letterSpacing = EnclaveThemeAccessor.spec.typography.onboardingHeadingLetterSpacing,
            ),
        color = EnclaveThemeAccessor.colors.accent,
    )
    Spacer(modifier = Modifier.height(16.dp))

    ModelChoiceCard(
        choice = ModelChoice.LOCAL,
        selectedModelChoice = selectedModelChoice,
        title = "Use Local Models",
        body = "Runs entirely on your device. Secure, private, and no internet or API key required.",
        contentDescription = "Use Local Models",
        onModelChoiceSelected = onModelChoiceSelected,
    )

    Spacer(modifier = Modifier.height(16.dp))

    ModelChoiceCard(
        choice = ModelChoice.API,
        selectedModelChoice = selectedModelChoice,
        title = "Use an API Provider",
        body =
            "Connect to premium cloud-based providers (like OpenAI, xAI, " +
                "OpenRouter) for advanced capabilities.",
        contentDescription = "Use an API Provider",
        onModelChoiceSelected = onModelChoiceSelected,
    )

    Spacer(modifier = Modifier.height(16.dp))

    ModelChoiceCard(
        choice = ModelChoice.SET_UP_LATER,
        selectedModelChoice = selectedModelChoice,
        title = "Set Up Later",
        body = "Choose a local model or connect a provider in Settings when you're ready.",
        contentDescription = "Set up later in Settings",
        onModelChoiceSelected = onModelChoiceSelected,
    )
}

@Composable
internal fun ApiProviderConfigurationSection(
    selectedModelChoice: ModelChoice,
    selectedProvider: ApiProviderUi?,
    isConfigured: Boolean,
    borderColor: androidx.compose.ui.graphics.Color,
    onProviderSelected: (ApiProviderUi) -> Unit,
    onConfigureSelected: () -> Unit,
) {
    if (selectedModelChoice == ModelChoice.API) {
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
                        provider = provider,
                        isSelected = selectedProvider == provider,
                        isConfigured = isConfigured,
                        borderColor = borderColor,
                        onProviderSelected = onProviderSelected,
                        onConfigureSelected = onConfigureSelected,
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

@Composable
private fun ApiProviderChoiceRow(
    provider: ApiProviderUi,
    isSelected: Boolean,
    isConfigured: Boolean,
    borderColor: androidx.compose.ui.graphics.Color,
    onProviderSelected: (ApiProviderUi) -> Unit,
    onConfigureSelected: () -> Unit,
) {
    val label = apiProviderChoiceLabel(provider)
    val bgSelected = EnclaveThemeAccessor.colors.accent.copy(alpha = 0.12f)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = apiProviderRowBackground(isSelected, bgSelected),
                    borderColor = apiProviderRowBorderColor(isSelected, borderColor),
                ).clickable {
                    onProviderSelected(provider)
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
                isConfigured = isConfigured,
                onConfigureSelected = onConfigureSelected,
            )
        }
    }
}
