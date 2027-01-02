package com.browntowndev.enclave.feature.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.browntowndev.enclave.application.port.repository.DEFAULT_GALLERY_ALBUM_ID
import com.browntowndev.enclave.core.ui.component.LibraryPreviewTileIcon
import com.browntowndev.enclave.core.ui.model.AlbumMediaTypeUi
import com.browntowndev.enclave.core.ui.testing.ComposeRuleExtension
import com.browntowndev.enclave.core.ui.theme.EnclaveTheme
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.RegisterExtension
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class LibraryScreenTest {
    @RegisterExtension
    val composeExtension = ComposeRuleExtension()

    @Test
    fun videoItemsRenderStaticThumbnailWithoutPlayerControls() {
        setLibraryScreenContent(
            uiState = {
                LibraryUiState(
                            albums =
                                listOf(
                                    LibraryAlbumUi(
                                        id = DEFAULT_GALLERY_ALBUM_ID,
                                        name = "Default Album",
                                        items =
                                            listOf(
                                                StudioMediaUi(
                                                    id = "video-1",
                                                    localUri = "file:///missing-preview.mp4",
                                                    prompt = "Video prompt",
                                                    mediaType = AlbumMediaTypeUi.VIDEO,
                                                    createdAt = 1L,
                                                ),
                                            ),
                                    ),
                                ),
                        )
            },
        )

        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithContentDescription("Video prompt")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension.onNodeWithContentDescription("Video prompt").assertIsDisplayed()
        composeExtension.onAllNodesWithContentDescription("Unmute video").assertCountEquals(0)
        composeExtension.onAllNodesWithContentDescription("Play video").assertCountEquals(0)
    }

    @Test
    fun defaultAlbumIsSelectableAndHidesDeleteIcon() {
        setLibraryScreenContent(
            uiState = {
                LibraryUiState(
                            albums =
                                listOf(
                                    LibraryAlbumUi(
                                        id = DEFAULT_GALLERY_ALBUM_ID,
                                        name = "Default Album",
                                        items = emptyList(),
                                    ),
                                    LibraryAlbumUi(
                                        id = "other-album",
                                        name = "Other Album",
                                        items = emptyList(),
                                    ),
                                ),
                            documents = LibraryDocumentsUiState(isLoading = false),
                        )
            },
        )

        composeExtension.onAllNodesWithContentDescription("Delete").assertCountEquals(0)

        composeExtension.onNodeWithText("Other Album").performTouchInput { longClick() }
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithContentDescription("Delete")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension.onNodeWithContentDescription("Delete").assertIsDisplayed()

        composeExtension.onNodeWithText("Default Album").performClick()
        composeExtension.onAllNodesWithContentDescription("Delete").assertCountEquals(0)

        composeExtension.onNodeWithText("Default Album").performClick()
        composeExtension.onNodeWithContentDescription("Delete").assertIsDisplayed()
    }

    @Test
    fun switchingToDocumentsClearsSelectionAndHidesAddAlbumIcon() {
        val segment = mutableStateOf(LibrarySegmentUi.MEDIA)
        setLibraryScreenContent(
            uiState = {
                LibraryUiState(
                    selectedSegment = segment.value,
                            albums =
                                listOf(
                                    LibraryAlbumUi(
                                        id = DEFAULT_GALLERY_ALBUM_ID,
                                        name = "Default Album",
                                        items = emptyList(),
                                    ),
                                    LibraryAlbumUi(
                                        id = "other-album",
                                        name = "Other Album",
                                        items = emptyList(),
                                    ),
                                ),
                            documents = LibraryDocumentsUiState(isLoading = false),
                        )
            },
            onSelectSegment = { segment.value = it },
        )

        val mediaTab = hasText("Media") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        val documentsTab = hasText("Documents") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

        composeExtension.onNodeWithText("Library").assertIsDisplayed()
        composeExtension.onNode(mediaTab).assertIsSelected()
        composeExtension.onNodeWithContentDescription("Add album").assertIsDisplayed()

        composeExtension.onNodeWithText("Other Album").performTouchInput { longClick() }
        composeExtension.onNodeWithText("1 Selected").assertIsDisplayed()

        composeExtension.onNode(documentsTab).performClick()
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithContentDescription("Add album")
                .fetchSemanticsNodes()
                .isEmpty()
        }
        composeExtension.onNode(documentsTab).assertIsSelected()
        composeExtension.onNodeWithText("Library").assertIsDisplayed()
        composeExtension.onNodeWithText("No documents yet").assertIsDisplayed()
        composeExtension.onAllNodesWithContentDescription("Delete").assertCountEquals(0)
        composeExtension.onAllNodesWithContentDescription("Add album").assertCountEquals(0)

        composeExtension.onNode(mediaTab).performClick()
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithContentDescription("Add album")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension.onNode(mediaTab).assertIsSelected()
        composeExtension.onAllNodesWithContentDescription("Delete").assertCountEquals(0)
        composeExtension.onNodeWithText("1 Selected").assertDoesNotExist()
    }

    @Test
    fun gridOverflowMenuPinsAndDismisses() {
        setDocumentsContent(documentsState(layout = LibraryDocumentLayout.GRID))

        composeExtension.onNodeWithText("Frenchies").assertIsDisplayed()
        composeExtension.onNodeWithText("3 documents").assertIsDisplayed()

        composeExtension.onNodeWithContentDescription("More actions for DocsTitle").performClick()
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithText("Pin to top")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension.onNodeWithText("Pin to top").assertIsDisplayed()
        composeExtension.onNodeWithText("Move to folder").assertIsDisplayed()
        composeExtension.onNodeWithText("Share").assertIsDisplayed()
        composeExtension.onNodeWithText("Delete").assertIsDisplayed()

        composeExtension.onNodeWithText("Pin to top").performClick()
        composeExtension.onNodeWithText("Pin to top").assertDoesNotExist()
    }

    @Test
    fun listOverflowMenuDeleteShowsConfirmation() {
        setDocumentsContent(documentsState(layout = LibraryDocumentLayout.LIST))

        composeExtension.onNodeWithContentDescription("More actions for DocsTitle").performClick()
        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithText("Delete")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension.onNodeWithText("Delete").performClick()

        composeExtension.waitUntil(timeoutMillis = 5_000) {
            composeExtension
                .onAllNodesWithText("Delete this document? This cannot be undone.")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeExtension
            .onNodeWithText("Delete this document? This cannot be undone.")
            .assertIsDisplayed()
    }

    @Test
    fun overflowButtonHiddenInSelectionMode() {
        // Selection mode is a state input: with no controller the Select
        // toolbar button is a no-op, so render the selection state directly.
        setDocumentsContent(
            documentsState(layout = LibraryDocumentLayout.GRID).copy(isSelectionMode = true),
        )

        composeExtension.onAllNodesWithContentDescription("More actions for DocsTitle").assertCountEquals(0)
    }

    private fun setDocumentsContent(documents: LibraryDocumentsUiState) {
        setLibraryScreenContent(
            uiState = {
                LibraryUiState(
                    selectedSegment = LibrarySegmentUi.DOCUMENTS,
                    documents = documents,
                )
            },
        )
    }

    private fun setLibraryScreenContent(
        uiState: @Composable () -> LibraryUiState,
        onSelectSegment: (LibrarySegmentUi) -> Unit = {},
    ) {
        composeExtension.setContent {
            EnclaveTheme {
                LibraryScreen(
                    uiState = uiState(),
                    onBackClick = {},
                    onMediaClick = { _, _ -> },
                    onAddAlbum = {},
                    onRenameAlbum = { _, _ -> },
                    onDeleteAlbums = {},
                    onShareMedia = {},
                    onMediaItemMeasured = { _, _ -> },
                    onDeleteMedia = {},
                    onMoveMedia = { _, _ -> },
                    onSelectSegment = onSelectSegment,
                )
            }
        }
    }

    private fun documentsState(layout: LibraryDocumentLayout): LibraryDocumentsUiState =
        LibraryDocumentsUiState(
            isLoading = false,
            folders = listOf(LibraryFolderUi(id = "f1", name = "Frenchies", itemCount = 3)),
            items =
                listOf(
                    LibraryDocumentUi(
                        id = "doc-1",
                        title = "DocsTitle",
                        metaLine = "PDF · 1.2 MB",
                        previewUri = null,
                        badgeLabel = "PDF",
                        tileIcon = LibraryPreviewTileIcon.DOCUMENT,
                        excerpt = null,
                        contentScale = ContentScale.Crop,
                        pinnedInLibrary = false,
                        isInteractiveHtml = false,
                        mimeType = "application/pdf",
                        folderId = null,
                    ),
                ),
            layout = layout,
        )
}
