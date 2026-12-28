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
    val stored = storedPreview
    val resolvedMimeType = stored?.mimeType ?: LibraryMimeResolver.mimeTypeForArtifactFormat(targetFormat)
    return artifactCardUiModel(
        ArtifactCardFields(
            artifactId = artifactId,
            title = title,
            documentJson = content,
            mimeType = resolvedMimeType,
            previewUri = stored?.previewUri,
            excerpt = stored?.extractedText,
            // Only a row read back from a persisted LibraryItem deep-links; live
            // generation rows keep the export wizard flow.
            libraryItemId = if (stored != null) artifactId else null,
        ),
    )
}

/**
 * Library file card (ENC-1089): the same card the chat artifact uses renders a
 * [LibraryItem] directly, so docgen artifacts and CAC files share one surface.
 */
fun LibraryItem.toArtifactCardUiModel(): ArtifactCardUiModel =
    artifactCardUiModel(
        ArtifactCardFields(
            artifactId = id,
            title = title,
            documentJson = documentJson.orEmpty(),
            mimeType = mimeType,
            previewUri = previewUri,
            excerpt = extractedText,
            libraryItemId = id,
        ),
    )

private data class ArtifactCardFields(
    val artifactId: String,
    val title: String,
    val documentJson: String,
    val mimeType: String,
    val previewUri: String?,
    val excerpt: String?,
    val libraryItemId: String?,
)

private fun artifactCardUiModel(fields: ArtifactCardFields): ArtifactCardUiModel {
    val badgeLabel = LibraryPreviewPolicy.badgeLabelFor(fields.mimeType)
    val inLibrary = fields.libraryItemId != null
    return ArtifactCardUiModel(
        artifactId = fields.artifactId,
        title = fields.title,
        documentJson = fields.documentJson,
        badgeLabel = badgeLabel,
        subtitle = if (inLibrary) "$badgeLabel • Library" else "$badgeLabel • Generated",
        ctaLabel = if (inLibrary) "Open in Library" else "Export",
        libraryItemId = fields.libraryItemId,
        previewUri = fields.previewUri,
        mimeType = fields.mimeType,
        excerpt = fields.excerpt,
        previewIcon = libraryPreviewTileIconFor(fields.mimeType),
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
