package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.EnclaveShimmer
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme

@Preview(showBackground = true, name = "Default Assignments Card")
@Composable
fun PreviewDefaultAssignmentsCard() {
    EnclaveTheme {
        Column(modifier = Modifier.padding(16.dp)) {
            DefaultAssignmentsCard(
                title = "General Chat",
                assignments =
                    MockSettingsData.baseUiState.assignments.assignments
                        .take(3),
                onEditAssignment = {},
                loading =
                    DefaultAssignmentLoading(
                        isLoading = false,
                        shimmer = EnclaveShimmer.fixed(progressState = remember { mutableStateOf(0f) }),
                        skeletonCount = 2,
                    ),
            )
        }
    }
}

@Preview(showBackground = true, name = "Assignment Asset Card")
@Composable
fun PreviewAssignmentAssetCard() {
    EnclaveTheme {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            AssignmentAssetCard(
                assignmentAssetCardArgs =
                    AssignmentAssetCardArgs(
                        title = "Meta Llama 3 8B (Vision)",
                        subtitle = "meta-llama • GGUF",
                        presetCount = 3,
                        isMultimodal = true,
                        onClick = {},
                    ),
            )
            AssignmentAssetCard(
                assignmentAssetCardArgs =
                    AssignmentAssetCardArgs(
                        title = "Meta Llama 3 8B",
                        subtitle = "meta-llama • GGUF",
                        presetCount = 3,
                        onClick = {},
                    ),
            )
        }
    }
}

@Preview(showBackground = true, name = "Provided Assignment Card")
@Composable
fun PreviewProvidedAssignmentCard() {
    EnclaveTheme {
        Column(modifier = Modifier.padding(16.dp)) {
            DefaultAssignmentsCard(
                title = "General Chat",
                assignments =
                    listOf(
                        DefaultModelAssignmentUi(
                            modelType = ModelTypeUi.MAIN,
                            source = ModelSourceUi.PROVIDED,
                            currentModelName = "OpenAI: GPT-5",
                            displayLabel = "Synthesis",
                            providerName = PROVIDED_PROVIDER_LABEL,
                            presetName = "OpenAI: GPT-5",
                            modelId = "openai/gpt-5",
                        ),
                    ),
                onEditAssignment = {},
                loading =
                    DefaultAssignmentLoading(
                        isLoading = false,
                        shimmer = EnclaveShimmer.fixed(progressState = remember { mutableStateOf(0f) }),
                        skeletonCount = 1,
                    ),
            )
        }
    }
}

@Preview(showBackground = true, name = "Model Card")
@Composable
fun PreviewModelCard() {
    EnclaveTheme {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ModelCard(
                title = "Llama 3 8B",
                subtitle = "Local • GGUF",
                isSelected = false,
                onClick = {},
            )
            ModelCard(
                title = "GPT-4o",
                subtitle = "OpenAI • Cloud",
                isSelected = true,
                onClick = {},
            )
        }
    }
}
