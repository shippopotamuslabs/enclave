package com.browntowndev.enclave.core.ui.component.enclave

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.browntowndev.enclave.core.ui.component.VideoThumbnail
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.EnclaveTokens

/**
 * Album picker row on the Material 3 [Card] primitive (ENC-1069): spec
 * panel (medium) shape, borderless `surface` fill, the primitive's
 * ripple/state layer in place of the former press surface, and the former
 * 12dp padding preserved — a `Card(onClick)` row (not a ListItem, whose
 * slots cannot host the 72dp cover thumbnail) keeps the thumbnail + name/
 * count layout pixel-identical. The cover well is a [Surface] tile at the
 * 72dp spec size. No explicit width, as before: the caller (lazy list item)
 * bounds the row.
 */
// ENC-943 (LongParameterList, 6 params): Compose hoisting: parameters are this composable's state/callback surface.; grouping rejected: a holder would scatter the state/callback surface callers must unpack.
@Suppress("LongParameterList")
@Composable
fun EnclaveAlbumSelectionRow(
    name: String,
    itemCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverUri: String? = null,
    coverMediaType: AlbumMediaTypeUi? = null,
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = EnclaveThemeAccessor.shapes.panel,
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EnclaveAlbumThumbnail(
                coverUri = coverUri,
                coverMediaType = coverMediaType,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "$itemCount items",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EnclaveAlbumThumbnail(
    coverUri: String?,
    coverMediaType: AlbumMediaTypeUi?,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.size(EnclaveTokens.albumThumbnailSize),
        shape = EnclaveThemeAccessor.shapes.panel,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        if (coverUri != null) {
            val mediaModifier = Modifier.fillMaxSize()
            if (coverMediaType == AlbumMediaTypeUi.VIDEO) {
                VideoThumbnail(
                    videoUri = coverUri,
                    contentDescription = null,
                    modifier = mediaModifier,
                )
            } else {
                AsyncImage(
                    model = coverUri,
                    contentDescription = null,
                    modifier = mediaModifier,
                    contentScale = ContentScale.Crop,
                )
            }
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
    }
}
