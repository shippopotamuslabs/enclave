package com.browntowndev.enclave.core.ui.component.byok

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.assignment.ApiModelConfigUi
import com.browntowndev.enclave.core.ui.component.assignment.ApiReasoningEffortUi
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
fun ConfigurationHeader(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.titleSmall,
        color = EnclaveThemeAccessor.colors.accent,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 8.dp),
    )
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

// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun PresetModelAndVisionSection(
    config: ApiModelConfigUi,
    selectedModelMetadata: DiscoveredApiModelUi?,
    discovery: ApiModelDiscoveryUiState,
    canFetchModels: Boolean,
    onConfigChange: (ApiModelConfigUi) -> Unit,
    callbacks: ModelDiscoveryFieldCallbacks,
) {
    val discoveredVisionCapability = selectedModelMetadata?.isMultimodal
    ModelSelectionField(
        config = config,
        discovery = discovery,
        canFetchModels = canFetchModels,
        onConfigChange = onConfigChange,
        callbacks = callbacks,
    )
    VisionCapabilitySwitch(
        discoveredVisionCapability = discoveredVisionCapability,
        config = config,
        onConfigChange = onConfigChange,
    )
}
