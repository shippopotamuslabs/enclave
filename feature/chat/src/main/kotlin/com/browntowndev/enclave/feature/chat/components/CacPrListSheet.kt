package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ForkRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.cac.diffCountsText
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing
import com.browntowndev.enclave.feature.chat.CacPrRowUi
import com.browntowndev.enclave.feature.chat.CacPrSheetUiState
import com.browntowndev.enclave.feature.chat.CacPrStateKindUi
import com.browntowndev.enclave.feature.chat.CacPrTabUi
import com.browntowndev.enclave.feature.chat.R

/**
 * Pull-request bottom sheet (ENC-1428): the session PR list behind the
 * dock PRs pill. Rendering only; rows, kinds, and the selected tab are
 * derived once by CacSessionCoordinator from the same fetch as the pill.
 * A row tap dismisses the sheet and opens that PR's detail.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CacPrListBottomSheet(
    prSheet: CacPrSheetUiState,
    onDismiss: () -> Unit,
    onTabSelected: (CacPrTabUi) -> Unit,
    onRowClick: (Int) -> Unit,
) {
    EnclaveModalBottomSheet(onDismissRequest = onDismiss) {
        CacPrListSheetContent(
            prSheet = prSheet,
            onTabSelected = onTabSelected,
            onRowClick = onRowClick,
        )
    }
}

@Composable
internal fun CacPrListSheetContent(
    prSheet: CacPrSheetUiState,
    onTabSelected: (CacPrTabUi) -> Unit = {},
    onRowClick: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.cac_github_prs_title),
            style =
                EnclaveThemeAccessor.spec.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = EnclaveThemeAccessor.colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s12))
        CacPrTabRow(selectedTab = prSheet.selectedTab, onTabSelected = onTabSelected)
        Spacer(modifier = Modifier.height(ShippopotamusSpacing.s8))
        CacPrSheetBody(prSheet = prSheet, onRowClick = onRowClick)
    }
}

@Composable
private fun CacPrTabRow(
    selectedTab: CacPrTabUi,
    onTabSelected: (CacPrTabUi) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ShippopotamusSpacing.s8),
    ) {
        CacPrTabUi.entries.forEach { tab ->
            CacPrTabChip(
                tab = tab,
                selected = tab == selectedTab,
                onClick = { onTabSelected(tab) },
            )
        }
    }
}

@Composable
private fun CacPrTabChip(
    tab: CacPrTabUi,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val background =
        if (selected) EnclaveThemeAccessor.colors.accent else EnclaveThemeAccessor.colors.surfaceSunken
    val labelColor =
        if (selected) EnclaveThemeAccessor.colors.onAccent else EnclaveThemeAccessor.colors.textMuted
    Text(
        text = prTabLabel(tab),
        style =
            EnclaveThemeAccessor.spec.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
        color = labelColor,
        maxLines = 1,
        softWrap = false,
        modifier =
            Modifier
                .clip(EnclaveThemeAccessor.shapes.pillShape)
                .background(background)
                .defaultMinSize(minHeight = 40.dp)
                .selectable(selected = selected, role = Role.Tab, onClick = onClick)
                .padding(horizontal = ShippopotamusSpacing.s16, vertical = ShippopotamusSpacing.s8),
    )
}

@Composable
private fun prTabLabel(tab: CacPrTabUi): String =
    stringResource(
        when (tab) {
            CacPrTabUi.ALL -> R.string.cac_github_pr_tab_all
            CacPrTabUi.OPEN -> R.string.cac_github_pr_state_open
            CacPrTabUi.DRAFT -> R.string.cac_github_pr_state_draft
            CacPrTabUi.MERGED -> R.string.cac_github_pr_state_merged
            CacPrTabUi.CLOSED -> R.string.cac_github_pr_state_closed
        },
    )

@Composable
private fun CacPrSheetBody(
    prSheet: CacPrSheetUiState,
    onRowClick: (Int) -> Unit,
) {
    val rows = prSheet.filteredRows
    when {
        rows.isNotEmpty() ->
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState()),
            ) {
                rows.forEachIndexed { index, row ->
                    CacPrRow(row = row, onRowClick = onRowClick)
                    if (index < rows.lastIndex) {
                        EnclaveDivider(color = EnclaveThemeAccessor.colors.borderSubtle)
                    }
                }
            }
        prSheet.rows.isEmpty() ->
            Text(
                text = stringResource(R.string.cac_github_pr_empty_list),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.padding(vertical = ShippopotamusSpacing.s16),
            )
        else ->
            Text(
                text = stringResource(R.string.cac_github_pr_tab_empty),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.padding(vertical = ShippopotamusSpacing.s16),
            )
    }
}

@Composable
private fun CacPrRow(
    row: CacPrRowUi,
    onRowClick: (Int) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable(role = Role.Button, onClick = { onRowClick(row.number) })
                .padding(vertical = ShippopotamusSpacing.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.ForkRight,
            contentDescription = null,
            tint = prStateTint(row.stateKind),
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s12))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.title,
                style =
                    EnclaveThemeAccessor.spec.typography.bodyLarge
                        .copy(fontWeight = FontWeight.SemiBold),
                color = EnclaveThemeAccessor.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text =
                    diffCountsText(
                        additions = row.additions,
                        deletions = row.deletions,
                        additionsColor = EnclaveThemeAccessor.colors.success,
                        deletionsColor = EnclaveThemeAccessor.colors.error,
                    ),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                maxLines = 1,
                softWrap = false,
            )
        }
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s8))
        Text(
            text = stringResource(R.string.cac_github_pr_row_identity, row.number, prStateLabel(row.stateKind)),
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.textMuted,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun prStateTint(kind: CacPrStateKindUi): Color =
    when (kind) {
        CacPrStateKindUi.OPEN -> EnclaveThemeAccessor.colors.success
        CacPrStateKindUi.DRAFT -> EnclaveThemeAccessor.colors.textMuted
        CacPrStateKindUi.MERGED -> EnclaveThemeAccessor.colors.accent
        CacPrStateKindUi.CLOSED -> EnclaveThemeAccessor.colors.error
    }

@Composable
private fun prStateLabel(kind: CacPrStateKindUi): String =
    stringResource(
        when (kind) {
            CacPrStateKindUi.OPEN -> R.string.cac_github_pr_state_open
            CacPrStateKindUi.DRAFT -> R.string.cac_github_pr_state_draft
            CacPrStateKindUi.MERGED -> R.string.cac_github_pr_state_merged
            CacPrStateKindUi.CLOSED -> R.string.cac_github_pr_state_closed
        },
    )
