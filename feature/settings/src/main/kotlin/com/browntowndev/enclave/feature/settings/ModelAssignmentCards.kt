package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChevronCard
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSectionHeader
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSelectionCard
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DefaultAssignmentsCard(
    title: String,
    assignments: List<DefaultModelAssignmentUi>,
    onEditAssignment: (ModelTypeUi) -> Unit,
    loading: DefaultAssignmentLoading,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s4)) {
        EnclaveSectionHeader(text = title)
        if (loading.isLoading) {
            repeat(loading.skeletonCount) {
                SettingsAssignmentRowSkeleton(shimmer = loading.shimmer)
            }
        } else {
            assignments.forEach { assignment ->
                val rowDisplay = assignment.assignmentRowDisplay
                SettingsAssignmentRow(
                    labels =
                        AssignmentRowLabels(
                            displayLabel = assignment.displayLabel,
                            presetName = rowDisplay.presetName,
                            providerName = rowDisplay.providerName,
                            modelName = rowDisplay.modelName,
                            isMultimodal = assignment.isMultimodal,
                            modelTypeDescription = assignment.modelType.toDomain().description,
                        ),
                    onEditClick = { onEditAssignment(assignment.modelType) },
                )
            }
        }
    }
}

@Composable
internal fun AssignmentAssetCard(assignmentAssetCardArgs: AssignmentAssetCardArgs) {
    EnclaveChevronCard(
        title = assignmentAssetCardArgs.title,
        subtitle = assignmentAssetCardArgs.subtitle,
        footer = "${assignmentAssetCardArgs.presetCount} Preset(s) available",
        isMultimodal = assignmentAssetCardArgs.isMultimodal,
        onClick = assignmentAssetCardArgs.onClick,
        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
    )
}

@Composable
internal fun ModelCard(
    title: String,
    subtitle: String? = null,
    isSelected: Boolean = false,
    onClick: () -> Unit,
) {
    // Preview-only card (ENC-437): spec-sourced on the canonical
    // selection card instead of a raw ListItem with literal corners.
    EnclaveSelectionCard(
        title = title,
        subtitle = subtitle,
        isSelected = isSelected,
        onClick = onClick,
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
    )
}
