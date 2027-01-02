package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveBadge
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveGroupDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSearchField
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveSegmentedControl
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.CacBranchRowUi
import com.browntowndev.enclave.feature.chat.CacBranchesLoadStateUi
import com.browntowndev.enclave.feature.chat.CacChooserDrillDownActions
import com.browntowndev.enclave.feature.chat.CacChooserModeUi
import com.browntowndev.enclave.feature.chat.CacChooserStepUi
import com.browntowndev.enclave.feature.chat.CacRestoreStateUi
import com.browntowndev.enclave.feature.chat.ChooserDrillDownStepArgs
import com.browntowndev.enclave.feature.chat.R
import com.browntowndev.enclave.feature.chat.WorkbenchEnvironmentRowUi
import com.browntowndev.enclave.feature.chat.filteredByBranchQuery

@Composable
internal fun ChooserEnvironmentDrillDownStep(args: ChooserDrillDownStepArgs) {
    val environment = args.chooser.environments.firstOrNull { it.name == args.detail.environmentName }
    val hasRepo = environment?.repoSlug?.isNotBlank() == true
    val restoreFailed = args.detail.restoreState as? CacRestoreStateUi.Failed
    val isRestoring = args.detail.restoreState is CacRestoreStateUi.Restoring
    val subtitle = drillDownSubtitle(environment, hasRepo, restoreFailed != null)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DrillDownHeader(
            environmentName = args.detail.environmentName,
            subtitle = subtitle,
            onBackClick = args.actions.onDrillDownBack,
        )
        if (restoreFailed != null) {
            DrillDownRestoreFailedView(
                environmentName = args.detail.environmentName,
                failure = restoreFailed,
                onBackClick = args.actions.onDrillDownBack,
                onRetryClick = args.actions.onRetryRestore,
            )
            return@Column
        }
        if (hasRepo) {
            DrillDownModeSelector(
                selectedMode = args.detail.mode,
                onModeSelected = args.actions.onModeSelected,
            )
        }
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                isRestoring -> DrillDownRestoringState()
                !hasRepo || args.detail.mode == CacChooserModeUi.FRESH ->
                    DrillDownFreshCard(
                        environment = environment,
                        hasRepo = hasRepo,
                        branchesState = args.detail.branchesState,
                    )
                args.detail.mode == CacChooserModeUi.BRANCH ->
                    DrillDownBranchContent(
                        detail = args.detail,
                        onSearchQueryChange = args.onSearchQueryChange,
                        actions = args.actions,
                    )
                else ->
                    DrillDownResumeContent(args.detail, args.actions)
            }
        }
        DrillDownFooter(args = args, isRestoring = isRestoring)
    }
}

@Composable
private fun drillDownSubtitle(
    environment: WorkbenchEnvironmentRowUi?,
    hasRepo: Boolean,
    isRestoreFailed: Boolean,
): String {
    if (isRestoreFailed) return stringResource(R.string.cac_chooser_subtitle_resume_failed)
    val repoText =
        stringResource(
            if (hasRepo) R.string.cac_chooser_subtitle_git_repo else R.string.cac_chooser_subtitle_no_repo,
        )
    val version = environment?.version
    return if (version != null && version > 0) "v$version · $repoText" else repoText
}

