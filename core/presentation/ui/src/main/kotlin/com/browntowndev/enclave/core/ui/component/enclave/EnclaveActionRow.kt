package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Sheet/list action row (icon + label) on the Material 3 [Card] primitive
 * (ENC-1069): spec panel (medium) shape, borderless `surface` fill, the
 * primitive's ripple/state layer in place of the former press surface, and
 * the former 16dp/14dp padding preserved — a `Card(onClick)` row (not a
 * ListItem, whose min-height/padding slots would move the row) keeps the
 * icon-tile + title layout pixel-identical. Unlike [EnclaveNavRow], no
 * trailing chevron.
 *
 * Disabled dims the whole row (`alpha`, as before) but the row stays
 * clickable: the sole production caller routes taps through the disabled
 * tooltip (`rememberEnclaveDisabledClick`), so gating the click here would
 * swallow the tooltip tap. ENC-1049 additive parameters (defaults preserve
 * the rows above): [titleColor] tints the title, [containerColor] sets the
 * card fill (sheet-local rows pass a transparent fill), and [leadingContent]
 * replaces the icon tile with a caller slot (plain tinted glyph rows).
 */
// ENC-943 (LongParameterList, 8 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveActionRow(
    title: String,
    icon: ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    leadingContent: @Composable (() -> Unit)? = null,
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.38f),
        shape = EnclaveThemeAccessor.shapes.panel,
        colors =
            CardDefaults.cardColors(
                containerColor = containerColor,
                contentColor = MaterialTheme.colorScheme.onSurface,
                disabledContainerColor = containerColor,
                disabledContentColor = MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                leadingContent != null -> leadingContent()
                icon != null -> EnclaveIconTile(icon = icon, contentDescription = null)
            }
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = titleColor,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveActionRowPreview() {
    EnclaveTheme {
        EnclaveActionRow(
            title = "Attach File",
            icon = Icons.Default.AttachFile,
            onClick = {},
        )
    }
}
