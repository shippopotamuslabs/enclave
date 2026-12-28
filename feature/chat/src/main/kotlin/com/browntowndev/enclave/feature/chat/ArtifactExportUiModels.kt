package com.browntowndev.enclave.feature.chat

import androidx.compose.runtime.Immutable
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon
import com.browntowndev.enclave.core.ui.component.libraryPreviewTileIconFor
import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.library.LibraryItem
import com.browntowndev.enclave.domain.model.library.LibraryMimeResolver
import com.browntowndev.enclave.domain.model.library.LibraryPreviewPolicy

/**
 * Chat row chip for a generated artifact — no domain types in composable parameters.
 *
 * Preview fields (ENC-1089) come from the ingest preview pipeline: the chat
 * artifact and the Library item are one record, so [libraryItemId] deep-links
 * to that item and [previewUri]/[excerpt] render its stored preview asset.
 */
@Immutable
data class ArtifactCardUiModel(
    val artifactId: String,
    val title: String,
    val documentJson: String,
    val badgeLabel: String,
    val subtitle: String,
    val ctaLabel: String,
    val libraryItemId: String? = null,
    val previewUri: String? = null,
    val mimeType: String = "",
    val excerpt: String? = null,
    val previewIcon: LibraryPreviewTileIcon = LibraryPreviewTileIcon.DOCUMENT,
)

fun ArtifactGenerationRequest.toArtifactCardUiModel(): ArtifactCardUiModel {
    val resolvedMimeType = mimeType ?: LibraryMimeResolver.mimeTypeForArtifactFormat(targetFormat)
    val badgeLabel = LibraryPreviewPolicy.badgeLabelFor(resolvedMimeType)
    return ArtifactCardUiModel(
        artifactId = artifactId,
        title = title,
        documentJson = content,
        badgeLabel = badgeLabel,
        subtitle =
            if (previewUri != null || extractedText != null) {
                "$badgeLabel • Library"
            } else {
                "$badgeLabel • Generated"
            },
        ctaLabel = "Open in Library",
        libraryItemId = artifactId,
        previewUri = previewUri,
        mimeType = resolvedMimeType,
        excerpt = extractedText,
        previewIcon = libraryPreviewTileIconFor(resolvedMimeType),
    )
}

/**
 * Library file card (ENC-1089): the same card the chat artifact uses renders a
 * [LibraryItem] directly, so docgen artifacts and CAC files share one surface.
 */
fun LibraryItem.toArtifactCardUiModel(): ArtifactCardUiModel {
    val badgeLabel = LibraryPreviewPolicy.badgeLabelFor(mimeType)
    return ArtifactCardUiModel(
        artifactId = id,
        title = title,
        documentJson = documentJson.orEmpty(),
        badgeLabel = badgeLabel,
        subtitle = "$badgeLabel • Library",
        ctaLabel = "Open in Library",
        libraryItemId = id,
        previewUri = previewUri,
        mimeType = mimeType,
        excerpt = extractedText,
        previewIcon = libraryPreviewTileIconFor(mimeType),
    )
}

enum class ArtifactExportWizardStep {
    CHOOSE_FORMAT,
    CHOOSE_DESTINATION,
}

enum class WizardExportFormat {
    PDF,
    WORD,
    BOTH,
}

enum class WizardExportDestination {
    SHARE,
    DOWNLOAD,
}

sealed class ArtifactExportSheetState {
    data object Hidden : ArtifactExportSheetState()

    data class Visible(
        val messageId: String,
        val artifactId: String,
        val title: String,
        val step: ArtifactExportWizardStep,
        val selectedFormat: WizardExportFormat?,
        val selectedDestination: WizardExportDestination?,
        val isExporting: Boolean,
        val documentJson: String,
        val errorMessage: String? = null,
    ) : ArtifactExportSheetState()
}