@Composable
private fun DrillDownHeader(
    environmentName: String,
    subtitle: String,
    onBackClick: () -> Unit,
) {
    val backCd = stringResource(R.string.cac_chooser_back_cd)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onBackClick)
                    .semantics { contentDescription = backCd },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = null,
                tint = EnclaveThemeAccessor.colors.textPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = environmentName,
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DrillDownModeSelector(
    selectedMode: CacChooserModeUi,
    onModeSelected: (CacChooserModeUi) -> Unit,
) {
    val modes = listOf(CacChooserModeUi.FRESH, CacChooserModeUi.BRANCH, CacChooserModeUi.RESUME)
    val labels =
        listOf(
            stringResource(R.string.cac_chooser_mode_fresh),
            stringResource(R.string.cac_chooser_mode_branch),
            stringResource(R.string.cac_chooser_mode_resume),
        )
    EnclaveSegmentedControl(
        options = labels,
        selectedIndex = modes.indexOf(selectedMode).coerceAtLeast(0),
        onOptionSelected = { index -> onModeSelected(modes[index]) },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun DrillDownFreshCard(
    environment: WorkbenchEnvironmentRowUi?,
    hasRepo: Boolean,
    branchesState: CacBranchesLoadStateUi,
) {
    val colors = EnclaveThemeAccessor.colors
    val shape = EnclaveThemeAccessor.shapes.panel
    val defaultBranch = (branchesState as? CacBranchesLoadStateUi.Loaded)?.defaultBranch
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.surfaceRaised, shape)
                .border(1.dp, colors.borderSubtle, shape)
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.cac_chooser_fresh_overline),
            style = EnclaveThemeAccessor.spec.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = colors.accent,
        )
        Text(
            text = environment?.name.orEmpty(),
            style = EnclaveThemeAccessor.spec.typography.titleMedium,
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text =
                stringResource(
                    if (hasRepo) R.string.cac_chooser_fresh_description else R.string.cac_chooser_fresh_no_repo_description,
                ),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = colors.textMuted,
        )
        EnclaveGroupDivider()
        DrillDownMetaRow(stringResource(R.string.cac_chooser_meta_environment), environment?.name.orEmpty())
        environment?.version?.takeIf { it > 0 }?.let { version ->
            DrillDownMetaRow(stringResource(R.string.cac_chooser_meta_version), "v$version")
        }
        environment?.checkpointRef?.takeIf { it.isNotBlank() }?.let { ref ->
            DrillDownMetaRow(stringResource(R.string.cac_chooser_meta_checkpoint), ref)
        }
        if (hasRepo && !defaultBranch.isNullOrBlank()) {
            DrillDownMetaRow(stringResource(R.string.cac_chooser_meta_default_branch), defaultBranch)
        }
    }
}

@Composable
private fun DrillDownMetaRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = EnclaveThemeAccessor.spec.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DrillDownBranchContent(
    detail: CacChooserStepUi.EnvironmentDetail,
    onSearchQueryChange: (String) -> Unit,
    actions: CacChooserDrillDownActions,
) {
    EnclaveSearchField(
        value = detail.branchSearchQuery,
        onValueChange = onSearchQueryChange,
        placeholder = stringResource(R.string.cac_chooser_branch_search),
    )
    when (val state = detail.branchesState) {
        CacBranchesLoadStateUi.Idle, CacBranchesLoadStateUi.Loading ->
            DrillDownLoadingRow(stringResource(R.string.cac_chooser_branches_loading))
        CacBranchesLoadStateUi.Failed ->
            DrillDownErrorRetryRow(stringResource(R.string.cac_chooser_branches_failed), actions.onRetryBranchesLoad)
        is CacBranchesLoadStateUi.Loaded -> {
            val filtered =
                remember(state.branches, detail.branchSearchQuery) {
                    state.branches.filteredByBranchQuery(detail.branchSearchQuery)
                }
            if (filtered.isEmpty()) {
                Text(
                    text = stringResource(R.string.cac_chooser_branches_empty),
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                )
            } else {
                filtered.forEach { branch ->
                    DrillDownBranchRow(
                        branch = branch,
                        selected = branch.name == detail.selectedBranch,
                        onClick = { actions.onBranchSelected(branch.name) },
                    )
                }
            }
        }
    }
}

/** Shared selectable-card chrome for drill-down branch and checkpoint rows (ENC-1494). */
@Composable
internal fun DrillDownSelectableRow(
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    val shape = EnclaveThemeAccessor.shapes.panel
    val effectiveSelected = selected && enabled
    val bg = if (effectiveSelected) colors.accent.copy(alpha = 0.12f) else colors.surfaceRaised
    val borderColor = if (effectiveSelected) colors.accent else colors.borderSubtle
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .alpha(if (enabled) 1f else 0.6f)
                .clip(shape)
                .background(bg, shape)
                .border(1.dp, borderColor, shape)
                .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = effectiveSelected, enabled = enabled, onClick = null)
        Spacer(modifier = Modifier.width(8.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = verticalArrangement,
            content = content,
        )
    }
}

@Composable
private fun DrillDownBranchRow(
    branch: CacBranchRowUi,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = EnclaveThemeAccessor.colors
    DrillDownSelectableRow(selected = selected, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = branch.name,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (branch.isDefault) {
                EnclaveBadge(
                    label = stringResource(R.string.cac_chooser_branch_default),
                    containerColor = colors.accent.copy(alpha = 0.14f),
                    contentColor = colors.accent,
                    shape = EnclaveThemeAccessor.shapes.pillShape,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    maxLines = 1,
                )
            }
        }
        if (branch.shortSha.isNotBlank()) {
            Text(
                text = branch.shortSha,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = colors.textMuted,
                maxLines = 1,
            )
        }
    }
}
