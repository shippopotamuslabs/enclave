package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor

/**
 * Filled icon tile on the Material 3 [Surface] primitive (ENC-1069): spec
 * panel (medium) shape, 40dp spec icon-tile size, `primary` fill with
 * `onPrimary` glyph — exactly the former spec-surface rendering (the former
 * border never drew under the Tonal borderless policy).
 */
@Composable
fun EnclaveIconTile(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.size(EnclaveThemeAccessor.iconTileSize),
        shape = EnclaveThemeAccessor.shapes.panel,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun EnclaveIconTilePreview() {
    EnclaveTheme {
        EnclaveIconTile(icon = Icons.Default.Cloud, contentDescription = null)
    }
}
