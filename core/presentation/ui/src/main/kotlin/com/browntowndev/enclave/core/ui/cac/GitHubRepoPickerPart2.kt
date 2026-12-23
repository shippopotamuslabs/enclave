package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserDividedItems
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserGroup
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveChooserIconSlot
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

@Composable
internal fun RepoPickerChoosePrompt(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.bodySmall,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
}

/** Grouped rows in a plain (non-lazy) [EnclaveChooserGroup], divided between rows. */
@Composable
internal fun GroupedRepositoryRows(
    repositories: List<String>,
    selectedRepository: String,
    radioSelection: Boolean,
    leadingIcon: (@Composable () -> Unit)?,
    onRepositorySelected: (String) -> Unit,
) {
    EnclaveChooserGroup {
        EnclaveChooserDividedItems(repositories) { repository ->
            RepoPickerReadyRow(
                repoPickerReadyRowArgs = RepoPickerReadyRowArgs(
                    repository = repository,
                    selected = repository == selectedRepository,
                    radioSelection = radioSelection,
                    leadingIcon = leadingIcon,
                    grouped = true,
                    onClick = { onRepositorySelected(repository) },
                ),
            )
        }
    }
}

internal data class RepoPickerGroupedLazyRowArgs(
    val repository: String,
    val selected: Boolean,
    val radioSelection: Boolean,
    val leadingIcon: (@Composable () -> Unit)?,
    val isFirst: Boolean,
    val isLast: Boolean,
    val showDivider: Boolean,
    val onClick: () -> Unit,
)

/**
 * One lazy grouped row: surfaceVariant background with rounded corners only
 * on the section's first/last row, plus the hairline divider above it, so a
 * section reads as one grouped container without composing all its rows.
 */
@Composable
internal fun RepoPickerGroupedLazyRow(
    repoPickerGroupedLazyRowArgs: RepoPickerGroupedLazyRowArgs,
) {
    val zero = CornerSize(0.dp)
    val radius = (MaterialTheme.shapes.medium as? CornerBasedShape)?.topStart ?: zero
    val shape =
        RoundedCornerShape(
            topStart = if (repoPickerGroupedLazyRowArgs.isFirst) radius else zero,
            topEnd = if (repoPickerGroupedLazyRowArgs.isFirst) radius else zero,
            bottomStart = if (repoPickerGroupedLazyRowArgs.isLast) radius else zero,
            bottomEnd = if (repoPickerGroupedLazyRowArgs.isLast) radius else zero,
        )
    Column(
        modifier =
            Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (repoPickerGroupedLazyRowArgs.showDivider) EnclaveChooserDivider()
        RepoPickerReadyRow(
            repoPickerReadyRowArgs = RepoPickerReadyRowArgs(
                repository = repoPickerGroupedLazyRowArgs.repository,
                selected = repoPickerGroupedLazyRowArgs.selected,
                radioSelection = repoPickerGroupedLazyRowArgs.radioSelection,
                leadingIcon = repoPickerGroupedLazyRowArgs.leadingIcon,
                grouped = true,
                onClick = repoPickerGroupedLazyRowArgs.onClick,
            ),
        )
    }
}

private fun repoPickerSelectionModifier(
    radioSelection: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
): Modifier =
    if (radioSelection) {
        Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
    } else {
        Modifier.clickable(onClick = onClick)
    }

private fun repoPickerVerticalPadding(
    grouped: Boolean,
    radioSelection: Boolean,
) =
    if (grouped) {
        12.dp
    } else if (radioSelection) {
        6.dp
    } else {
        10.dp
    }

internal data class RepoPickerReadyRowArgs(
    val repository: String,
    val selected: Boolean,
    val radioSelection: Boolean,
    val leadingIcon: (@Composable () -> Unit)?,
    val onClick: () -> Unit,
    val grouped: Boolean = false,
)

@Composable
internal fun RepoPickerReadyRow(
    repoPickerReadyRowArgs: RepoPickerReadyRowArgs,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .then(repoPickerSelectionModifier(radioSelection =
                    repoPickerReadyRowArgs.radioSelection, selected =
                        repoPickerReadyRowArgs.selected, onClick = repoPickerReadyRowArgs.onClick))
                .padding(
                    horizontal = if (repoPickerReadyRowArgs.grouped) 16.dp else 0.dp,
                    vertical =
                        repoPickerVerticalPadding(grouped =
                            repoPickerReadyRowArgs.grouped, radioSelection = repoPickerReadyRowArgs.radioSelection),
                ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RepoPickerLeadingContent(leadingIcon = repoPickerReadyRowArgs.leadingIcon, grouped = repoPickerReadyRowArgs.grouped)
        Text(
            text = repoPickerReadyRowArgs.repository,
            modifier = Modifier.weight(1f),
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            color = EnclaveThemeAccessor.colors.textPrimary,
        )
        RepoPickerTrailingIndicator(selected = repoPickerReadyRowArgs.selected, radioSelection = repoPickerReadyRowArgs.radioSelection)
    }
}

@Composable
private fun RepoPickerLeadingContent(
    leadingIcon: (@Composable () -> Unit)?,
    grouped: Boolean,
) {
    if (leadingIcon != null) {
        if (grouped) {
            EnclaveChooserIconSlot { leadingIcon() }
        } else {
            leadingIcon()
        }
        Spacer(modifier = Modifier.width(12.dp))
    }
}

@Composable
private fun RepoPickerTrailingIndicator(
    selected: Boolean,
    radioSelection: Boolean,
) {
    if (radioSelection) {
        RepoPickerRadioIndicator(selected = selected)
    } else if (selected) {
        Icon(
            imageVector = Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textPrimary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun RepoPickerRadioIndicator(selected: Boolean) {
    val ringColor =
        if (selected) EnclaveThemeAccessor.colors.textPrimary else EnclaveThemeAccessor.colors.textMuted
    Box(
        modifier =
            Modifier
                .size(20.dp)
                .border(2.dp, ringColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(
                modifier =
                    Modifier
                        .size(10.dp)
                        .background(EnclaveThemeAccessor.colors.textPrimary, CircleShape),
            )
        }
    }
}

@Composable
internal fun RepoPickerMutedText(text: String) {
    Text(
        text = text,
        style = EnclaveThemeAccessor.spec.typography.bodyMedium,
        color = EnclaveThemeAccessor.colors.textMuted,
    )
}
