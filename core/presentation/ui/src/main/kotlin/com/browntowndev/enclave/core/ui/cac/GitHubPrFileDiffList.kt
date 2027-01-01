// ENC-1427 (TooManyFunctions): one cohesive file-diff list surface (list, row, hunk, line); splitting would scatter one component's privates.
@file:Suppress("TooManyFunctions")

package com.browntowndev.enclave.core.ui.cac

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.enclave.EnclaveDivider
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/**
 * Unified changed-file list with inline expandable diffs (ENC-1427):
 * one row per file (chevron, name, directory, status pill, counts);
 * expanding a row shows its hunks with line numbers and per-line tint.
 * Rendering only; rows are derived by the mappers.
 */
@Composable
fun GitHubPrFileDiffList(
    state: GitHubPrLoadUi<List<GitHubPrFileDiffRowUi>>,
    copy: GitHubPrFileDiffListCopy,
    actions: GitHubPrFileDiffListActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        when (val ready = state.readyOrEmpty()) {
            GitHubPrLoadUi.Loading -> GitHubPrSurfaceStatus(copy.loading)
            GitHubPrLoadUi.Empty -> GitHubPrSurfaceStatus(copy.empty)
            is GitHubPrLoadUi.Failed -> GitHubPrSurfaceStatus(ready.message, error = true)
            is GitHubPrLoadUi.Ready -> {
                copy.headingLine?.let { headingLine ->
                    Text(
                        text = headingLine(ready.value.size),
                        style =
                            EnclaveThemeAccessor.spec.typography.titleMedium
                                .copy(fontWeight = FontWeight.SemiBold),
                        color = EnclaveThemeAccessor.colors.textPrimary,
                        modifier = Modifier.padding(bottom = ShippopotamusSpacing.s8),
                    )
                }
                ready.value.forEachIndexed { index, row ->
                    GitHubPrFileDiffRow(row = row, copy = copy, actions = actions)
                    if (index < ready.value.lastIndex) {
                        EnclaveDivider(color = EnclaveThemeAccessor.colors.borderSubtle)
                    }
                }
            }
        }
    }
}

@Immutable
data class GitHubPrFileDiffListCopy(
    val loading: String,
    val empty: String,
    val truncated: String,
    val expandAction: String,
    val collapseAction: String,
    val statusLabel: (GitHubPrFileStatusUi) -> String,
    val renamedLine: (String) -> String,
    /** Optional "Files changed · N" heading (ENC-1428); null keeps the bare list (working diff). */
    val headingLine: ((Int) -> String)? = null,
)

@Immutable
data class GitHubPrFileDiffListActions(
    val onToggleExpanded: (String) -> Unit = {},
)

@Composable
private fun GitHubPrFileDiffRow(
    row: GitHubPrFileDiffRowUi,
    copy: GitHubPrFileDiffListCopy,
    actions: GitHubPrFileDiffListActions,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        GitHubPrFileDiffRowHeader(row = row, copy = copy, actions = actions)
        if (row.expanded) {
            GitHubPrFileDiffRowBody(row = row, copy = copy)
        }
    }
}

@Composable
private fun GitHubPrFileDiffRowHeader(
    row: GitHubPrFileDiffRowUi,
    copy: GitHubPrFileDiffListCopy,
    actions: GitHubPrFileDiffListActions,
) {
    val stateDescription = if (row.expanded) copy.collapseAction else copy.expandAction
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .semantics(mergeDescendants = true) { this.stateDescription = stateDescription }
                .clickable(role = Role.Button) { actions.onToggleExpanded(row.path) }
                .padding(vertical = ShippopotamusSpacing.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = EnclaveThemeAccessor.colors.textMuted,
            modifier =
                Modifier
                    .size(20.dp)
                    .rotate(if (row.expanded) 90f else 0f),
        )
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s8))
        GitHubPrFileDiffRowName(row = row, copy = copy, modifier = Modifier.weight(1f))
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s8))
        GitHubPrStatusPill(label = copy.statusLabel(row.status))
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s8))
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
}

