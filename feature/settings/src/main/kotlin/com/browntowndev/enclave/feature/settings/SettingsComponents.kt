package com.browntowndev.enclave.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.EnclaveShimmer
import com.browntowndev.enclave.core.ui.component.EnclaveSkeletonBox
import com.browntowndev.enclave.core.ui.component.PersistentTooltip
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveIconButton
import com.browntowndev.enclave.core.ui.component.enclave.enclaveBorderColor
import com.browntowndev.enclave.core.ui.component.enclave.enclaveSurface
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun SettingsProviderCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingContent: @Composable () -> Unit = {},
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = false,
                ).clickable(onClick = onClick)
                .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = subtitle,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        trailingContent()
    }
}

// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
internal fun SettingsAssignmentRow(
    displayLabel: String,
    presetName: String,
    providerName: String?,
    modelName: String?,
    isMultimodal: Boolean,
    modelTypeDescription: String,
    onEditClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = false,
                ).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AssignmentRowLabelColumn(
            assignmentRowLabelColumnArgs =
                AssignmentRowLabelColumnArgs(
                    displayLabel = displayLabel,
                    presetName = presetName,
                    providerName = providerName,
                    modelName = modelName,
                    isMultimodal = isMultimodal,
                    modelTypeDescription = modelTypeDescription,
                ),
        )
        EnclaveIconButton(
            onClick = onEditClick,
            icon = Icons.Default.Edit,
            contentDescription = "Change assignment",
        )
    }
}

private data class AssignmentRowLabelColumnArgs(
    val displayLabel: String,
    val presetName: String,
    val providerName: String?,
    val modelName: String?,
    val isMultimodal: Boolean,
    val modelTypeDescription: String,
)

@Composable
private fun androidx.compose.foundation.layout.RowScope.AssignmentRowLabelColumn(
    assignmentRowLabelColumnArgs: AssignmentRowLabelColumnArgs,
) {
    Column(modifier = Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = assignmentRowLabelColumnArgs.displayLabel,
                style = EnclaveThemeAccessor.spec.typography.labelLarge,
                color = EnclaveThemeAccessor.colors.accent,
                fontWeight = FontWeight.Bold,
            )
            if (assignmentRowLabelColumnArgs.isMultimodal) {
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.Visibility,
                    contentDescription = "Vision capable",
                    modifier = Modifier.size(16.dp),
                    tint = EnclaveThemeAccessor.colors.accent,
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            PersistentTooltip(description = assignmentRowLabelColumnArgs.modelTypeDescription)
        }
        Spacer(modifier = Modifier.size(4.dp))
        Text(
            text = assignmentRowLabelColumnArgs.presetName,
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        assignmentRowLabelColumnArgs.providerName?.let {
            Text(
                text = "Provider: $it",
                style = EnclaveThemeAccessor.spec.typography.labelSmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
        assignmentRowLabelColumnArgs.modelName?.let {
            Text(
                text = "Model: $it",
                style = EnclaveThemeAccessor.spec.typography.labelSmall,
                color = EnclaveThemeAccessor.colors.textMuted,
            )
        }
    }
}

@Composable
internal fun SettingsAssignmentRowSkeleton(
    shimmer: EnclaveShimmer,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .enclaveSurface(
                    backgroundColor = EnclaveThemeAccessor.colors.surfaceRaised,
                    borderColor = enclaveBorderColor(),
                    withShadow = false,
                ).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            EnclaveSkeletonBox(
                shimmer = shimmer,
                modifier =
                    Modifier
                        .width(80.dp)
                        .height(16.dp),
                shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner),
            )
            Spacer(modifier = Modifier.size(6.dp))
            EnclaveSkeletonBox(
                shimmer = shimmer,
                modifier =
                    Modifier
                        .width(150.dp)
                        .height(18.dp),
                shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner),
            )
            Spacer(modifier = Modifier.size(4.dp))
            EnclaveSkeletonBox(
                shimmer = shimmer,
                modifier =
                    Modifier
                        .width(110.dp)
                        .height(12.dp),
                shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.extraSmallCorner),
            )
        }
        EnclaveSkeletonBox(
            shimmer = shimmer,
            modifier = Modifier.size(36.dp),
            shape = RoundedCornerShape(EnclaveThemeAccessor.shapes.smallCorner),
        )
    }
}
