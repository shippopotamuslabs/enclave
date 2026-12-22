package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeId

/**
 * Chooser-sheet standard (ENC-1146): action rows live in a grouped rounded
 * container on the sheet background, separated by hairline dividers. Every
 * row carries a 24dp leading icon slot, a title, an optional one-line muted
 * subtitle, and a trailing chevron (row navigates) or check (row is the
 * current selection). No chooser-sheet action renders as a naked text line.
 */
@Composable
fun EnclaveChooserGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        content = content,
    )
}

/** Hairline divider between rows inside an [EnclaveChooserGroup]. */
@Composable
fun EnclaveChooserDivider(modifier: Modifier = Modifier) {
    EnclaveGroupDivider(modifier = modifier)
}

/** The standard 24dp leading-icon slot for a chooser row. */
@Composable
fun EnclaveChooserIconSlot(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier = modifier.size(24.dp), contentAlignment = Alignment.Center) { content() }
}

/** The standard 24dp leading-icon slot for a chooser row, from an [ImageVector]. */
@Composable
fun EnclaveChooserIconSlot(icon: ImageVector, modifier: Modifier = Modifier) {
    EnclaveChooserIconSlot(modifier = modifier) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(24.dp),
        )
    }
}

/**
 * Renders [items] inside a chooser group with an [EnclaveChooserDivider]
 * between consecutive items (never before the first).
 */
@Composable
fun <T> ColumnScope.EnclaveChooserDividedItems(
    items: List<T>,
    itemContent: @Composable ColumnScope.(T) -> Unit,
) {
    items.forEachIndexed { index, item ->
        if (index > 0) EnclaveChooserDivider()
        itemContent(item)
    }
}

/** Trailing chevron for a chooser row that navigates to another step/screen. */
@Composable
fun EnclaveChooserChevron(modifier: Modifier = Modifier) {
    Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.size(24.dp),
    )
}

/** Trailing check for the currently selected chooser row. */
@Composable
fun EnclaveChooserCheck(modifier: Modifier = Modifier) {
    Icon(
        imageVector = Icons.Filled.CheckCircle,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.size(24.dp),
    )
}

/** Shared chooser-row chrome: full-width 48dp-min row, 16/12dp padding, 12dp gaps, leading slot. */
@Composable
private fun EnclaveChooserRowScaffold(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    leading: @Composable () -> Unit = {},
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading()
        content()
    }
}

@Composable
fun EnclaveChooserRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: @Composable () -> Unit = {},
    trailing: (@Composable () -> Unit)? = null,
    titleTrailing: @Composable () -> Unit = {},
) {
    EnclaveChooserRowScaffold(modifier = modifier, onClick = onClick, leading = leading) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                titleTrailing()
            }
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
        trailing?.invoke()
    }
}

/** Non-clickable muted line inside a chooser group (empty/loading states). */
@Composable
fun EnclaveChooserInfoRow(
    text: String,
    modifier: Modifier = Modifier,
    leading: @Composable () -> Unit = {},
) {
    EnclaveChooserRowScaffold(modifier = modifier, leading = leading) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveChooserGroupTonalLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveChooserGroup {
            EnclaveChooserRow(
                title = "From GitHub repo…",
                subtitle = "Clone a repo into a new environment",
                leading = { EnclaveChooserIconSlot(icon = Icons.Filled.CheckCircle) },
                trailing = { EnclaveChooserChevron() },
                onClick = {},
            )
            EnclaveChooserDivider()
            EnclaveChooserRow(
                title = "enclave",
                subtitle = "shippopotamuslabs/enclave",
                leading = { EnclaveChooserIconSlot(icon = Icons.Filled.CheckCircle) },
                trailing = { EnclaveChooserCheck() },
                onClick = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveChooserGroupNeoDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveChooserGroup {
            EnclaveChooserInfoRow(text = "No environments yet.")
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveChooserGroupTonalDarkPreview() {
    EnclaveTheme(darkTheme = true, themeFamily = EnclaveThemeId.Tonal) {
        EnclaveChooserGroup {
            EnclaveChooserRow(
                title = "From GitHub repo…",
                subtitle = "Clone a repo into a new environment",
                leading = { EnclaveChooserIconSlot(icon = Icons.Filled.CheckCircle) },
                trailing = { EnclaveChooserChevron() },
                onClick = {},
            )
            EnclaveChooserDivider()
            EnclaveChooserRow(
                title = "enclave",
                subtitle = "shippopotamuslabs/enclave",
                leading = { EnclaveChooserIconSlot(icon = Icons.Filled.CheckCircle) },
                trailing = { EnclaveChooserCheck() },
                onClick = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveChooserGroupNeoLightPreview() {
    EnclaveTheme(darkTheme = false, themeFamily = EnclaveThemeId.NeoBrutalist) {
        EnclaveChooserGroup {
            EnclaveChooserInfoRow(text = "No environments yet.")
        }
    }
}
