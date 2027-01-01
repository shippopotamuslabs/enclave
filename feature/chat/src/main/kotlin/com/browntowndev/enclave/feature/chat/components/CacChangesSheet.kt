package com.browntowndev.enclave.feature.chat.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveModalBottomSheet
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.feature.chat.CacChangeRowUi
import com.browntowndev.enclave.feature.chat.CacChangesSheetUiState
import com.browntowndev.enclave.feature.chat.R

/**
 * Changes bottom sheet (ENC-1427): the full current-branch file list
 * behind the dock Changes pill. Rendering only; rows and totals are
 * derived once by CacSessionCoordinator from the same fetch as the pill.
 * A row tap dismisses the sheet and opens the working diff.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CacChangesBottomSheet(
    changes: CacChangesSheetUiState,
    onDismiss: () -> Unit,
    onFileClick: () -> Unit,
) {
    EnclaveModalBottomSheet(onDismissRequest = onDismiss) {
        CacChangesSheetContent(changes = changes, onFileClick = onFileClick)
    }
}

@Composable
internal fun CacChangesSheetContent(
    changes: CacChangesSheetUiState,
    onFileClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        CacChangesSheetHeader(changes = changes)
        CacChangesSheetBody(changes = changes, onFileClick = onFileClick)
    }
}

@Composable
private fun CacChangesSheetHeader(changes: CacChangesSheetUiState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text =
                buildAnnotatedString {
                    withStyle(
                        SpanStyle(
                            color = EnclaveThemeAccessor.colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                        ),
                    ) {
                        append(stringResource(R.string.cac_dock_changes))
                    }
                    append(" ")
                    withStyle(SpanStyle(color = EnclaveThemeAccessor.colors.textMuted)) {
                        append(changes.rows.size.toString())
                    }
                },
            style = EnclaveThemeAccessor.spec.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        if (changes.rows.isNotEmpty()) {
            Text(
                text =
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = EnclaveThemeAccessor.colors.success)) {
                            append("+${changes.additions}")
                        }
                        append(" ")
                        withStyle(SpanStyle(color = EnclaveThemeAccessor.colors.error)) {
                            append("−${changes.deletions}")
                        }
                    },
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun CacChangesSheetBody(
    changes: CacChangesSheetUiState,
    onFileClick: () -> Unit,
) {
    when {
        changes.rows.isNotEmpty() ->
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 400.dp)
                        .verticalScroll(rememberScrollState()),
            ) {
                changes.rows.forEachIndexed { index, row ->
                    CacChangeRow(row = row, onFileClick = onFileClick)
                    if (index < changes.rows.lastIndex) {
                        EnclaveDivider(color = EnclaveThemeAccessor.colors.borderSubtle)
                    }
                }
            }
        changes.clean ->
            Text(
                text = stringResource(R.string.cac_working_diff_clean),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        else ->
            Text(
                text = stringResource(R.string.cac_working_diff_error_daemon),
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                modifier = Modifier.padding(vertical = 16.dp),
            )
    }
}

@Composable
private fun CacChangeRow(
    row: CacChangeRowUi,
    onFileClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .clickable(role = Role.Button, onClick = onFileClick)
                .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.fileName,
                style = EnclaveThemeAccessor.spec.typography.bodyLarge,
                color = EnclaveThemeAccessor.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            row.directory?.let { directory ->
                Text(
                    text = directory,
                    style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                    color = EnclaveThemeAccessor.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text =
                buildAnnotatedString {
                    withStyle(SpanStyle(color = EnclaveThemeAccessor.colors.success)) {
                        append("+${row.additions}")
                    }
                    append(" ")
                    withStyle(SpanStyle(color = EnclaveThemeAccessor.colors.error)) {
                        append("−${row.deletions}")
                    }
                },
            style = EnclaveThemeAccessor.spec.typography.bodyMedium,
            maxLines = 1,
            softWrap = false,
        )
    }
}
