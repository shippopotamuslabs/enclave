package com.browntowndev.enclave.feature.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTile
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import com.browntowndev.enclave.core.ui.theme.EnclaveThemeAccessor
import com.browntowndev.enclave.core.ui.theme.ShippopotamusSpacing

/**
 * Static preview shown when a chat deep-link opens a Library document
 * (ENC-1089). The interactive fullscreen viewer replaces this in ENC-1088.
 */
@Composable
internal fun LibraryDocumentPreviewContent(
    preview: LibraryDocumentPreviewUi,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize().background(EnclaveThemeAccessor.colors.surfaceBase),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = ShippopotamusSpacing.s16),
        ) {
            LibraryPreviewTile(
                previewUri = preview.previewUri,
                badgeLabel = preview.badgeLabel,
                tileIcon = preview.previewIcon,
                excerpt = preview.excerpt,
                contentDescription = preview.title,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier =
                    Modifier
                        .size(width = 180.dp, height = 240.dp)
                        .clip(EnclaveThemeAccessor.shapes.thumbnailCorner),
            )
            Spacer(modifier = Modifier.height(ShippopotamusSpacing.s16))
            Text(
                text = preview.title,
                style = EnclaveThemeAccessor.spec.typography.titleMedium,
                color = EnclaveThemeAccessor.colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Preview(name = "Library document preview light", showBackground = true)
@Composable
private fun LibraryDocumentPreviewLightPreview() {
    EnclaveTheme(darkTheme = false) {
        LibraryDocumentPreviewContent(
            preview =
                LibraryDocumentPreviewUi(
                    title = "Quarterly Plan",
                    previewUri = null,
                    badgeLabel = "PDF",
                    previewIcon = LibraryPreviewTileIcon.DOCUMENT,
                    excerpt = null,
                ),
            modifier = Modifier.size(360.dp, 480.dp),
        )
    }
}

@Preview(name = "Library document preview dark", showBackground = true)
@Composable
private fun LibraryDocumentPreviewDarkPreview() {
    EnclaveTheme(darkTheme = true) {
        LibraryDocumentPreviewContent(
            preview =
                LibraryDocumentPreviewUi(
                    title = "Release Notes",
                    previewUri = null,
                    badgeLabel = "MD",
                    previewIcon = LibraryPreviewTileIcon.TEXT,
                    excerpt = "Sync fixes and cache notes for files.",
                ),
            modifier = Modifier.size(360.dp, 480.dp),
        )
    }
}
