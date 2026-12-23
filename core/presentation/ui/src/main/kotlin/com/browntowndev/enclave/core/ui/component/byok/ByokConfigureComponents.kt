package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.PersistentTooltip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDropdownField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveOutlinedTextField
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.component.assignment.ApiReasoningEffortUi
import com.browntowndev.enclave.core.ui.component.assignment.CustomHeaderUi
import com.browntowndev.enclave.core.ui.component.assignment.OpenRouterDataCollectionPolicyUi
import com.browntowndev.enclave.core.ui.component.assignment.OpenRouterProviderSortUi
import com.browntowndev.enclave.core.ui.component.assignment.OpenRouterRoutingConfigurationUi

@Composable
fun OpenRouterRoutingCard(
    routing: OpenRouterRoutingConfigurationUi,
    onRoutingChange: (OpenRouterRoutingConfigurationUi) -> Unit,
    canSelectTargetProvider: Boolean = false,
    onShowProvidersSheet: () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ConfigurationHeader("OpenRouter Routing")
        OpenRouterRoutingSection(
            routing = routing,
            onRoutingChange = onRoutingChange,
            canSelectTargetProvider = canSelectTargetProvider,
            onShowProvidersSheet = onShowProvidersSheet,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenRouterRoutingSection(
    routing: OpenRouterRoutingConfigurationUi,
    onRoutingChange: (OpenRouterRoutingConfigurationUi) -> Unit,
    canSelectTargetProvider: Boolean = false,
    onShowProvidersSheet: () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        RoutingTargetProviderField(
            routing = routing,
            canSelectTargetProvider = canSelectTargetProvider,
            onShowProvidersSheet = onShowProvidersSheet,
        )

        RoutingSwitchRow(
            label = "Allow Fallbacks",
            description = routingFallbacksDescription(routing),
            checked = routing.allowFallbacks,
            onCheckedChange = { onRoutingChange(routing.copy(allowFallbacks = it)) },
            enabled = routing.preferredProvider == null,
        )

        RoutingFallbackOptions(routing = routing, onRoutingChange = onRoutingChange)
    }
}

private fun routingFallbacksDescription(routing: OpenRouterRoutingConfigurationUi): String =
    if (routing.preferredProvider != null) {
        "Pinned to a provider — fallbacks disabled to keep the prompt cache warm."
    } else {
        "OpenRouter may fall back to alternate providers when the primary one is unavailable."
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoutingTargetProviderField(
    routing: OpenRouterRoutingConfigurationUi,
    canSelectTargetProvider: Boolean,
    onShowProvidersSheet: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("OpenRouterPreferredProviderBox")
                .then(
                    if (canSelectTargetProvider) {
                        Modifier.clickable(onClick = onShowProvidersSheet)
                    } else {
                        Modifier
                    },
                ),
    ) {
        EnclaveOutlinedTextField(
            value = routing.preferredProvider ?: "Automatic",
            onValueChange = {},
            readOnly = true,
            enabled = false,
            label = { Text("Target Provider") },
            supportingText =
                if (canSelectTargetProvider) {
                    null
                } else {
                    { Text("Select a model before choosing a target provider.") }
                },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "Select target provider",
                    tint = EnclaveThemeAccessor.colors.textMuted,
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoutingFallbackOptions(
    routing: OpenRouterRoutingConfigurationUi,
    onRoutingChange: (OpenRouterRoutingConfigurationUi) -> Unit,
) {
    val showFallbackOptions = routing.preferredProvider == null || routing.allowFallbacks
    if (showFallbackOptions) {
            EnclaveDropdownField(
                label = "Provider Sort",
                selectedOption = routing.providerSort,
                options = OpenRouterProviderSortUi.entries,
                onOptionSelected = { sort ->
                    onRoutingChange(routing.copy(providerSort = sort))
                },
                optionLabel = { it.displayName },
            )

            RoutingSwitchRow(
                label = "Require Parameters",
                description = "Only route to providers that support every parameter in the request.",
                checked = routing.requireParameters,
                onCheckedChange = { onRoutingChange(routing.copy(requireParameters = it)) },
            )

            RoutingSwitchRow(
                label = "Allow Data Collection",
                description = "Allow providers to collect and store prompts and completions.",
                checked = routing.dataCollectionPolicy == OpenRouterDataCollectionPolicyUi.ALLOW,
                onCheckedChange = { allowed ->
                    onRoutingChange(
                        routing.copy(
                            dataCollectionPolicy =
                                if (allowed) {
                                    OpenRouterDataCollectionPolicyUi.ALLOW
                                } else {
                                    OpenRouterDataCollectionPolicyUi.DENY
                                },
                        ),
                    )
                },
            )

            RoutingSwitchRow(
                label = "Zero Data Retention",
                description = "Prefer providers that support zero data retention for this request.",
                checked = routing.zeroDataRetention,
                onCheckedChange = { onRoutingChange(routing.copy(zeroDataRetention = it)) },
            )
        }
}

@Composable
fun RoutingSwitchRow(
    label: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, fontWeight = FontWeight.Medium)
            Spacer(modifier = Modifier.width(4.dp))
            PersistentTooltip(description = description)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

internal data class ReasoningOptionUi(
    val label: String,
    val effort: ApiReasoningEffortUi,
)

internal fun reasoningOptions(policy: ApiReasoningPolicyUi): List<ReasoningOptionUi> =
    policy.supportedEfforts.map { effort ->
        ReasoningOptionUi(
            label = reasoningLabel(effort, policy),
            effort = effort,
        )
    }

internal fun reasoningSelectionLabel(
    effort: ApiReasoningEffortUi?,
    policy: ApiReasoningPolicyUi,
): String = effort?.let { reasoningLabel(it, policy) } ?: ""

private fun reasoningLabel(
    effortUi: ApiReasoningEffortUi,
    policy: ApiReasoningPolicyUi,
): String =
    if (policy.controlStyle == ApiReasoningControlStyleUi.XAI_MULTI_AGENT) {
        if (effortUi == ApiReasoningEffortUi.HIGH || effortUi == ApiReasoningEffortUi.XHIGH) {
            "16 agents"
        } else {
            "4 agents"
        }
    } else {
        effortUi.displayName
    }

@Composable
fun CustomHeadersList(
    customHeaders: List<CustomHeaderUi>,
    onNavigateToCustomHeaders: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(horizontal = 8.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CustomHeadersPreview(customHeaders = customHeaders)
        CustomHeadersConfigureRow(onNavigateToCustomHeaders = onNavigateToCustomHeaders)
    }
}