@Composable
private fun GitHubPrFileDiffRowName(
    row: GitHubPrFileDiffRowUi,
    copy: GitHubPrFileDiffListCopy,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = row.fileName,
            style =
                EnclaveThemeAccessor.spec.typography.bodyLarge
                    .copy(fontWeight = FontWeight.SemiBold),
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        row.directory?.let { directory ->
            Text(
                text = directory,
                style = EnclaveThemeAccessor.spec.typography.bodyMedium,
                color = EnclaveThemeAccessor.colors.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        row.previousPath?.let { previous ->
            Text(
                text = copy.renamedLine(previous),
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                color = EnclaveThemeAccessor.colors.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun GitHubPrFileDiffRowBody(
    row: GitHubPrFileDiffRowUi,
    copy: GitHubPrFileDiffListCopy,
) {
    if (row.truncated) {
        Text(
            text = copy.truncated,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            color = EnclaveThemeAccessor.colors.error,
            modifier = Modifier.padding(bottom = ShippopotamusSpacing.s8),
        )
    }
    row.hunks.forEach { hunk -> GitHubPrDiffHunk(hunk = hunk) }
}

@Composable
private fun GitHubPrStatusPill(label: String) {
    Box(
        modifier =
            Modifier
                .clip(EnclaveThemeAccessor.shapes.pillShape)
                .background(EnclaveThemeAccessor.colors.surfaceSunken)
                .padding(horizontal = ShippopotamusSpacing.s8, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.uppercase(),
            style =
                EnclaveThemeAccessor.spec.typography.labelSmall
                    .copy(fontWeight = FontWeight.SemiBold),
            color = EnclaveThemeAccessor.colors.textMuted,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** "+a −d" counts with semantic success/error spans, shared by rows, headers, sheet, and dock pill. */
fun diffCountsText(
    additions: Int,
    deletions: Int,
    additionsColor: Color,
    deletionsColor: Color,
) =
    buildAnnotatedString {
        withStyle(SpanStyle(color = additionsColor)) { append("+$additions") }
        append(" ")
        withStyle(SpanStyle(color = deletionsColor)) { append("−$deletions") }
    }

@Composable
private fun GitHubPrDiffHunk(hunk: GitHubPrDiffHunkUi) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(EnclaveThemeAccessor.colors.surfaceSunken)
                    .padding(horizontal = ShippopotamusSpacing.s8, vertical = 4.dp),
        ) {
            Text(
                text = hunk.header,
                style = EnclaveThemeAccessor.spec.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = EnclaveThemeAccessor.colors.textMuted,
                maxLines = 1,
                softWrap = false,
            )
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val viewportWidth = maxWidth
            Column(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                hunk.lines.forEach { line ->
                    GitHubPrDiffLine(line = line, minContentWidth = viewportWidth)
                }
            }
        }
    }
}

@Composable
private fun GitHubPrDiffLine(
    line: GitHubPrDiffLineUi,
    minContentWidth: Dp,
) {
    val style = diffLineStyle(line.kind)
    Row(
        modifier =
            Modifier
                .widthIn(min = minContentWidth)
                .fillMaxWidth()
                .background(style.background)
                .padding(horizontal = ShippopotamusSpacing.s8, vertical = ShippopotamusSpacing.s1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = diffLineNumber(line)?.toString().orEmpty(),
            modifier = Modifier.widthIn(min = GUTTER_WIDTH),
            textAlign = TextAlign.End,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = EnclaveThemeAccessor.colors.textMuted,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s8))
        Text(
            text = style.marker,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = style.markerColor,
            maxLines = 1,
            softWrap = false,
        )
        Spacer(modifier = Modifier.width(ShippopotamusSpacing.s8))
        Text(
            text = line.text,
            style = EnclaveThemeAccessor.spec.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = EnclaveThemeAccessor.colors.textPrimary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private data class DiffLineStyle(
    val marker: String,
    val markerColor: Color,
    val background: Color,
)

@Composable
private fun diffLineStyle(kind: GitHubPrDiffLineKindUi): DiffLineStyle =
    when (kind) {
        GitHubPrDiffLineKindUi.Added ->
            DiffLineStyle(
                marker = "+",
                markerColor = EnclaveThemeAccessor.colors.success,
                background = EnclaveThemeAccessor.colors.success.copy(alpha = DIFF_TINT_ALPHA),
            )
        GitHubPrDiffLineKindUi.Removed ->
            DiffLineStyle(
                marker = "-",
                markerColor = EnclaveThemeAccessor.colors.error,
                background = EnclaveThemeAccessor.colors.error.copy(alpha = DIFF_TINT_ALPHA),
            )
        GitHubPrDiffLineKindUi.Context ->
            DiffLineStyle(
                marker = " ",
                markerColor = EnclaveThemeAccessor.colors.textMuted,
                background = Color.Transparent,
            )
    }

private fun diffLineNumber(line: GitHubPrDiffLineUi): Int? =
    when (line.kind) {
        GitHubPrDiffLineKindUi.Added -> line.newLineNumber
        GitHubPrDiffLineKindUi.Removed -> line.oldLineNumber
        GitHubPrDiffLineKindUi.Context -> line.oldLineNumber ?: line.newLineNumber
    }

private val GUTTER_WIDTH = 36.dp
private const val DIFF_TINT_ALPHA = 0.15f
